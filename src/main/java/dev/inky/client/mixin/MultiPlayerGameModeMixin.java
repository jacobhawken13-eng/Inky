package dev.inky.client.mixin;

import dev.inky.client.InkyClient;
import dev.inky.client.event.events.AttackEntityEvent;
import dev.inky.client.event.events.BlockBreakEvent;
import dev.inky.client.module.modules.player.FastBreak;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {

    /**
     * Fires before the attack packet is sent, so Criticals and friends can put packets on the
     * wire ahead of it.
     */
    @Inject(method = "attack", at = @At("HEAD"))
    private void inky$onAttack(Player player, Entity entity, CallbackInfo ci) {
        InkyClient.EVENT_BUS.post(new AttackEntityEvent(entity));
    }

    @Redirect(
        method = "continueDestroyBlock",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"
        )
    )
    private float inky$fastBreak(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        float real = state.getDestroyProgress(player, level, pos);
        if (FastBreak.INSTANCE != null && FastBreak.INSTANCE.isEnabled()) {
            return real * FastBreak.INSTANCE.getMultiplier();
        }
        return real;
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"))
    private void inky$onStartDestroy(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        InkyClient.EVENT_BUS.post(new BlockBreakEvent(pos, direction));
    }
}
