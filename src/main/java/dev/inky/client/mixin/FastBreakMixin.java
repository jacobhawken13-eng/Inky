package dev.inky.client.mixin;

import dev.inky.client.module.modules.player.FastBreak;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * FastBreak: adjusts the local player's break progress wherever it is read, so the first hit
 * (instant breaks) and continued mining both use it. The integrated server's own player is a
 * different object and is not affected.
 */
@Mixin(targets = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase")
public class FastBreakMixin {

    @Inject(method = "getDestroyProgress", at = @At("RETURN"), cancellable = true)
    private void inky$fastBreak(Player player, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        FastBreak fastBreak = FastBreak.INSTANCE;
        if (fastBreak == null || player != Minecraft.getInstance().player) return;
        float real = cir.getReturnValueF();
        float adjusted = fastBreak.adjust(real);
        if (adjusted != real) cir.setReturnValue(adjusted);
    }
}
