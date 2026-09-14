package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.EntityFly;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** EntityFly Max Horse Jump: any charge at all counts as a full charge. */
@Mixin(LocalPlayer.class)
public class EntityFlyJumpMixin {

    @Inject(method = "getJumpRidingScale", at = @At("RETURN"), cancellable = true)
    private void inky$maxJump(CallbackInfoReturnable<Float> cir) {
        EntityFly fly = EntityFly.INSTANCE;
        if (fly != null && fly.fullJump() && cir.getReturnValueF() > 0F) cir.setReturnValue(1.0F);
    }
}
