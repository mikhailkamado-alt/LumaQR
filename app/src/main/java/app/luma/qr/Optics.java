package app.luma.qr;

import static android.graphics.Shader.TileMode.CLAMP;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Monochrome materials. No captured background bitmaps or frame-by-frame shaders. */
final class Optics {
    static final int PANEL = 0, PILL = 1, ACTION = 2, ACTIVE = 3, FIELD = 4, DANGER = 5;
    static final int WHITE = 0xfff5f5f5, MUTED = 0xffa0a0a0, INK = Color.BLACK;
    static final int SURFACE = 0xff0d0d0d, GLASS = 0xff141414, SELECTED = 0xff202020;
    static final int INACTIVE = 0xff707070, SUCCESS = 0xff92d3a7, ERROR = 0xffd69b9b;
    static final int DIVIDER = 0x16ffffff;
    static final int PRESS_MS = 100, RELEASE_MS = 155, TAB_MS = 220;

    static final class Glass extends Drawable {
        private static final int[][] FILLS = {
            {0xff171717, SURFACE, 0xff090909, 0xff0c0c0c},
            {0xee202020, 0xee141414, 0xf0090909, 0xf00d0d0d},
            {0xff303030, SELECTED, 0xff141414, 0xff181818},
            {0xff252525, SELECTED, 0xff151515, 0xff181818},
            {0xff101010, 0xff0c0c0c, 0xff0d0d0d, 0xff101010},
            {0xff201919, 0xff171212, 0xff100d0d, 0xff151010}
        };
        private static final float[] STOPS = {0, .23f, .8f, 1};
        private static final float[] RIM_STOPS = {0, .23f, .52f, .78f, 1};
        private final float radius, stroke;
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final RectF rect = new RectF();
        private Shader tint, rim;

        Glass(float density, float radius, int kind) {
            this.radius = radius * density;
            this.kind = kind;
            stroke = Math.max(1f, density * .65f);
        }

        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) {
                rect.setEmpty();
                return;
            }
            rect.set(b);
            rect.inset(stroke / 2f, stroke / 2f);
            tint = new LinearGradient(b.left, b.top, b.left + b.height() * .045f, b.bottom,
                    FILLS[kind], STOPS, CLAMP);
            int shine = kind == ACTION ? 0x69ffffff : kind == ACTIVE ? 0x48ffffff
                    : kind == FIELD ? 0x25ffffff : kind == DANGER ? 0x54d69b9b : 0x50ffffff;
            rim = new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[] {shine, 0x24ffffff, 0x16ffffff, 0x1bffffff, 0x32ffffff},
                    RIM_STOPS, CLAMP);
        }

        @Override public void draw(Canvas canvas) {
            if (rect.isEmpty()) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(tint);
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setShader(rim);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(), radius); }
        @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** One static vector, matching the launcher artwork. */
    static final class Crystal extends View {
        private final Drawable logo;
        Crystal(Context c) {
            super(c);
            logo = c.getDrawable(R.drawable.icon_plate).mutate();
        }
        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            int side = Math.min(w, h);
            logo.setBounds((w-side)/2, (h-side)/2, (w+side)/2, (h+side)/2);
        }
        @Override public void onDraw(Canvas c) { logo.draw(c); }
    }

    static final class Finder extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path corner = new Path();
        private final float d;
        private final boolean live;
        private final RectF bounds = new RectF();
        private Shader border;
        private boolean recognized;

        void recognized() { recognized = true; invalidate(); }
        private float radius;

        Finder(Context c, boolean active) {
            super(c);
            live = active;
            d = getResources().getDisplayMetrics().density;
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            float a = 5 * d, length = w * .208f;
            radius = w * .114f;
            bounds.set(a, a, w - a, h - a);
            corner.rewind();
            corner.moveTo(a, a + length);
            corner.lineTo(a, a + radius);
            corner.arcTo(a, a, a + 2 * radius, a + 2 * radius, 180, 90, false);
            corner.lineTo(a + length, a);
            if (w > 0) border = new LinearGradient(a, a, a + length, a + length,
                    WHITE, 0xffdedede, CLAMP);
        }

        @Override public void onDraw(Canvas c) {
            if (bounds.isEmpty()) return;
            if (!live) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x09ffffff);
                c.drawRoundRect(bounds, radius, radius, p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(.65f * d);
            p.setColor(recognized ? SUCCESS : 0x38ffffff);
            c.drawRoundRect(bounds, radius, radius, p);
            int save = c.save();
            for (int k = 0; k < 4; k++) {
                if (live) {
                    p.setStrokeWidth(2.8f * d);
                    p.setColor(0x55000000);
                    c.drawPath(corner, p);
                }
                p.setStrokeWidth(1.7f * d);
                p.setColor(recognized ? SUCCESS : WHITE);
                p.setShader(recognized ? null : border);
                c.drawPath(corner, p);
                p.setShader(null);
                c.rotate(90, getWidth() / 2f, getHeight() / 2f);
            }
            c.restoreToCount(save);
        }
    }

    static final class Vignette extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Finder frame;
        private final Path shade = new Path();
        private final int[] pos = new int[2], off = new int[2];

        Vignette(Context c, Finder f) {
            super(c);
            frame = f;
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            p.setShader(new LinearGradient(0, 0, 0, Math.max(h, 1),
                    new int[] {Color.BLACK, Color.BLACK, 0x8c000000, 0x85000000, Color.BLACK, Color.BLACK},
                    new float[] {0, .10f, .31f, .54f, .82f, 1}, CLAMP));
        }

        @Override public void onDraw(Canvas c) {
            float a = 5 * getResources().getDisplayMetrics().density;
            float radius = frame.getWidth() * .114f;
            frame.getLocationInWindow(pos);
            getLocationInWindow(off);
            int x = pos[0] - off[0], y = pos[1] - off[1];
            shade.rewind();
            shade.setFillType(Path.FillType.EVEN_ODD);
            shade.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            if (frame.getWidth() > 2 * a) {
                shade.addRoundRect(x + a, y + a, x + frame.getWidth() - a,
                        y + frame.getHeight() - a, radius, radius, Path.Direction.CW);
            }
            c.drawPath(shade, p);
        }
    }
}
