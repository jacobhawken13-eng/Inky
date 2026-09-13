package dev.inky.client.core;

import net.minecraft.world.entity.LivingEntity;

/**
 * The shared current combat target, set by KillAura/AimBot/TriggerBot and read by the target HUD.
 *
 * <p>The reference is cleared on world change as well as by timeout. Previously the static field
 * kept hold of the entity forever, and through it the whole client level and its chunks, long
 * after disconnecting.
 */
public final class TargetTracker {

    private static final long LIFETIME = 1500L;

    private static LivingEntity target;
    private static long time;

    private TargetTracker() {}

    public static void set(LivingEntity entity) {
        target = entity;
        time = System.currentTimeMillis();
    }

    /** The current target if set recently and still alive, else null. */
    public static LivingEntity get() {
        if (target == null) return null;
        if (!target.isAlive() || System.currentTimeMillis() - time >= LIFETIME) {
            target = null;
            return null;
        }
        return target;
    }

    /** Drops the reference; called when the world unloads. */
    public static void clear() { target = null; }
}
