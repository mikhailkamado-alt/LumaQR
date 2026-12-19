package app.luma.qr;

import android.content.ContentResolver;
import android.graphics.*;
import android.net.Uri;
import com.google.zxing.common.BitMatrix;
import java.io.*;

/** Worker-only bitmap I/O. The QR matrix contains the four-module quiet zone. */
final class QrImage {
    static String read(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, opts);
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) throw new IOException();
        opts.inSampleSize = 1;
        opts.inJustDecodeBounds = false;
        while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2200)
            opts.inSampleSize *= 2;
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        Bitmap b;
        try (InputStream in = resolver.openInputStream(uri)) {
            b = BitmapFactory.decodeStream(in, null, opts);
        }
        if (b == null) throw new IOException();
        int w = b.getWidth(), h = b.getHeight();
        byte[] y;
        try {
            y = new byte[w * h];
            int[] rgb = new int[w * Math.min(h, 16)];
            for (int row = 0; row < h; row += 16) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int count = Math.min(16, h - row);
                b.getPixels(rgb, 0, w, 0, row, w, count);
                Codes.luminance(rgb, w * count, y, row * w);
            }
        } finally {
            b.recycle();
        }
        return new Codes.Reader().photo(y, w, h);
    }

    static Bitmap render(BitMatrix modules, int size) {
        // Pure black and white are represented exactly in RGB_565. Integer coordinates
        // and no antialiasing keep even dense QR modules sharp in the exported PNG.
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        Paint ink = new Paint(0);
        ink.setColor(Color.BLACK);
        Codes.paint(modules, size, (l, t, r, b) -> canvas.drawRect(l, t, r, b, ink));
        return image;
    }

    static void write(BitMatrix modules, OutputStream output) throws IOException {
        if (output == null) throw new IOException();
        Bitmap b = render(modules, 1200);
        try {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException();
            output.flush();
        } finally {
            b.recycle();
        }
    }
}
