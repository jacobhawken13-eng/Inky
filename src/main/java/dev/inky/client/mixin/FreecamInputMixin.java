package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Freecam;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freecam: after the keyboard is read, give the player an empty input, so the movement keys drive
 * only the camera and the real player stands still like an idle player.
 */
@Mixin(KeyboardInput.class)
public class FreecamInputMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void inky$freecamInput(CallbackInfo ci) {
        Freecam freecam = Freecam.INSTANCE;
        if (freecam == null || !freecam.isEnabled()) return;
        ClientInput input = (ClientInput) (Object) this;
        input.keyPresses = Input.EMPTY;
        ((ClientInputAccessor) input).inky$setMoveVector(Vec2.ZERO);
    }
}
