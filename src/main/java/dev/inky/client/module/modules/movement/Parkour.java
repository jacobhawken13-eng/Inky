package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Jumps at the last moment before you walk off an edge, for the longest possible jump.
 *
 * <p>Checked while the keyboard is read, before the tick's movement: if moving on by your current
 * velocity would leave nothing under you, the jump key is pressed for that tick, so the ordinary
 * vanilla jump happens from the very edge.
 */
public class Parkour extends Module {

    public static Parkour INSTANCE;

    public final BooleanSetting sprintOnly = register(new BooleanSetting("Only While Sprinting",
        "Only jump off edges while sprinting", false));

    public Parkour() {
        super("Parkour", "Jumps automatically at the edge of blocks", Category.MOVEMENT);
        INSTANCE = this;
    }

    public boolean shouldJump(LocalPlayer p, Input keys) {
        if (!isEnabled() || !p.onGround() || keys.jump() || keys.shift()) return false;
        if (!(keys.forward() || keys.backward() || keys.left() || keys.right())) return false;
        if (sprintOnly.get() && !p.isSprinting()) return false;
        if (p.isInWater() || p.isInLava() || p.onClimbable() || p.isPassenger() || p.getAbilities().flying) return false;
        Vec3 v = p.getDeltaMovement();
        AABB next = p.getBoundingBox().move(v.x, -0.5, v.z).deflate(0.001, 0, 0.001);
        return p.level().noCollision(p, next);
    }
}
