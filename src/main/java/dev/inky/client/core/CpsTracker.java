package dev.inky.client.core;

import java.util.ArrayDeque;
import java.util.Deque;

/** Records mouse-click timestamps (fed by the mouse mixin) for the CPS HUD. */
public final class CpsTracker {

    private static final Deque<Long> LEFT  = new ArrayDeque<>();
    private static final Deque<Long> RIGHT = new ArrayDeque<>();

    private CpsTracker() {}

    public static void click(int button) {
        (button == 0 ? LEFT : RIGHT).add(System.currentTimeMillis());
    }

    public static int cps(boolean left) {
        Deque<Long> d = left ? LEFT : RIGHT;
        long cutoff = System.currentTimeMillis() - 1000;
        while (!d.isEmpty() && d.peekFirst() < cutoff) d.pollFirst();
        return d.size();
    }

    public static void clear() { LEFT.clear(); RIGHT.clear(); }
}
