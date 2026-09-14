package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoSlow;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NoSlow: block speed and jump factors (soul sand, honey) and getting stuck in blocks (cobwebs,
 * sweet berry bushes, powder snow).
 */
@Mixin(Entity.class)
public class NoSlowEntityMixin {

    @Inject(method = "getBlockSpeedFactor", at = @At("RETURN"), cancellable = true)
    private void inky$noBlockSlow(CallbackInfoReturnable<Float> cir) {
        NoSlow noSlow = NoSlow.INSTANCE;
        if (noSlow != null && noSlow.noBlockSlow() && (Object) this == Minecraft.getInstance().player) {
            cir.setReturnValue(Math.max(1.0F, cir.getReturnValueF()));
        }
    }

    @Inject(method = "getBlockJumpFactor", at = @At("RETURN"), cancellable = true)
    private void inky$noJumpSlow(CallbackInfoReturnable<Float> cir) {
        NoSlow noSlow = NoSlow.INSTANCE;
        if (noSlow != null && noSlow.noBlockSlow() && (Object) this == Minecraft.getInstance().player) {
            cir.setReturnValue(Math.max(1.0F, cir.getReturnValueF()));
        }
    }

    @Inject(method = "makeStuckInBlock", at = @At("HEAD"), cancellable = true)
    private void inky$noStuck(BlockState blockState, Vec3 speedMultiplier, CallbackInfo ci) {
        NoSlow noSlow = NoSlow.INSTANCE;
        if (noSlow != null && noSlow.noStuck() && (Object) this == Minecraft.getInstance().player) ci.cancel();
    }
}
