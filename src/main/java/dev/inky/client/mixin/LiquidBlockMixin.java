package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Jesus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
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
 * Jesus: fluids become solid for the local player while they are above the surface and not
 * sneaking. The height check matters: a submerged player is never enclosed in a solid shape.
 */
@Mixin(LiquidBlock.class)
public class LiquidBlockMixin {

    @Inject(method = "getCollisionShape", at = @At("RETURN"), cancellable = true)
    private void inky$jesus(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
                            CallbackInfoReturnable<VoxelShape> cir) {
        if (!(context instanceof EntityCollisionContext entityContext)) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null) return; // bootstrap and menus: nothing to do
        var player = client.player;
        if (entityContext.getEntity() != player) return;

        Jesus jesus = Jesus.INSTANCE;
        if (jesus == null || !jesus.solidFor(state)) return;
        if (player.isShiftKeyDown()) return;
        if (player.getY() < pos.getY() + 0.9) return;

        cir.setReturnValue(Shapes.block());
    }
}
