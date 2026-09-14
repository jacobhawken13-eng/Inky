package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Climb walls by walking into them.
 *
 * <p>Applied in {@code Entity.move} through the movement mixin. Setting the climb speed at the end
 * of the tick, as before, left it to be eaten by the next tick's gravity and drag.
 */
public class Spider extends Module {

    public static Spider INSTANCE;

    public final NumberSetting<Float> climbRate = register(new NumberSetting<>("Climb Rate",
        "Climbing speed in blocks per second", 4f, 1f, 12f));
    public final BooleanSetting sneakToHold = register(new BooleanSetting("Sneak To Hold",
        "Sneak against a wall to hang in place instead of climbing", true));

    public Spider() {
        super("Spider", "Climb up walls", Category.MOVEMENT);
        INSTANCE = this;
    }

    /** The movement to use for this move, or null to leave it alone. */
    public Vec3 modify(Vec3 delta) {
        LocalPlayer p = mc.player;
        if (!isEnabled() || p == null || p.isPassenger() || !p.horizontalCollision || p.getAbilities().flying) return null;
        var keys = p.input.keyPresses;
        if (!(keys.forward() || keys.backward() || keys.left() || keys.right())) return null;

        double y = sneakToHold.get() && keys.shift() ? 0.0 : climbRate.asDouble() / 20.0;
        Vec3 velocity = p.getDeltaMovement();
        p.setDeltaMovement(velocity.x, y, velocity.z);
        p.fallDistance = 0;
        return new Vec3(delta.x, y, delta.z);
    }
}
