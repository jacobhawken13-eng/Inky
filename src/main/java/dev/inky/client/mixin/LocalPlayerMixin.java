package dev.inky.client.mixin;

import dev.inky.client.core.RotationManager;
import dev.inky.client.module.modules.movement.NoSlow;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NoSlow, and silent rotations.
 *
 * <p>The item-use slowdown is a method now rather than a literal multiplier baked into the
 * movement code, so this overrides its result instead of patching a constant.
 *
 * <p>A requested server-side rotation is swapped in for the whole of the player's tick, so the
 * movement, the jump and the movement packet all agree on it, and swapped back out at the end
 * (see {@link RotationManager}).
 */
@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

    @Inject(method = "itemUseSpeedMultiplier", at = @At("RETURN"), cancellable = true)
    private void inky$noSlow(CallbackInfoReturnable<Float> cir) {
        if (NoSlow.INSTANCE != null && NoSlow.INSTANCE.noItemSlow()) {
            cir.setReturnValue(1.0F);
        }
    }

    /** NoSlow Sneaking: sneaking no longer scales down movement input. */
    @Inject(method = "isMovingSlowly", at = @At("RETURN"), cancellable = true)
    private void inky$noSneakSlow(CallbackInfoReturnable<Boolean> cir) {
        if (NoSlow.INSTANCE != null && NoSlow.INSTANCE.noSneakSlow()) cir.setReturnValue(false);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void inky$rotationIn(CallbackInfo ci) {
        if (RotationManager.INSTANCE != null) RotationManager.INSTANCE.beginPlayerTick((LocalPlayer) (Object) this);
    }

    /** Every return, not just the last: the tick returns early while the chunk under you is not loaded. */
    @Inject(method = "tick", at = @At("RETURN"))
    private void inky$rotationOut(CallbackInfo ci) {
        if (RotationManager.INSTANCE != null) RotationManager.INSTANCE.endPlayerTick((LocalPlayer) (Object) this);
    }
}
