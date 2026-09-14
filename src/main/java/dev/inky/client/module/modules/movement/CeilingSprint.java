package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;

/**
 * Sprint-jumps under low ceilings with perfect timing.
 *
 * <p>Every sprint jump adds 0.2 blocks per tick of push along your facing
 * ({@code LivingEntity.jumpFromGround}). Under a 2-block ceiling the jump hits your head straight
 * away and you land about three ticks later, so you can jump again almost at once and keep
 * stacking that push. On ice, where friction barely slows you, the speed builds far past normal
 * sprinting. Pressing jump the tick you land matters: holding the key makes vanilla wait 10 ticks
 * between jumps, but releasing it for a single tick resets that delay.
 *
 * <p>Presses happen in the keyboard-input hook, so they are ordinary jumps as far as the server
 * can tell.
 */
public class CeilingSprint extends Module {

    public static CeilingSprint INSTANCE;

    public final NumberSetting<Float> headroom = register(new NumberSetting<>("Max Headroom",
        "Only jump when the ceiling is at most this far above your head; a 2-block tunnel leaves 0.2", 0.5f, 0.05f, 1.0f));
    public final BooleanSetting autoSprint = register(new BooleanSetting("Sprint For You",
        "Hold the sprint key for you under a ceiling, since only sprint jumps add the push", true));
    public final BooleanSetting onlyIce = register(new BooleanSetting("Only On Ice",
        "Only jump on slippery blocks (ice, packed ice, blue ice), where the push adds up the most", false));

    public CeilingSprint() {
        super("CeilingSprint", "Sprint-jumps under low ceilings to stack speed in tunnels and on ice roads", Category.MOVEMENT);
        INSTANCE = this;
    }

    private boolean usable(LocalPlayer p, Input keys) {
        if (!isEnabled() || !p.onGround() || !keys.forward() || keys.backward() || keys.shift()) return false;
        if (p.isInWater() || p.isInLava() || p.onClimbable() || p.isPassenger() || p.getAbilities().flying || p.isFallFlying()) return false;
        if (onlyIce.get() && p.level().getBlockState(p.getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction() < 0.9f) return false;
        AABB box = p.getBoundingBox();
        AABB above = new AABB(box.minX + 1e-3, box.maxY + 1e-4, box.minZ + 1e-3,
                              box.maxX - 1e-3, box.maxY + headroom.asDouble(), box.maxZ - 1e-3);
        return !p.level().noCollision(p, above);
    }

    /** True when the jump key should be pressed this tick. */
    public boolean shouldJump(LocalPlayer p, Input keys) {
        return !keys.jump() && p.isSprinting() && usable(p, keys);
    }

    /** True when the sprint key should be held this tick. */
    public boolean shouldSprint(LocalPlayer p, Input keys) {
        return autoSprint.get() && !keys.sprint() && usable(p, keys);
    }
}
