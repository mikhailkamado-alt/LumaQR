package app.luma.qr;

import com.google.zxing.common.BitMatrix;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.util.Locale;
import com.sun.management.ThreadMXBean;

/** Desktop-only benchmark. Captures and decodes synthetic planes on a single thread. */
public final class FrameBenchmark {
    static final int W = 1280, H = 720;
    static final String CODE = "https://example.org/luma?case=42";
    static final ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    static final long tid = Thread.currentThread().getId();

    static ByteBuffer plane(int kind) throws Exception {
        BitMatrix code = Codes.generate(CODE, 300);
        ByteBuffer data = ByteBuffer.allocateDirect(W * H);
        for (int j = 0; j < H; j++) for (int i = 0; i < W; i++) {
            int x = i - (W - 300) / 2, y = j - (H - 300) / 2;
            boolean on = x >= 0 && y >= 0 && x < 300 && y < 300 && code.get(x, y);
            data.put((byte) (kind == 2 ? 157 : (on ^ (kind == 1) ? 16 : 235)));
        }
        data.rewind();
        return data;
    }

    static void run(String name, ByteBuffer buffer, int kind, int n) {
        Pipeline pipeline = new Pipeline(W, H);
        for (int i = -150; i < 0; i++) {
            buffer.position(0);
            pipeline.process(buffer, W, H, (i + 150) % 6);
        }
        int correct = 0;
        long allocated = bean.getThreadAllocatedBytes(tid);
        long cpu = bean.getCurrentThreadCpuTime();
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            buffer.position(0);
            String read = pipeline.process(buffer, W, H, i % 6);
            boolean expected = kind == 0 || (kind == 1 && (i & 1) == 0);
            if (expected ? CODE.equals(read) : read == null) correct++;
        }
        long ns = System.nanoTime() - t0;
        cpu = bean.getCurrentThreadCpuTime() - cpu;
        allocated = bean.getThreadAllocatedBytes(tid) - allocated;
        System.out.printf(Locale.US, "%s,%d,%d,%.3f,%.3f,%.0f%n",
                name, correct, n, ns / (n * 1e3), cpu / (n * 1e3), allocated / (double)n);
        if (correct != n) throw new AssertionError(name);
    }

    public static void main(String[] args) throws Exception {
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        if (!bean.isThreadCpuTimeEnabled()) bean.setThreadCpuTimeEnabled(true);
        run("normal", plane(0), 0, 360);
        run("inverse", plane(1), 1, 360);
        run("empty", plane(2), 2, 360);
    }
}
