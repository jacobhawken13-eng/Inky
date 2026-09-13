package dev.inky.client.core;

import dev.inky.client.InkyClient;

/**
 * Opt-in frame profiler. Launch with {@code -Dinky.profile=true} and every five seconds the log
 * reports the average milliseconds per frame the client spends in each area. Costs nothing when
 * disabled: every entry point checks a final flag first.
 */
public final class Perf {

    public static final boolean ENABLED = Boolean.getBoolean("inky.profile");

    public static final int HUD = 0, WORLD = 1, TICK = 2, SCREEN = 3;
    private static final String[] NAMES = { "hud", "world-render", "tick", "clickgui" };

    private static final long[] TOTAL = new long[NAMES.length];
    private static int frames;
    private static long windowStart = System.nanoTime();

    private Perf() {}

    public static long start() { return ENABLED ? System.nanoTime() : 0L; }

    public static void end(int slot, long startNanos) {
        if (ENABLED) TOTAL[slot] += System.nanoTime() - startNanos;
    }

    /** Called once per rendered frame, from the HUD layer. */
    public static void frame() {
        if (!ENABLED) return;
        frames++;
        long now = System.nanoTime();
        if (now - windowStart < 5_000_000_000L) return;
        StringBuilder sb = new StringBuilder("[perf] ").append(frames / 5).append(" fps");
        for (int i = 0; i < NAMES.length; i++) {
            sb.append(" | ").append(NAMES[i]).append(' ')
              .append(String.format("%.3f", TOTAL[i] / 1_000_000.0 / Math.max(1, frames))).append("ms");
            TOTAL[i] = 0;
        }
        InkyClient.LOG.info(sb.toString());
        frames = 0;
        windowStart = now;
    }
}
