package dev.inky.client.module.modules.combat;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.PlayerUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Comparator;
import java.util.List;

public class AimBot extends Module {

    public final NumberSetting<Float> fov       = register(new NumberSetting<>("FOV", "Target cone in degrees", 90f, 10f, 360f));
    public final NumberSetting<Float> smoothing = register(new NumberSetting<>("Smoothing", "Higher is snappier", 3f, 1f, 10f));
    public final NumberSetting<Float> range     = register(new NumberSetting<>("Range", "Max target range", 6f, 1f, 12f));
    public final BooleanSetting players    = register(new BooleanSetting("Players", "Target players", true));
    public final BooleanSetting mobs       = register(new BooleanSetting("Mobs", "Target mobs", false));
    public final BooleanSetting lock       = register(new BooleanSetting("Hard Lock", "Snap instantly", false));
    public final BooleanSetting targetLock = register(new BooleanSetting("Target Lock", "Stay on one target", false));
    public final BooleanSetting whileUsing = register(new BooleanSetting("Only While Using", "Aim only while using an item", false));
    public final BooleanSetting silent     = register(new BooleanSetting("Silent", "Rotate server-side only", true));

    private LivingEntity locked;

    public AimBot() {
        super("AimBot", "Aims at nearby enemies", Category.COMBAT);
    }

    @Override protected void onDisable() { locked = null; }
    @Override public void onWorldChanged() { locked = null; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (whileUsing.get() && !mc.player.isUsingItem()) { locked = null; return; }

        LivingEntity target;
        if (targetLock.get() && locked != null && allowed(locked)) {
            target = locked;
        } else {
            List<LivingEntity> candidates = PlayerUtil.getNearbyLiving(range.asDouble());
            candidates.removeIf(e -> {
                if (!allowed(e)) return true;
                float[] r = RotationUtil.getEntityRotations(mc.player, e);
                return RotationUtil.angleDifference(mc.player.getYRot(), r[0]) > fov.asFloat() / 2f;
            });
            target = candidates.stream()
                    .min(Comparator.comparingDouble(e -> mc.player.distanceToSqr(e)))
                    .orElse(null);
            locked = target;
        }
        if (target == null) return;
        TargetTracker.set(target);

        float[] wanted = RotationUtil.getEntityRotations(mc.player, target);
        float factor = lock.get() ? 1f : smoothing.asFloat() / 10f;
        float newYaw   = RotationUtil.easeAngle(mc.player.getYRot(), wanted[0], factor);
        float newPitch = RotationUtil.easeAngle(mc.player.getXRot(), wanted[1], factor);

        if (silent.get()) {
            RotationManager.INSTANCE.request(newYaw, newPitch, 90);
        } else {
            mc.player.setYRot(newYaw);
            mc.player.setXRot(Mth.clamp(newPitch, -90f, 90f));
        }
    }

    private boolean allowed(LivingEntity e) {
        if (e == null || e == mc.player || !e.isAlive()) return false;
        if (FriendManager.INSTANCE.isFriend(e)) return false;
        if (e instanceof Player && !players.get()) return false;
        if (!(e instanceof Player) && !mobs.get()) return false;
        return mc.player.distanceTo(e) <= range.asFloat();
    }
}
