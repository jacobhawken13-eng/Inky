package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.NoSlow;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoSlow Slime Blocks: skip the slowdown slime applies to anything walking on it. */
@Mixin(SlimeBlock.class)
public class NoSlowSlimeMixin {

    @Inject(method = "stepOn", at = @At("HEAD"), cancellable = true)
    private void inky$noSlimeSlow(Level level, BlockPos pos, BlockState onState, Entity entity, CallbackInfo ci) {
        NoSlow noSlow = NoSlow.INSTANCE;
        if (noSlow != null && noSlow.noSlimeSlow() && entity == Minecraft.getInstance().player) ci.cancel();
    }
}
