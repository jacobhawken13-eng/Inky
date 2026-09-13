package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Velocity;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Velocity No Block Push: stops the nudge that moves the player out of a block they stand inside. */
@Mixin(LocalPlayer.class)
public class VelocityBlockPushMixin {

    @Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
    private void inky$noBlockPush(double x, double z, CallbackInfo ci) {
        Velocity v = Velocity.INSTANCE;
        if (v != null && v.blockBlockPush()) ci.cancel();
    }
}
