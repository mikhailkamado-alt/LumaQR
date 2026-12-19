package app.luma.qr;

import com.google.zxing.*;
import com.google.zxing.client.result.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.net.URI;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** Pure Java. Both the gallery and the camera use the same decoder. */
final class Codes {
    static final int TEXT = 0, LINK = 1, WIFI = 2, PHONE = 3, MAIL = 4, GEO = 5, SMS = 6;
    static final String[] NAMES = {
        "Текст", "Ссылка", "Сеть Wi-Fi", "Телефон", "Почта", "Координаты", "Сообщение"
    };

    static final class Data {
        final String raw;
        int kind = TEXT;
        String display, target, password, ssid;

        Data(String s) {
            raw = s;
            display = s;
        }

        String title() {
            return NAMES[kind];
        }

        String summary() {
            return (ssid == null ? display : ssid).replaceAll("[\\s\\p{Cntrl}]+", " ").trim();
        }
    }

    static boolean privateCode(String raw) {
        String s = raw.trim().toUpperCase(Locale.ROOT);
        return s.startsWith("WIFI:")
                || s.startsWith("DPP:")
                || s.startsWith("OTPAUTH:")
                || s.startsWith("OTPAUTH-MIGRATION:");
    }

    static Data parse(String raw) {
        Data d = new Data(raw);
        String s = raw.trim();
        String low = s.toLowerCase(Locale.ROOT);
        if (low.startsWith("wifi:")) {
            try {
                Result result =
                        new Result("WIFI:" + s.substring(5), null, null, BarcodeFormat.QR_CODE);
                ParsedResult parsed = ResultParser.parseResult(result);
                if (parsed instanceof WifiParsedResult) {
                    WifiParsedResult w = (WifiParsedResult) parsed;
                    d.kind = WIFI;
                    d.ssid = w.getSsid();
                    d.password = w.getPassword();
                    String mode = w.getNetworkEncryption();
                    d.display =
                            w.getSsid()
                                    + "\n"
                                    + ("nopass".equalsIgnoreCase(mode) ? "Открытая сеть" : mode);
                }
            } catch (RuntimeException ignored) {
            }
            return d;
        }
        try {
            String url = low.startsWith("www.") ? "https://" + s : s;
            URI u = new URI(url);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("https") || scheme.equals("http"))
                    && u.getRawAuthority() != null
                    && !u.getRawAuthority().contains("@")
                    && !u.getRawAuthority().contains("%")
                    && !u.getRawAuthority().startsWith(":")
                    && !url.matches("(?s).*[\\p{Cc}\\p{Cf}].*")) {
                d.kind = LINK;
                d.target = scheme + url.substring(url.indexOf(':'));
                d.display = s;
            } else if (scheme.equals("geo")
                    && low.matches("geo:[+-]?\\d+(\\.\\d+)?,[+-]?\\d+(\\.\\d+)?([,;?].*)?")) {
                d.kind = GEO;
                d.target = "geo:" + s.substring(4);
            }
        } catch (Exception ignored) {
        }
        if (d.kind != TEXT) return d;
        if (low.matches("(tel|sms|smsto):\\+?[0-9 ()-]{3,30}(:.*)?")) {
            String address = s.substring(s.indexOf(':') + 1);
            d.kind = low.startsWith("tel:") ? PHONE : SMS;
            if (d.kind == PHONE && address.contains(":")) {
                d.kind = TEXT;
                return d;
            }
            d.display = address;
            d.target =
                    (d.kind == PHONE ? "tel:" : "smsto:")
                            + address.split(":", 2)[0].replaceAll("[ ()-]", "");
        } else if (low.matches("(mailto:)?[^\\s?@:]+@[^\\s?@]+\\.[^\\s?@]+(\\?[^\\s]*)?")) {
            d.kind = MAIL;
            d.display = low.startsWith("mailto:") ? s.substring(7) : s;
            d.target = "mailto:" + d.display;
        }
        return d;
    }

    static String escapeWifi(String value) {
        return value.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace(":", "\\:")
                .replace("\"", "\\\"");
    }

    static String wifi(String name, String secret) {
        return "WIFI:T:"
                + (secret.isEmpty() ? "nopass" : "WPA")
                + ";S:"
                + escapeWifi(name)
                + ";"
                + (secret.isEmpty() ? "" : "P:" + escapeWifi(secret) + ";")
                + ";";
    }

    static BitMatrix generate(String text, int size) throws WriterException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.MARGIN, 4);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
    }

    private static String attempt(LuminanceSource source, boolean thorough, boolean global) {
        try {
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            if (thorough) hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            BinaryBitmap b =
                    new BinaryBitmap(
                            global
                                    ? new GlobalHistogramBinarizer(source)
                                    : new HybridBinarizer(source));
            return new QRCodeReader().decode(b, hints).getText();
        } catch (ReaderException | RuntimeException ignored) {
            return null;
        }
    }

    static String decodeImage(int[] pixels, int w, int h) {
        LuminanceSource src = new RGBLuminanceSource(w, h, pixels);
        String code = attempt(src, true, false);
        if (code == null) code = attempt(src.invert(), true, false);
        if (code == null) code = attempt(src, true, true);
        if (code == null && Math.min(w, h) > 200) {
            for (float coverage : new float[] {0.82f, 0.5f}) {
                int side = (int) (Math.min(w, h) * coverage);
                code = attempt(src.crop((w - side) / 2, (h - side) / 2, side, side), true, false);
                if (code != null) break;
            }
        }
        return code;
    }

    static String decodeCamera(byte[] y, int w, int h, int index) {
        // Vary the crop so that a small code in the middle wins over adjacent labels.
        float coverage = index % 3 == 0 ? 1f : index % 3 == 1 ? 0.78f : 0.5f;
        int side = (int) (Math.min(w, h) * coverage);
        PlanarYUVLuminanceSource src =
                new PlanarYUVLuminanceSource(
                        y, w, h, (w - side) / 2, (h - side) / 2, side, side, false);
        String s = attempt(src, index % 3 == 0, false);
        if (s == null && index % 2 == 0) s = attempt(src.invert(), true, false);
        return s;
    }
}
