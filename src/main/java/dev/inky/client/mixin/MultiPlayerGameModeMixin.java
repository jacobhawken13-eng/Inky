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

    /** After the attack packet: AntiHunger puts back the sprint state it showed the server for the hit. */
    @Inject(method = "attack", at = @At("TAIL"))
    private void inky$afterAttack(Player player, Entity entity, CallbackInfo ci) {
        if (dev.inky.client.module.modules.player.AntiHunger.INSTANCE != null) {
            dev.inky.client.module.modules.player.AntiHunger.INSTANCE.afterAttack();
        }
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"))
    private void inky$onStartDestroy(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        InkyClient.EVENT_BUS.post(new BlockBreakEvent(pos, direction));
    }
}
