package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Climb walls by walking into them, and climb ladders faster.
 *
 * <p>Applied in {@code Entity.move} through the movement mixin. Vanilla climbing gives you 0.2
 * blocks a tick upward (about 2.35 blocks per second after drag) while you push into a ladder,
 * vine, scaffolding or trapdoor ladder or hold jump on it. Fast Ladders uses your own rate on the
 * same triggers.
 */
public class Spider extends Module {

    public static Spider INSTANCE;

    public final BooleanSetting walls = register(new BooleanSetting("Walls",
        "Climb up any wall by walking into it", true));
    public final NumberSetting<Float> climbRate = register(new NumberSetting<>("Climb Rate",
        "Wall climbing speed in blocks per second", 4f, 1f, 12f));
    public final BooleanSetting sneakToHold = register(new BooleanSetting("Sneak To Hold",
        "Sneak against a wall to hang in place instead of climbing", true));
    public final BooleanSetting fastLadders = register(new BooleanSetting("Fast Ladders",
        "Climb ladders, vines and scaffolding faster", true));
    public final NumberSetting<Float> ladderRate = register(new NumberSetting<>("Ladder Rate",
        "Ladder climbing speed in blocks per second (vanilla is about 2.35)", 5f, 2.5f, 12f));

    public Spider() {
        super("Spider", "Climb up walls and climb ladders faster", Category.MOVEMENT);
        INSTANCE = this;
        climbRate.visibleWhen(walls::get);
        sneakToHold.visibleWhen(walls::get);
        ladderRate.visibleWhen(fastLadders::get);
    }

    /** The movement to use for this move, or null to leave it alone. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || p.isPassenger() || p.getAbilities().flying || p.isFallFlying()) return null;
        var keys = p.input.keyPresses;
        boolean moving = keys.forward() || keys.backward() || keys.left() || keys.right();
        Vec3 velocity = p.getDeltaMovement();

        if (fastLadders.get() && p.onClimbable() && !p.isInWater() && (p.horizontalCollision || keys.jump())) {
            if (keys.shift() && !keys.jump()) return null; // sneaking holds you on the ladder, as normal
            double y = ladderRate.asDouble() / 20.0;
            p.setDeltaMovement(velocity.x, y, velocity.z);
            p.fallDistance = 0;
            return new Vec3(delta.x, y, delta.z);
        }

        if (!walls.get() || !p.horizontalCollision || !moving || p.onClimbable()) return null;
        double y = sneakToHold.get() && keys.shift() ? 0.0 : climbRate.asDouble() / 20.0;
        p.setDeltaMovement(velocity.x, y, velocity.z);
        p.fallDistance = 0;
        return new Vec3(delta.x, y, delta.z);
    }
}
