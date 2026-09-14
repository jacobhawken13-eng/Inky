package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoSlow;
import dev.inky.client.module.modules.movement.Sprint;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sprint Omni: the game drops a sprint as soon as you are not moving forward; keep it while Omni
 * would sprint. NoSlow Using Items: let you start sprinting while using an item.
 */
@Mixin(LocalPlayer.class)
public class SprintMixin {

    @Inject(method = "shouldStopRunSprinting", at = @At("RETURN"), cancellable = true)
    private void inky$omniSprint(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && Sprint.INSTANCE != null && Sprint.INSTANCE.holdSprint((LocalPlayer) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isSlowDueToUsingItem", at = @At("RETURN"), cancellable = true)
    private void inky$sprintWhileUsing(CallbackInfoReturnable<Boolean> cir) {
        if (NoSlow.INSTANCE != null && NoSlow.INSTANCE.noItemSlow()) cir.setReturnValue(false);
    }
}
