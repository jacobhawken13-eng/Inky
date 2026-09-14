package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoSlow;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NoSlow.
 *
 * <p>The item-use slowdown is a method now rather than a literal multiplier baked into the
 * movement code, so this overrides its result instead of patching a constant.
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
}
