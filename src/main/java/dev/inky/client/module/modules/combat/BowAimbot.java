package dev.inky.client.module.modules.combat;

import dev.inky.client.core.FriendManager;
import dev.inky.client.core.RotationManager;
import dev.inky.client.core.TargetTracker;
import dev.inky.client.core.predict.Ballistics;
import dev.inky.client.core.predict.MotionTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.PlayerUtil;
import dev.inky.client.util.RotationUtil;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/**
 * Aims a drawn bow, a charged crossbow or a raised trident at the nearest target.
 *
 * <p>The pitch is solved exactly for the projectile's speed, drag and gravity, tick by tick as the
 * game moves it, rather than guessed from distance. With Predict on, the aim goes where the
 * target will be when the projectile gets there: its movement is played forward (walking,
 * turning, jumping, falling, stopped by walls) for the flight time, which depends on where it
 * ends up, so the two are worked out together over a few rounds.
 */
public class BowAimbot extends Module {

    public final NumberSetting<Float> range = register(new NumberSetting<>("Range", "Max target range", 40f, 5f, 120f));
    public final BooleanSetting predict = register(new BooleanSetting("Predict", "Lead moving targets: aim where they will be when the arrow arrives", true));
    public final BooleanSetting playersOnly = register(new BooleanSetting("Players Only", "Ignore mobs", false));

    private static final double ARROW_GRAVITY = 0.05, DRAG = 0.99;

    public BowAimbot() {
        super("BowAimbot", "Aims your bow while drawn", Category.COMBAT);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        Ballistics.Projectile projectile = projectile();
        if (projectile == null) return;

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
        float[] rots = aim(projectile, target);
        if (rots != null) RotationManager.INSTANCE.request(rots[0], rots[1], 95);
    }

    /** The held projectile, if it is ready to fly: speed from the draw for a bow. */
    private Ballistics.Projectile projectile() {
        ItemStack main = mc.player.getMainHandItem();
        if (main.is(Items.CROSSBOW) && CrossbowItem.isCharged(main)) return new Ballistics.Projectile(3.15, ARROW_GRAVITY, DRAG);
        if (!mc.player.isUsingItem()) return null;
        ItemStack use = mc.player.getUseItem();
        if (use.is(Items.BOW)) {
            float power = BowItem.getPowerForTime(mc.player.getTicksUsingItem());
            return power < 0.1f ? null : new Ballistics.Projectile(power * 3.0, ARROW_GRAVITY, DRAG);
        }
        if (use.is(Items.TRIDENT)) return new Ballistics.Projectile(2.5, ARROW_GRAVITY, DRAG);
        return null;
    }

    /** Yaw and pitch that hit the target, or null when it is out of range. */
    private float[] aim(Ballistics.Projectile p, LivingEntity target) {
        Vec3 origin = mc.player.getEyePosition().subtract(0, 0.1, 0);
        // The projectile starts with your own movement (the vertical part only while airborne).
        Vec3 own = mc.player.getDeltaMovement();
        if (mc.player.onGround()) own = new Vec3(own.x, 0, own.z);

        double ticks = origin.distanceTo(target.getBoundingBox().getCenter()) / p.speed();
        Ballistics.Shot shot = null;
        Vec3 aimAt = target.getBoundingBox().getCenter();
        for (int round = 0; round < 4; round++) {
            // One tick more than the flight: the look reaches the server with this tick's movement.
            AABB box = predict.get() && MotionTracker.INSTANCE.tracked(target)
                ? MotionTracker.INSTANCE.predictBox(target, (int) Math.round(ticks) + 1)
                : target.getBoundingBox();
            aimAt = new Vec3(box.getCenter().x, box.minY + box.getYsize() * 0.5, box.getCenter().z)
                .subtract(own.scale(ticks));
            double dx = aimAt.x - origin.x, dz = aimAt.z - origin.z;
            Ballistics.Shot next = Ballistics.solve(p, Math.hypot(dx, dz), aimAt.y - origin.y);
            if (next == null) break;
            shot = next;
            if (Math.abs(next.ticks() - ticks) < 0.5) break;
            ticks = next.ticks();
        }
        if (shot == null) return null;
        return new float[]{ RotationUtil.getYaw(origin, aimAt), shot.pitch() };
    }
}
