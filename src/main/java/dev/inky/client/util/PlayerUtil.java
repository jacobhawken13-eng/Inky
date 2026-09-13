package dev.inky.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class PlayerUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private PlayerUtil() {}

    public static LocalPlayer player() { return mc.player; }

    public static boolean isAlive() {
        return mc.player != null && mc.player.isAlive();
    }

    public static float getHealth() {
        return mc.player == null ? 0f : mc.player.getHealth();
    }

    public static float getHealthPercent() {
        if (mc.player == null) return 0f;
        return mc.player.getHealth() / Math.max(1f, mc.player.getMaxHealth());
    }

    /**
     * Living entities within {@code range} of the player, excluding the player.
     *
     * <p>Compares squared distances so the per-entity square root is gone; this runs over every
     * entity in the level on each combat tick.
     */
    public static List<LivingEntity> getNearbyLiving(double range) {
        List<LivingEntity> list = new ArrayList<>();
        if (mc.player == null || mc.level == null) return list;
        double rangeSq = range * range;
        Vec3 eye = mc.player.position();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (entity == mc.player || !living.isAlive()) continue;
            if (entity.position().distanceToSqr(eye) <= rangeSq) list.add(living);
        }
        return list;
    }

    /** True if the player has clear line of sight to the target eye position. */
    public static boolean hasLineOfSight(LivingEntity target) {
        if (mc.player == null || mc.level == null) return false;
        Vec3 eye  = mc.player.getEyePosition();
        Vec3 tEye = target.getEyePosition();
        var ctx = new ClipContext(eye, tEye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        return mc.level.clip(ctx).getType() == HitResult.Type.MISS;
    }
}
