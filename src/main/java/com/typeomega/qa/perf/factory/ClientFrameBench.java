package com.typeomega.qa.perf.factory;

import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import com.typeomega.qa.OmegaQA;

import java.util.Arrays;
import java.util.Locale;

/**
 * Lightweight client render-frame timer used by headless Xvfb benchmarks to measure average FPS,
 * 1% Low, and 0.1% Low. Disabled unless {@code -Domegaqa.frameBench=true} is set.
 */
public final class ClientFrameBench {

    private static final boolean AUTO_ENABLED = Boolean.getBoolean("omegaqa.frameBench");
    private static final int WARMUP_FRAMES = Integer.getInteger("omegaqa.frameBenchWarmup", 400);
    private static final int SAMPLE_FRAMES = Integer.getInteger("omegaqa.frameBenchFrames", 1200);

    private static long lastFrameNanos = -1;
    private static int warmupLeft;
    private static int sampleIndex;
    private static long[] frameNanos;
    private static boolean armed;
    private static boolean completed;

    private ClientFrameBench() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ClientFrameBench::onRenderTick);
        MinecraftForge.EVENT_BUS.addListener(ClientFrameBench::onPlayerJoin);
    }

    private static void onPlayerJoin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (AUTO_ENABLED) {
            // EN: Arm only after entering the world so menu frames are excluded.
            // PT: Arma somente após entrar no mundo para excluir frames do menu.
            // ZH: 仅在进入世界后启动采样，以排除主菜单帧。
            start(WARMUP_FRAMES, SAMPLE_FRAMES);
        }
    }

    public static synchronized void start(int warmupFrames, int sampleFrames) {
        warmupLeft = Math.max(0, warmupFrames);
        frameNanos = new long[Math.max(100, sampleFrames)];
        sampleIndex = 0;
        lastFrameNanos = -1;
        armed = true;
        completed = false;
    }

    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (!armed || event.phase != TickEvent.Phase.END) return;
        long now = System.nanoTime();
        if (lastFrameNanos < 0) {
            lastFrameNanos = now;
            return;
        }
        long dt = now - lastFrameNanos;
        lastFrameNanos = now;
        if (warmupLeft > 0) {
            warmupLeft--;
            return;
        }
        if (sampleIndex < frameNanos.length) {
            frameNanos[sampleIndex++] = dt;
        }
        if (sampleIndex >= frameNanos.length && !completed) {
            completed = true;
            armed = false;
            report(frameNanos);
        }
    }

    private static void report(long[] raw) {
        long total = 0;
        for (long v : raw) total += v;
        long[] sorted = Arrays.copyOf(raw, raw.length);
        Arrays.sort(sorted);
        double avgMs = (total / (double) raw.length) / 1e6;
        double avgFps = total > 0 ? (raw.length * 1e9) / total : 0.0;
        long p99Nanos = sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * 0.99))];
        long p999Nanos = sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * 0.999))];
        double low1Fps = p99Nanos > 0 ? 1e9 / p99Nanos : 0.0;
        double low01Fps = p999Nanos > 0 ? 1e9 / p999Nanos : 0.0;
        double worstMs = sorted[sorted.length - 1] / 1e6;
        OmegaQA.LOGGER.info(String.format(Locale.ROOT,
                "BENCH client fps_avg=%.2f fps_1pct_low=%.2f fps_01pct_low=%.2f frame_avg_ms=%.3f frame_worst_ms=%.3f frames=%d",
                avgFps, low1Fps, low01Fps, avgMs, worstMs, raw.length));
    }
}
