package dev.inky.client.ui.core;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Frame-rate independent animation.
 *
 * <p>The old UI eased with a fixed per-frame factor ({@code cur += (target - cur) * 0.35f}),
 * which makes every transition roughly four times faster at 240fps than at 60fps. Here the
 * step is exponential decay against real elapsed time:
 *
 * <pre>{@code next = target + (current - target) * exp(-rate * dt)}</pre>
 *
 * <p>{@code rate} is in units of "e-folds per second", so it means the same thing at any
 * framerate — {@link #FAST} settles a toggle in about a tenth of a second whether the game is
 * running at 30fps or 300.
 *
 * <p>Values are keyed by an arbitrary object (a module, a setting, a string) so callers can
 * animate per-widget state without threading a field through every draw method. Entries that
 * have come to rest at zero are evicted, so the map cannot grow without bound.
 */
public final class Anim {

    /** Settled toggles and hovers. */
    public static final float FAST   = 22f;
    /** Panel slides and scroll easing. */
    public static final float MEDIUM = 14f;
    /** Long, lazy fades. */
    public static final float SLOW   = 8f;

    private static final float EPSILON = 0.002f;

    private static final Map<Object, Float> VALUES = new HashMap<>();

    /** Seconds elapsed since the previous frame, refreshed once per frame by the screen. */
    private static float delta = 1f / 60f;

    private Anim() {}

    private static long lastFrameNanos;

    /** Call once at the top of each frame, before any {@link #to} calls. */
    public static void beginFrame() {
        long now = System.nanoTime();
        if (lastFrameNanos != 0) {
            // Clamp so a stalled frame (chunk load, alt-tab) can't teleport every animation.
            delta = Math.min((now - lastFrameNanos) / 1_000_000_000f, 0.1f);
        }
        lastFrameNanos = now;
    }

    /** The current frame's delta in seconds. */
    public static float delta() { return delta; }

    /**
     * Advances the value stored under {@code key} toward {@code target} and returns it.
     * The first call for a key starts at {@code target}, so nothing animates in from zero
     * the moment it first appears on screen.
     */
    public static float to(Object key, float target, float rate) {
        Float stored = VALUES.get(key);
        if (stored == null) {
            VALUES.put(key, target);
            return target;
        }
        float next = step(stored, target, rate);
        if (Math.abs(target - next) < EPSILON) {
            next = target;
            if (target == 0f) { VALUES.remove(key); return 0f; } // rest state — stop tracking
        }
        VALUES.put(key, next);
        return next;
    }

    /** Convenience for 0..1 hover/selected states. */
    public static float on(Object key, boolean active) {
        return to(key, active ? 1f : 0f, FAST);
    }

    /** One exponential-decay step toward {@code target}, independent of framerate. */
    public static float step(float current, float target, float rate) {
        return target + (current - target) * (float) Math.exp(-rate * delta);
    }

    /** Double-precision variant, for scroll offsets that need sub-pixel accuracy. */
    public static double step(double current, double target, float rate) {
        return target + (current - target) * Math.exp(-rate * delta);
    }

    /** Drops animation state for keys the caller no longer draws (e.g. on screen close). */
    public static void forget(Object key) { VALUES.remove(key); }

    /** Drops every tracked value — call when a screen closes so stale keys don't linger. */
    public static void reset() {
        VALUES.clear();
        lastFrameNanos = 0;
    }

    /** Evicts entries whose key is no longer live, for callers that churn keys. */
    public static void retain(java.util.function.Predicate<Object> keep) {
        for (Iterator<Map.Entry<Object, Float>> it = VALUES.entrySet().iterator(); it.hasNext(); ) {
            if (!keep.test(it.next().getKey())) it.remove();
        }
    }

    // ── Easing curves, for one-shot transitions driven by a 0..1 progress ────────

    public static float easeOutCubic(float t) {
        float u = 1f - Palette.clamp01(t);
        return 1f - u * u * u;
    }

    public static float easeInOutCubic(float t) {
        t = Palette.clamp01(t);
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    public static float easeOutBack(float t) {
        t = Palette.clamp01(t);
        float c1 = 1.70158f, c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }
}
