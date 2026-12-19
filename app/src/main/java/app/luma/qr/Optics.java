package app.luma.qr;

import static android.graphics.Shader.TileMode.CLAMP;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Monochrome materials. No captured background bitmaps or frame-by-frame shaders. */
final class Optics {
    static final int PANEL = 0, PILL = 1, ACTION = 2, ACTIVE = 3, FIELD = 4, DANGER = 5;
    static final int WHITE = Color.WHITE, MUTED = 0xffb5b5b5, INK = 0xff101010;

    static final class Glass extends Drawable {
        private static final int[][] FILLS = {
            {0xe52b2b2b, 0xee181818, 0xec111111, 0xe91c1c1c},
            {0xd3393939, 0xe4232323, 0xe1191919, 0xd8272727},
            {0xffffffff, 0xfff4f4f4, 0xffdedede, 0xffededed},
            {0xee555555, 0xf23a3a3a, 0xea303030, 0xe7404040},
            {0xd8090909, 0xda0e0e0e, 0xda111111, 0xd91b1b1b},
            {0xeb2e2e2e, 0xe81d1d1d, 0xe8111111, 0xe7222222}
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
            stroke = Math.max(1f, density * .82f);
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
            int shine = kind == ACTION ? WHITE : kind == ACTIVE ? 0xabffffff
                    : kind == FIELD ? 0x32ffffff : kind == DANGER ? 0xaaffffff : 0x81ffffff;
            rim = new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[] {shine, 0x30ffffff, 0x13ffffff, 0x2dffffff, 0x72ffffff},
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

    /** The original QR emblem, held between two graphite glass plates. */
    static final class Crystal extends View {
        private final Glass back = new Glass(1.25f, 24f, PANEL);
        private final Glass front = new Glass(1.35f, 23f, PILL);
        private final Drawable logo;
        private final Paint reflection = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arc = new Path();

        Crystal(Context c) {
            super(c);
            back.setBounds(36, 36, 160, 160);
            front.setBounds(31, 31, 157, 157);
            logo = c.getDrawable(R.drawable.icon_front).mutate();
            logo.setBounds(15, 15, 173, 173);
            arc.moveTo(34, 86);
            arc.lineTo(34, 62);
            arc.quadTo(34, 34, 62, 34);
            arc.lineTo(125, 34);
            arc.quadTo(145, 34, 151, 51);
            arc.cubicTo(110, 53, 89, 92, 34, 86);
            reflection.setShader(new LinearGradient(36, 35, 115, 91, 0x39ffffff, 0x00ffffff, CLAMP));
        }

        @Override public void onDraw(Canvas c) {
            float scale = Math.min(getWidth(), getHeight()) / 192f;
            int save = c.save();
            c.translate(getWidth() / 2f - 96 * scale, getHeight() / 2f - 96 * scale);
            c.scale(scale, scale);
            c.rotate(10, 98, 98);
            back.draw(c);
            c.rotate(-18, 98, 98);
            front.draw(c);
            c.drawPath(arc, reflection);
            logo.draw(c);
            c.restoreToCount(save);
        }
    }

    static final class Finder extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path corner = new Path();
        private final float d;
        private final boolean live;
        private final RectF bounds = new RectF();
        private Shader border;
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
                    WHITE, 0xffb6b6b6, CLAMP);
        }

        @Override public void onDraw(Canvas c) {
            if (bounds.isEmpty()) return;
            if (!live) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x09ffffff);
                c.drawRoundRect(bounds, radius, radius, p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d);
            p.setColor(0x42ffffff);
            c.drawRoundRect(bounds, radius, radius, p);
            int save = c.save();
            for (int k = 0; k < 4; k++) {
                if (live) {
                    p.setStrokeWidth(5.5f * d);
                    p.setColor(0x73000000);
                    c.drawPath(corner, p);
                }
                p.setStrokeWidth(3.2f * d);
                p.setColor(WHITE);
                p.setShader(border);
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
                    new int[] {0xf0000000, 0x8c000000, 0x8a000000, 0xd9000000, Color.BLACK},
                    new float[] {0, .31f, .54f, .78f, 1}, CLAMP));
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
