package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Velocity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Velocity No Water Push: flowing water stops carrying the local player. */
@Mixin(Player.class)
public class VelocityFluidMixin {

    @Inject(method = "isPushedByFluid", at = @At("RETURN"), cancellable = true)
    private void inky$noWaterPush(CallbackInfoReturnable<Boolean> cir) {
        Velocity v = Velocity.INSTANCE;
        if (v != null && v.blockWaterPush() && (Object) this == Minecraft.getInstance().player) cir.setReturnValue(false);
    }
}
