package app.luma.qr;

import static android.graphics.Shader.TileMode.CLAMP;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Monochrome materials. No captured background bitmaps or frame-by-frame shaders. */
final class Optics {
    static final int PANEL = 0, PILL = 1, ACTION = 2, ACTIVE = 3, FIELD = 4, DANGER = 5;
    static final int WHITE = 0xfff5f5f5, MUTED = 0xffa0a0a0, INK = Color.BLACK;
    static final int SURFACE = 0xff0d0d0d, GLASS = 0xff141414, SELECTED = 0xff202020;
    static final int INACTIVE = 0xff707070, SUCCESS = 0xff92d3a7, ERROR = 0xffd69b9b;
    static final int DIVIDER = 0x1affffff;
    static final int PRESS_MS = 95, RELEASE_MS = 175, TAB_MS = 220, APPEAR_MS = 220;

    /** Native vertical materials from LumaText 1.2.1 Glass.glass/surface/solid. */
    static final class Glass extends GradientDrawable {
        private static final int[] CARD = {0xff131313, SURFACE, 0xff0a0a0a};
        private static final int[] BUTTON = {0xff191919, GLASS, 0xff101010};
        private static final int[] PRIMARY = {0xff272727, SELECTED, 0xff1a1a1a};

        Glass(float density, float radius, int kind) {
            super(Orientation.TOP_BOTTOM,
                    kind == PANEL ? CARD : kind == ACTION || kind == ACTIVE ? PRIMARY : BUTTON);
            setCornerRadius(radius * density);
            if (kind == FIELD) setColor(SURFACE);
            setStroke(Math.max(1, Math.round(density * .65f)),
                    kind == ACTION || kind == ACTIVE ? 0x44ffffff
                    : kind == PANEL ? 0x22ffffff : kind == FIELD ? DIVIDER : 0x26ffffff);
        }
    }

    /** LumaText Cover's stacked graphite pages, adapted to the QR emblem.
     *  All materials and paths are cached; there is no animation, bitmap or blur. */
    static final class Crystal extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path glyph = new Path();
        private final Shader aura = new RadialGradient(170, 103, 159,
                new int[]{0xff484b51, 0xff1a1c21, 0x0009090a},
                new float[]{0, .58f, 1}, CLAMP);
        private final Shader front = new LinearGradient(110, 25, 205, 158,
                new int[]{0xff666970, 0xff323338, 0xff1a1b1d, 0xff303135},
                new float[]{0, .33f, .78f, 1}, CLAMP);
        private final Shader edge = new LinearGradient(135, 22, 177, 150,
                new int[]{0xffffffff, 0x40ffffff, 0x86ffffff}, null, CLAMP);
        private final Shader foil = new LinearGradient(155, 57, 195, 128,
                new int[]{0xffffffff, 0xffe6e7ea, 0xff9fa1a7}, null, CLAMP);
        private final Shader under = new LinearGradient(137, 19, 160, 156,
                new int[]{0xff85888e, 0xff37393d, 0xff131418}, null, CLAMP);

        Crystal(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            glyph.setFillType(Path.FillType.EVEN_ODD);
            finder(139, 61);
            finder(177, 61);
            finder(139, 99);
            // The asymmetrical bottom-right QR modules mirror the launcher symbol.
            glyph.moveTo(171, 96);
            glyph.lineTo(188, 96); glyph.lineTo(188, 107);
            glyph.lineTo(195, 107); glyph.lineTo(195, 94);
            glyph.lineTo(205, 94); glyph.lineTo(205, 115);
            glyph.lineTo(191, 115); glyph.lineTo(191, 125);
            glyph.lineTo(179, 125); glyph.lineTo(179, 109);
            glyph.lineTo(171, 109); glyph.close();
        }

        private void finder(float x, float y) {
            glyph.addRoundRect(x, y, x + 24, y + 24, 2, 2, Path.Direction.CW);
            glyph.addRect(x + 6, y + 6, x + 18, y + 18, Path.Direction.CW);
            glyph.addRect(x + 9, y + 9, x + 15, y + 15, Path.Direction.CW);
        }

        private void paper(Canvas c, int tilt, int dx, int dy, Shader bg, boolean main) {
            c.save();
            c.translate(dx, dy);
            c.rotate(tilt, 170, 98);
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(0x41000000);
            c.drawRoundRect(121, 33, 224, 164, 14, 14, p);
            p.setShader(bg);
            p.setAlpha(255);
            c.drawRoundRect(119, 28, 221, 158, 13, 13, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.1f);
            p.setShader(edge);
            p.setAlpha(main ? 245 : 135);
            c.drawRoundRect(119, 28, 221, 158, 13, 13, p);
            if (main) {
                p.setStyle(Paint.Style.FILL);
                p.setShader(foil);
                p.setAlpha(255);
                c.drawPath(glyph, p);
            }
            p.setShader(null);
            c.restore();
        }

        @Override protected void onDraw(Canvas c) {
            float scale = Math.min(getWidth() / 220f, getHeight() / 195f);
            if (scale <= 0) return;
            int save = c.save();
            c.translate(getWidth() / 2f - 170 * scale, getHeight() / 2f - 97 * scale);
            c.scale(scale, scale);
            p.setStyle(Paint.Style.FILL);
            p.setShader(aura);
            p.setAlpha(255);
            c.drawRect(-120, -60, 460, 260, p);
            p.setShader(null);
            paper(c, -16, -24, 5, under, false);
            paper(c, 14, 23, 4, under, false);
            paper(c, -3, 0, -1, front, true);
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
