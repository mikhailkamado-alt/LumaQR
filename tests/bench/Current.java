package app.luma.qr;
import java.nio.ByteBuffer;

final class Pipeline {
    final FrameDecoder decoder = new FrameDecoder();
    Pipeline(int w, int h) {}
    String process(ByteBuffer buffer, int w, int h, int index) {
        decoder.capture(buffer, w, h, w, 1, index);
        return decoder.read();
    }
}
