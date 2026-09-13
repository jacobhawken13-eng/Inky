package dev.inky.client.core;

import dev.inky.client.event.events.AttackEntityEvent;
import dev.inky.client.event.events.TickEvent;
import net.minecraft.world.entity.LivingEntity;

import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Session statistics for the HUD: uptime and a best-effort kill count.
 *
 * <p>Kills are inferred rather than reported, because the client is never told that it killed
 * anything. Every entity we hit is remembered and counted once it dies within
 * {@link #CREDIT_WINDOW}. That over-counts when somebody else lands the final blow on a mob we
 * also hit, which is the same approximation every other client makes here.
 */
public class SessionTracker {

    /** How long after our last hit an entity death still counts as our kill. */
    private static final long CREDIT_WINDOW = 10_000L;

    private static long start = System.currentTimeMillis();
    private static int  kills;

    /** Weak keys so despawned entities cannot pin the level in memory. */
    private final Map<LivingEntity, Long> attacked = new WeakHashMap<>();

    public void onEvent(AttackEntityEvent event) {
        if (event.getTarget() instanceof LivingEntity le) {
            attacked.put(le, System.currentTimeMillis());
        }
    }

    public void onEvent(TickEvent event) {
        if (attacked.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<LivingEntity, Long>> it = attacked.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<LivingEntity, Long> e = it.next();
            if (!e.getKey().isAlive()) {
                kills++;
                it.remove();
            } else if (now - e.getValue() > CREDIT_WINDOW) {
                it.remove(); // credit expired
            }
        }
    }

    /** Clears pending attributions when the world unloads. */
    public void reset() { attacked.clear(); }

    public static int  getKills()  { return kills; }
    public static long getUptime() { return System.currentTimeMillis() - start; }

    public static void resetSession() {
        start = System.currentTimeMillis();
        kills = 0;
    }

    /** Uptime as H:MM:SS, or M:SS under an hour. */
    public static String uptimeString() {
        long s = getUptime() / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }
}
