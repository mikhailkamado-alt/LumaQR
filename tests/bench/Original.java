package app.luma.qr;
import java.nio.ByteBuffer;

final class Pipeline {
    final byte[] data;
    Pipeline(int w, int h) { data = new byte[w * h]; }
    String process(ByteBuffer buffer, int w, int h, int index) {
        buffer.get(data);
        return Codes.decodeCamera(data, w, h, index);
    }
}
