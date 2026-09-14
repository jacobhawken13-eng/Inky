package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.GhostBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * GhostBridge: ghost positions are full solid blocks for the local player's own collisions
 * (walking, landing, stepping). Everything else, including the integrated server's copy of the
 * player, sees the real world. Runs for every collision query in the game, so the gate is first.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public class GhostBlockMixin {

    @Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"), cancellable = true)
    private void inky$ghostBridge(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        GhostBridge ghost = GhostBridge.INSTANCE;
        if (ghost == null || !ghost.collisionActive()) return;
        if (!(context instanceof EntityCollisionContext entityContext)) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || entityContext.getEntity() != client.player) return;
        if (!cir.getReturnValue().isEmpty() || !ghost.isGhost(pos)) return;
        cir.setReturnValue(Shapes.block());
    }
}
