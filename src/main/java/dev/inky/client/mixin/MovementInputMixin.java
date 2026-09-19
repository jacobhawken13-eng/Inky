package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.AutoWalk;
import dev.inky.client.module.modules.movement.CeilingSprint;
import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.movement.Parkour;
import dev.inky.client.module.modules.movement.SafeWalk;
import dev.inky.client.module.modules.player.MobFarm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Presses keys for movement modules right after the keyboard is read, at the start of the player's
 * tick, so the game treats them exactly like real presses: AutoWalk holds forward, Parkour jumps at
 * edges, SafeWalk's Sneak At Edge crouches, Criticals jumps for a critical hit, Velocity's Jump
 * Reset jumps as you are hit, and the walking
 * keys are turned to match a silent rotation.
 */
@Mixin(KeyboardInput.class)
public class MovementInputMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void inky$movementInput(CallbackInfo ci) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        if (Freecam.INSTANCE != null && Freecam.INSTANCE.isEnabled()) return; // the keys belong to the camera
        ClientInput input = (ClientInput) (Object) this;
        Input k = input.keyPresses;

        boolean forward = k.forward() || (AutoWalk.INSTANCE != null && AutoWalk.INSTANCE.active());
        boolean backward = k.backward() && k.forward() == forward;
        boolean left = k.left(), right = k.right();
        MobFarm farm = MobFarm.INSTANCE;
        boolean[] walk = farm == null ? null : farm.walkKeys(p, k);
        if (walk != null) { forward = walk[0]; backward = walk[1]; left = walk[2]; right = walk[3]; }
        // A silent rotation is in force for this tick: press the keys that go where you meant
        // relative to the camera, so the movement and the keys the server is told about agree.
        var rotations = dev.inky.client.core.RotationManager.INSTANCE;
        boolean[] remapped = rotations == null ? null : rotations.remapKeys(forward, backward, left, right);
        if (remapped != null) { forward = remapped[0]; backward = remapped[1]; left = remapped[2]; right = remapped[3]; }
        Input moved = new Input(forward, backward, left, right, k.jump(), k.shift(), k.sprint());
        CeilingSprint ceiling = CeilingSprint.INSTANCE;
        // Read before the || chain so it is always consumed: skipped whenever jump was already
        // held, a pending Jump Reset fired later at a random moment.
        boolean velocityJump = dev.inky.client.module.modules.combat.Velocity.INSTANCE != null
            && dev.inky.client.module.modules.combat.Velocity.INSTANCE.consumeJump(p);
        boolean jump = k.jump() || velocityJump || (Parkour.INSTANCE != null && Parkour.INSTANCE.shouldJump(p, k))
            || (ceiling != null && ceiling.shouldJump(p, moved))
            || (dev.inky.client.module.modules.combat.Criticals.INSTANCE != null
                && dev.inky.client.module.modules.combat.Criticals.INSTANCE.shouldJump(p));
        boolean shift = k.shift() || (SafeWalk.INSTANCE != null && SafeWalk.INSTANCE.forceSneak(p))
            || (dev.inky.client.module.modules.movement.Scaffold.INSTANCE != null
                && dev.inky.client.module.modules.movement.Scaffold.INSTANCE.forceSneak(p));
        boolean sprint = k.sprint() || (ceiling != null && ceiling.shouldSprint(p, moved));
        if (forward == k.forward() && backward == k.backward() && left == k.left() && right == k.right()
                && jump == k.jump() && shift == k.shift() && sprint == k.sprint()) return;

        input.keyPresses = new Input(forward, backward, left, right, jump, shift, sprint);
        ((ClientInputAccessor) input).inky$setMoveVector(new Vec2(impulse(left, right), impulse(forward, backward)).normalized());
    }

    private static float impulse(boolean positive, boolean negative) {
        return positive == negative ? 0F : (positive ? 1F : -1F);
    }
}
