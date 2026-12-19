package app.luma.qr;

import com.google.zxing.common.BitMatrix;

public final class CodesTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    public static void main(String[] args) throws Exception {
        String ssid = "Сеть; 2,4", pass = "a:b;c\u0021";
        String wifi = Codes.wifi(ssid, pass);
        for (String s :
                new String[] {
                    "https://example.org/scan?demo=1",
                    "Привет, мир! 🌘",
                    "tel:+79121234567",
                    wifi,
                    "user@example.org",
                    "WIFI:T:nopass;S:test;;"
                }) {
            BitMatrix matrix = Codes.generate(s, 560);
            int w = matrix.getWidth();
            int[] rgb = new int[w * w];
            byte[] lum = new byte[w * w];
            for (int y = 0; y < w; y++)
                for (int x = 0; x < w; x++) {
                    boolean black = matrix.get(x, y);
                    rgb[y * w + x] = black ? 0xff000000 : 0xffffffff;
                    lum[y * w + x] = (byte) (black ? 0 : 255);
                }
            check(s.equals(Codes.decodeImage(rgb, w, w)), "gallery " + s);
            check(s.equals(Codes.decodeCamera(lum, w, w, 0)), "camera " + s);
            for (int i = 0; i < rgb.length; i++) rgb[i] ^= 0xffffff;
            check(s.equals(Codes.decodeImage(rgb, w, w)), "inverse " + s);
            System.out.println("OK  " + Codes.parse(s).title());
        }
        check(Codes.privateCode(wifi), "wifi history");
        check(
                Codes.parse(wifi).password.equals(pass) && Codes.parse(wifi).ssid.equals(ssid),
                "wifi escaping");
        check(Codes.parse("https://пример.рф/путь").kind == Codes.LINK, "unicode domain");
        check(Codes.parse("javascript:alert(1)").target == null, "unsafe URL");
        check(Codes.parse("https://abc@example.com/").target == null, "ambiguous URL");
        check(Codes.parse("file:///data/example").target == null, "local file");
        check(Codes.decodeImage(new int[40000], 200, 200) == null, "no QR");
        int w = 1280, h = 720;
        int[] rgb = new int[w * h];
        byte[] y = new byte[w * h];
        BitMatrix code = Codes.generate("https://example.org/camera", 320);
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                boolean dark = code.get((i + 160) % 320, (j + 120) % 320);
                y[j * w + i] = (byte) (dark ? 16 : 235);
                rgb[j * w + i] = dark ? 0xff0a1228 : 0xffffffff;
            }
        check(
                "https://example.org/camera".equals(Codes.decodeCamera(y, w, h, 2)),
                "center code among adjacent labels");
        check(
                "https://example.org/camera".equals(Codes.decodeImage(rgb, w, h)),
                "center code in a photo");
        System.out.println("All checks passed.");
    }
}
