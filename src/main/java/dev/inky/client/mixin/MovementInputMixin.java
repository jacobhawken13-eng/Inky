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
 * edges and SafeWalk's Sneak At Edge crouches.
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
        Input moved = new Input(forward, backward, left, right, k.jump(), k.shift(), k.sprint());
        CeilingSprint ceiling = CeilingSprint.INSTANCE;
        boolean jump = k.jump() || (Parkour.INSTANCE != null && Parkour.INSTANCE.shouldJump(p, k))
            || (ceiling != null && ceiling.shouldJump(p, moved));
        boolean shift = k.shift() || (SafeWalk.INSTANCE != null && SafeWalk.INSTANCE.forceSneak(p));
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
