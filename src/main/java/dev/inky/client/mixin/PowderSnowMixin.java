package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Jesus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Jesus Powder Snow: solid underfoot for the local player while above it, the same shape the game
 * gives a player wearing leather boots.
 */
@Mixin(PowderSnowBlock.class)
public class PowderSnowMixin {

    @Inject(method = "getCollisionShape", at = @At("RETURN"), cancellable = true)
    private void inky$walkOnPowderSnow(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
                                       CallbackInfoReturnable<VoxelShape> cir) {
        if (!(context instanceof EntityCollisionContext entityContext)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || entityContext.getEntity() != mc.player) return;
        Jesus jesus = Jesus.INSTANCE;
        if (jesus == null || !jesus.solidPowderSnow()) return;
        if (mc.player.getY() < pos.getY() + 0.9) return;
        cir.setReturnValue(Shapes.block());
    }
}
