package app.luma.qr;

import static android.graphics.Shader.TileMode.CLAMP;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/** Vector glass surfaces, lighting and the viewfinder. All sizes are density independent. */
final class Optics {
    static final int PANEL = 0,
            PILL = 1,
            ACTION = 2,
            ACTIVE = 3,
            FIELD = 4,
            DANGER = 5,
            TRANSLUCENT = 6;
    static final int WHITE = 0xfff7faff, MUTED = 0xffb3c2de, AQUA = 0xff85f6ed, INK = 0xff052336;

    static int mix(int a, int b, float f) {
        return Color.argb(
                Math.round(Color.alpha(a) * (1 - f) + Color.alpha(b) * f),
                Math.round(Color.red(a) * (1 - f) + Color.red(b) * f),
                Math.round(Color.green(a) * (1 - f) + Color.green(b) * f),
                Math.round(Color.blue(a) * (1 - f) + Color.blue(b) * f));
    }

    static final class Glass extends Drawable {
        final float r, d;
        final int kind;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect = new RectF();
        Shader tint, rim;

        Glass(float density, float radius, int style) {
            d = density;
            r = radius * d;
            kind = style;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            float w = bounds.width(), h = bounds.height(), inset = Math.max(0.5f, d * 0.52f);
            rect.set(bounds);
            rect.inset(inset, inset);
            int[] colors;
            switch (kind) {
                case PILL:
                    colors = new int[] {0xc83a4969, 0xc71b2641, 0xd0222c4a};
                    break;
                case ACTION:
                    colors = new int[] {0xffa3fff3, 0xff82edfa, 0xffa3cbff};
                    break;
                case ACTIVE:
                    colors = new int[] {0x603fcbd8, 0x423eafdc, 0x465b86ce};
                    break;
                case FIELD:
                    colors = new int[] {0x98202b48, 0xb00c152a, 0x901b2440};
                    break;
                case DANGER:
                    colors = new int[] {0xbc63364f, 0x8837223e, 0x96432f4d};
                    break;
                case TRANSLUCENT:
                    colors = new int[] {0x3dffffff, 0x17addcff, 0x29c3b9ff};
                    break;
                default:
                    colors = new int[] {0xdf293959, 0xda121c36, 0xe01d2445};
            }
            tint = new LinearGradient(0, 0, w * 0.38f, Math.max(h, 1), colors, null, CLAMP);
            int high =
                    kind == ACTION
                            ? 0xdcffffff
                            : kind == ACTIVE ? 0x9ca7fff8 : kind == FIELD ? 0x46c9e6ff : 0x9ae3f6ff;
            rim =
                    new LinearGradient(
                            0,
                            0,
                            Math.max(w, 1),
                            Math.max(h, 1),
                            new int[] {high, 0x34bce7ff, 0x18b6cffc, 0x63e2e1ff},
                            new float[] {0, .39f, .68f, 1},
                            CLAMP);
        }

        public void draw(Canvas c) {
            if (rect.width() <= 0) return;
            p.setStyle(Paint.Style.FILL);
            p.setShader(tint);
            c.drawRoundRect(rect, r, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(d * .87f, 1));
            p.setShader(rim);
            c.drawRoundRect(rect, r, r, p);
            p.setShader(null);
        }

        public void setAlpha(int a) {
            p.setAlpha(a);
        }

        public void setColorFilter(ColorFilter f) {
            p.setColorFilter(f);
        }

        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Static refraction pattern. Draw once into a cached bitmap to avoid per-frame overdraw. */
    static final class Backdrop extends View {
        final Paint p =
                new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap art;

        Backdrop(Context c) {
            super(c);
        }

        void glow(Canvas c, float x, float y, float radius, int color) {
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            p.setShader(
                    new RadialGradient(
                            x, y, radius, new int[] {color, color & 0xffffff}, null, CLAMP));
            c.drawCircle(x, y, radius, p);
            p.setShader(null);
        }

        void wave(Canvas c, int pass, int[] palette) {
            Path band = new Path();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.3f);
            for (int i = 0; i < 180; i++) {
                float t = i / 179f;
                band.rewind();
                if (pass == 0) {
                    band.moveTo(-60, 74 + 180 * t);
                    band.cubicTo(105, 115 + 275 * t, 170, 462 + 110 * t, 460, 405 - 20 * t);
                } else if (pass == 1) {
                    band.moveTo(-65, 485 + 165 * t);
                    band.cubicTo(125, 372 + 225 * t, 217, 528 - 380 * t, 465, 83 + 159 * t);
                } else {
                    band.moveTo(-65, 590 + 280 * t);
                    band.cubicTo(74, 928 - 150 * t, 292, 745 - 160 * t, 475, 555 + 24 * t);
                }
                float a = t * (palette.length - 1);
                int ix = Math.min(palette.length - 2, (int) a);
                p.setColor(mix(palette[ix], palette[ix + 1], a - ix));
                c.drawPath(band, p);
            }
        }

        Bitmap render() {
            Bitmap out = Bitmap.createBitmap(900, 1900, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.scale(900f / 400, 1900f / 840);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            p.setShader(
                    new LinearGradient(
                            0,
                            0,
                            220,
                            840,
                            new int[] {0xff09152c, 0xff0a122a, 0xff070e20, 0xff10152d},
                            null,
                            CLAMP));
            c.drawPaint(p);
            p.setShader(null);
            glow(c, 2, 188, 270, 0xb90a7999);
            glow(c, 382, 300, 272, 0xbb5240bf);
            glow(c, 105, 465, 235, 0x894441be);
            wave(
                    c,
                    0,
                    new int[] {
                        0x0555dfff,
                        0x2225cbe6,
                        0x552bdfff,
                        0x33238dce,
                        0x663887ff,
                        0x117d77db,
                        0x047a5ac6
                    });
            wave(
                    c,
                    1,
                    new int[] {
                        0x145fd8f5,
                        0x998deaff,
                        0x3141bff9,
                        0x553751db,
                        0x4b5332c9,
                        0x65736ffe,
                        0x1d7b6afc,
                        0x005938c1
                    });
            glow(c, 386, 175, 148, 0x666762ff);
            glow(c, 0, 548, 130, 0x7d007ebd);
            glow(c, 340, 715, 210, 0x706531c8);
            wave(
                    c,
                    2,
                    new int[] {
                        0x026d7fb8, 0x091b7bc5, 0x305da8d9, 0x576a7afa, 0x236b55e5, 0x027b60d9
                    });
            glow(c, 0, 826, 160, 0x863798b6);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            p.setShader(
                    new LinearGradient(
                            0,
                            0,
                            0,
                            840,
                            new int[] {0x4c00091d, 0x0b00091d, 0x1f020720, 0x8205091e, 0x2103091b},
                            new float[] {0, .22f, .47f, .69f, 1},
                            CLAMP));
            c.drawPaint(p);
            p.setShader(null);
            return out;
        }

        @Override
        public void onDraw(Canvas c) {
            if (art == null) art = render();
            p.setAlpha(255);
            c.drawBitmap(art, null, new Rect(0, 0, getWidth(), getHeight()), p);
        }
    }

    /** Decorative floating glass tile, visually distinct from scannable output. */
    static final class Crystal extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Crystal(Context c) {
            super(c);
        }

        void box(
                Canvas c, float l, float t, float w, float h, float r, int a, int b, float stroke) {
            p.setStyle(stroke == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setAlpha(255);
            p.setShader(new LinearGradient(l, t, l + w, t + h, a, b, CLAMP));
            c.drawRoundRect(l, t, l + w, t + h, r, r, p);
            p.setShader(null);
        }

        void glint(Canvas c, float x, float y, float r, int color) {
            Path path = new Path();
            path.moveTo(x, y - r);
            path.quadTo(x + r * .12f, y - r * .13f, x + r, y);
            path.quadTo(x + r * .12f, y + r * .13f, x, y + r);
            path.quadTo(x - r * .12f, y + r * .13f, x - r, y);
            path.quadTo(x - r * .12f, y - r * .13f, x, y - r);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            c.drawPath(path, p);
        }

        public void onDraw(Canvas c) {
            float scale = Math.min(getWidth(), getHeight()) / 192f;
            c.translate(getWidth() / 2f - 96 * scale, getHeight() / 2f - 96 * scale);
            c.scale(scale, scale);
            p.setAlpha(255);
            p.setShader(
                    new RadialGradient(
                            91,
                            92,
                            95,
                            new int[] {0xbb65e6fc, 0x584e9fff, 0x003456ff},
                            null,
                            CLAMP));
            c.drawCircle(91, 92, 95, p);
            p.setShader(null);
            c.save();
            c.rotate(11, 99, 98);
            box(c, 36, 39, 126, 126, 31, 0x8b8cf0ff, 0x568b50ff, 0);
            box(c, 36, 39, 126, 126, 31, 0xc690ffff, 0xc5c3a9ff, 1.3f);
            c.restore();
            c.save();
            c.rotate(-10, 95, 96);
            box(c, 30, 34, 126, 126, 31, 0xff56bace, 0xff584cc8, 0);
            box(c, 30, 31, 126, 126, 31, 0xff9bfafa, 0xff8779fa, 0);
            box(c, 31, 30, 124, 124, 30, 0xffbffeff, 0xff7466fa, 0);
            box(c, 34, 33, 118, 118, 27, 0xff45c5e3, 0xff5746bf, 0);
            box(c, 35, 34, 116, 116, 27, 0xff56d4ef, 0xff8073f2, 0);
            box(c, 30, 30, 126, 126, 31, 0xfff9ffff, 0x8bc4ceff, 1);
            Path highlight = new Path();
            highlight.moveTo(36, 85);
            highlight.lineTo(36, 63);
            highlight.quadTo(36, 34, 64, 34);
            highlight.lineTo(120, 34);
            highlight.quadTo(140, 34, 147, 51);
            highlight.cubicTo(114, 53, 92, 96, 36, 85);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            p.setShader(new LinearGradient(36, 35, 125, 89, 0x95ffffff, 0x0bffffff, CLAMP));
            c.drawPath(highlight, p);
            p.setShader(null);
            for (int i = 0; i < 3; i++) {
                float x = i == 1 ? 103 : 55, y = i == 2 ? 102 : 54;
                box(c, x, y + 1.6f, 27, 27, 5, 0x985068cd, 0x934546a5, 7);
                box(c, x, y, 27, 27, 5, 0xffffffff, 0xffd7faff, 7);
                box(c, x + 10, y + 10, 7, 7, 2, 0xffffffff, 0xffdcfdff, 0);
            }
            glint(c, 116, 115, 22, 0xfff6ffff);
            c.restore();
            glint(c, 157, 31, 10, 0xffedffff);
            glint(c, 168, 18, 4, 0xffc7e4ff);
            glint(c, 26, 145, 5, 0xff9af5fc);
        }
    }

    static final class Finder extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path line = new Path();
        final float d;
        boolean live;

        Finder(Context c, boolean active) {
            super(c);
            live = active;
            d = getResources().getDisplayMetrics().density;
        }

        @Override
        public void onDraw(Canvas c) {
            float s = getWidth(), a = 5 * d, b = s - a, r = s * .114f, l = s * .208f;
            p.setStyle(Paint.Style.FILL);
            if (!live) {
                p.setAlpha(255);
                p.setShader(
                        new LinearGradient(
                                a,
                                a,
                                b,
                                b,
                                new int[] {0x339ceaff, 0x38113368, 0x24594fcd, 0x3f9599ff},
                                null,
                                CLAMP));
                c.drawRoundRect(a, a, b, b, r, r, p);
                p.setShader(null);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d);
            p.setColor(0x43f0ffff);
            c.drawRoundRect(a, a, b, b, r, r, p);
            line.rewind();
            line.moveTo(a, a + l);
            line.lineTo(a, a + r);
            line.arcTo(a, a, a + 2 * r, a + 2 * r, 180, 90, false);
            line.lineTo(a + l, a);
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int k = 0; k < 4; k++) {
                p.setStrokeWidth(8 * d);
                p.setColor(0x2a97e8ff);
                c.drawPath(line, p);
                p.setStrokeWidth(3.5f * d);
                p.setAlpha(255);
                p.setShader(
                        new LinearGradient(
                                a,
                                a + l,
                                a + l,
                                a,
                                k == 2 ? 0xffbeadff : 0xff76effb,
                                k == 2 ? 0xfff3eaff : 0xffefffff,
                                CLAMP));
                c.drawPath(line, p);
                p.setShader(null);
                c.rotate(90, s / 2, s / 2);
            }
            if (live) {
                float sy = s * (.5f + .38f * (float) Math.sin(SystemClock.uptimeMillis() * .00235));
                p.setStyle(Paint.Style.FILL);
                p.setAlpha(255);
                p.setShader(
                        new LinearGradient(
                                0,
                                sy - 20 * d,
                                0,
                                sy + 1,
                                new int[] {0x0068ffec, 0x5168ffec},
                                null,
                                CLAMP));
                c.drawRect(a + 7 * d, sy - 20 * d, b - 7 * d, sy, p);
                p.setAlpha(255);
                p.setShader(
                        new LinearGradient(
                                a,
                                0,
                                b,
                                0,
                                new int[] {
                                    0x007ffff3, 0xff80fff5, 0xffefffff, 0xff80fff5, 0x007ffff3
                                },
                                null,
                                CLAMP));
                c.drawRoundRect(a, sy - d, b, sy + d, d, d, p);
                p.setShader(null);
                postInvalidateDelayed(30);
            }
        }
    }

    static final class Vignette extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Finder frame;

        Vignette(Context c, Finder f) {
            super(c);
            frame = f;
        }

        public void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), r = frame.getWidth() * .114f;
            Path clip = new Path();
            int[] pos = new int[2], off = new int[2];
            frame.getLocationInWindow(pos);
            getLocationInWindow(off);
            int x = pos[0] - off[0], y = pos[1] - off[1];
            clip.addRoundRect(
                    x + 5 * d,
                    y + 5 * d,
                    x + frame.getWidth() - 5 * d,
                    y + frame.getHeight() - 5 * d,
                    r,
                    r,
                    Path.Direction.CW);
            c.clipOutPath(clip);
            p.setAlpha(255);
            p.setShader(
                    new LinearGradient(
                            0,
                            0,
                            0,
                            Math.max(h, 1),
                            new int[] {0xc0040a20, 0x68061028, 0x7008152a, 0xe6040a20},
                            new float[] {0, .29f, .54f, 1},
                            CLAMP));
            c.drawRect(0, 0, w, h, p);
        }
    }
}
