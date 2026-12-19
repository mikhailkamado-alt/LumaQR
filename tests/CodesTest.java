package app.luma.qr;

import com.google.zxing.common.BitMatrix;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class CodesTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    private static String decodeImage(int[] rgb, int w, int h) {
        byte[] y = new byte[w * h];
        Codes.luminance(rgb, rgb.length, y, 0);
        return new Codes.Reader().photo(y, w, h);
    }

    private static String decodeCamera(byte[] y, int w, int h, int index) {
        FrameDecoder decoder = new FrameDecoder();
        decoder.capture(ByteBuffer.wrap(y), w, h, w, 1, index);
        return decoder.read();
    }

    private static void testPlanes() throws Exception {
        int w = 803, h = 525;
        String raw = "Luma QR / Привет";
        BitMatrix m = Codes.generate(raw, 222);
        FrameDecoder frames = new FrameDecoder();
        for (int step : new int[]{1, 2}) {
            int stride = w * step + 21, pad = 17;
            ByteBuffer plane = ByteBuffer.allocateDirect(h * stride + pad);
            for (boolean inverse : new boolean[]{true, false}) {
                for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
                    int x = i - (w - 222) / 2, y = j - (h - 222) / 2;
                    boolean dark = x >= 0 && y >= 0 && x < 222 && y < 222 && m.get(x, y);
                    plane.put(pad + j * stride + i * step, (byte) (dark ^ inverse ? 12 : 244));
                }
                for (int phase = 0; phase < 6; phase++) {
                    if (inverse && (phase & 1) != 0) continue;
                    plane.position(pad);
                    frames.capture(plane, w, h, stride, step, phase);
                    check(raw.equals(frames.read()), "Y plane stride " + step + ", phase " + phase);
                }
            }
        }
        try {
            frames.capture(ByteBuffer.allocate(4), 500, 300, 500, 1, 0);
            throw new AssertionError("short plane");
        } catch (IllegalArgumentException expected) {}
        int[] rgb = {0, 0xff293a3b, 0xffbbbbbb, 0xffffffff, 0xfff04d61};
        byte[] y = new byte[5];
        Codes.luminance(rgb, rgb.length, y, 0);
        check(Arrays.equals(y, new com.google.zxing.RGBLuminanceSource(5, 1, rgb).getMatrix()),
                "gallery matches ZXing RGB");
    }

    private static void testGate() {
        ScanGate gate = new ScanGate();
        check(gate.candidate("A", 0, 1), "initial label");
        gate.delivered("A");
        gate.restart();
        for (int i = 0; i < 36; i++)
            check(!gate.candidate(i % 3 == 0 ? "A" : null, i, 1000 + i * 120),
                    "stationary duplicate");
        check(gate.candidate("B", 2, 5700), "different label");
        gate.delivered("B");
        gate.candidate(null, 0, 6000);
        gate.candidate(null, 6, 6500);
        check(!gate.candidate("B", 1, 6600), "short dropout");
        gate.candidate(null, 0, 7000);
        gate.candidate(null, 6, 8000);
        check(gate.candidate("B", 0, 8200), "rescan after removal");
    }

    private static void testHistory() {
        History log = new History();
        check(!log.record("disabled", false, false), "disabled history");
        for (String secret : new String[]{"  WiFi:", "dpp:abc", "OTPAuth:123",
                "otpauth-migration://a", "\ufeffWIFI:T:WPA;S:Private;P:xxx;;"})
            check(!log.record(secret, false, true), "exclude private data");
        check(log.entries.isEmpty(), "history must be empty");
        for (int i = 0; i < History.LIMIT; i++) log.record("label " + i, true, true);
        log.find("label 0").star = true;
        log.record("Привет", false, true);
        check(log.entries.size() == History.LIMIT, "history limit");
        check(log.find("label 0").star && log.find("label 1") == null, "keep oldest star");
        check(log.entries.get(0).matches("прив"), "case insensitive filter");
        log.record("label 0", false, true);
        History.Entry first = log.entries.get(0);
        check(first.text.equals("label 0") && !first.made && first.star, "rescan retains star");
        check(log.entries.size() == History.LIMIT, "unique");
        History pending = new History();
        pending.record("label 0", true, true);
        pending.merge(log.entries);
        check(pending.entries.size() == History.LIMIT && pending.entries.get(0).star
                && pending.entries.get(0).made, "merge scan before asynchronous restore");
    }

    private static void testOutput() throws Exception {
        for (String text : new String[]{"A", "Пример 123", Codes.wifi("Сеть", "п;а:р,оль"),
                new String(new char[1450]).replace('\0', 'z')}) {
            BitMatrix minimal = Codes.generate(text, 1);
            for (int size : new int[]{300, 503, 1200}) {
                BitMatrix raster = new BitMatrix(size);
                Codes.paint(minimal, size, (l, t, r, b) -> raster.setRegion(l, t, r - l, b - t));
                check(raster.equals(Codes.generate(text, size)), "pixel equivalence " + size);
            }
        }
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
            check(s.equals(decodeImage(rgb, w, w)), "gallery " + s);
            check(s.equals(decodeCamera(lum, w, w, 0)), "camera " + s);
            for (int i = 0; i < rgb.length; i++) rgb[i] ^= 0xffffff;
            check(s.equals(decodeImage(rgb, w, w)), "inverse " + s);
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
        check(decodeImage(new int[40000], 200, 200) == null, "no QR");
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
                "https://example.org/camera".equals(decodeCamera(y, w, h, 2)),
                "center code among adjacent labels");
        check(
                "https://example.org/camera".equals(decodeImage(rgb, w, h)),
                "center code in a photo");
        testPlanes();
        testGate();
        testHistory();
        testOutput();
        for (String secret : new String[]{"  WiFi:", "dpp:abc", "OTPAuth:123", "otpauth-migration://a"})
            check(Codes.privateCode(secret), "exclude " + secret);
        check(Codes.parse("www.example.com").target.equals("https://www.example.com"), "www");
        check(Codes.parse("smsto:+1234:привет").kind == Codes.SMS, "SMS");
        check(Codes.parse("geo:55.75,37.61").kind == Codes.GEO, "geo");
        check(Codes.parse("intent://x").target == null, "scheme");
        check(Codes.parse("https://ex\u202eample.org").target == null, "bidi");
        check(Codes.parse("https://bad%40example.org").target == null, "authority");
        System.out.println("All checks passed.");
    }
}
