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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/** Aims a drawn bow at the nearest target, compensating for projectile drop. */
public class BowAimbot extends Module {

    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Max target range", 40f, 5f, 120f));
    public final BooleanSetting predict = register(new BooleanSetting("Predict", "Lead moving targets", true));
    public final BooleanSetting playersOnly = register(new BooleanSetting("Players Only", "Ignore mobs", false));

    public BowAimbot() {
        super("BowAimbot", "Aims your bow while drawn", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!mc.player.isUsingItem()) return;
        if (!mc.player.getUseItem().is(Items.BOW) && !mc.player.getUseItem().is(Items.CROSSBOW)) return;

        List<LivingEntity> candidates = PlayerUtil.getNearbyLiving(range.asDouble());
        candidates.removeIf(e -> {
            if (FriendManager.INSTANCE.isFriend(e)) return true;
            if (playersOnly.get() && !(e instanceof Player)) return true;
            return !PlayerUtil.hasLineOfSight(e);
        });
        LivingEntity target = candidates.stream()
                .min(Comparator.comparingDouble(e -> mc.player.distanceToSqr(e)))
                .orElse(null);
        if (target == null) return;

        TargetTracker.set(target);

        Vec3 aim = target.getEyePosition();
        if (predict.get()) {
            Vec3 vel = target.getDeltaMovement();
            double flightTicks = mc.player.distanceTo(target) / 3.0;
            aim = aim.add(vel.x * flightTicks, 0, vel.z * flightTicks);
        }

        float[] rots = RotationUtil.getRotations(mc.player.getEyePosition(), aim);
        float pitch = rots[1] - dropCompensation(mc.player.distanceTo(target));
        RotationManager.INSTANCE.request(rots[0], pitch, 95);
    }

    /** Crude gravity compensation: aim higher the further away the target is. */
    private static float dropCompensation(double distance) {
        return (float) Math.min(30.0, distance * 0.45);
    }
}
