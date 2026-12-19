package app.luma.qr;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.*;

/** Shares just the selected PNG with a temporary read grant. */
public final class PngProvider extends ContentProvider {
    static String authority(Context context) {
        return context.getPackageName() + ".images";
    }

    public boolean onCreate() {
        return true;
    }

    private File path(Uri uri) {
        String name = uri.getLastPathSegment();
        if (!authority(getContext()).equals(uri.getAuthority())
                || uri.getPathSegments().size() != 1
                || name == null
                || !name.matches("Luma-[a-f0-9-]{36}\\.png")) throw new IllegalArgumentException();
        return new File(getContext().getCacheDir(), name);
    }

    public String getType(Uri uri) {
        return "image/png";
    }

    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(path(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(Uri uri, String[] columns, String selection, String[] args, String sort) {
        File f = path(uri);
        if (columns == null)
            columns = new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = c.newRow();
        for (String col : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) row.add(f.getName());
            else if (OpenableColumns.SIZE.equals(col)) row.add(f.length());
            else row.add(null);
        }
        return c;
    }

    public Uri insert(Uri u, ContentValues v) {
        throw new UnsupportedOperationException();
    }

    public int delete(Uri u, String q, String[] a) {
        throw new UnsupportedOperationException();
    }

    public int update(Uri u, ContentValues v, String q, String[] a) {
        throw new UnsupportedOperationException();
    }
}
