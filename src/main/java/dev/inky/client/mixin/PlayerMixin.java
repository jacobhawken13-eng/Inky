package dev.inky.client.mixin;

import dev.inky.client.module.modules.combat.Reach;
import dev.inky.client.module.modules.movement.NoFall;
import dev.inky.client.module.modules.movement.SafeWalk;
import net.minecraft.client.Minecraft;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Player-level hooks, guarded to the local player so other players are simulated normally.
 *
 * <p>The attack event moved to the game mode mixin: vanilla sends the attack packet before it
 * calls {@code Player.attack}, so anything injected here (Criticals) arrived at the server after
 * the hit it was meant to modify.
 */
@Mixin(Player.class)
public class PlayerMixin {

    @Unique
    private boolean inky$isLocalPlayer() {
        return (Object) this == Minecraft.getInstance().player;
    }

    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void inky$noFall(double fallDistance, float damageMultiplier, DamageSource source,
                             CallbackInfoReturnable<Boolean> cir) {
        if (!inky$isLocalPlayer()) return;
        if (NoFall.INSTANCE != null && NoFall.INSTANCE.shouldCancelDamage()) cir.setReturnValue(false);
    }

    @Inject(method = "entityInteractionRange", at = @At("RETURN"), cancellable = true)
    private void inky$reachEntity(CallbackInfoReturnable<Double> cir) {
        if (!inky$isLocalPlayer()) return;
        if (Reach.INSTANCE != null && Reach.INSTANCE.isEnabled()) {
            cir.setReturnValue(Math.max(cir.getReturnValueD(), Reach.INSTANCE.getEntityRange()));
        }
    }

    @Inject(method = "blockInteractionRange", at = @At("RETURN"), cancellable = true)
    private void inky$reachBlock(CallbackInfoReturnable<Double> cir) {
        if (!inky$isLocalPlayer()) return;
        if (Reach.INSTANCE != null && Reach.INSTANCE.isEnabled()) {
            cir.setReturnValue(Math.max(cir.getReturnValueD(), Reach.INSTANCE.getBlockRange()));
        }
    }

    @Inject(method = "isStayingOnGroundSurface", at = @At("RETURN"), cancellable = true)
    private void inky$safeWalk(CallbackInfoReturnable<Boolean> cir) {
        if (!inky$isLocalPlayer()) return;
        var self = (net.minecraft.client.player.LocalPlayer) (Object) this;
        if ((SafeWalk.INSTANCE != null && SafeWalk.INSTANCE.holdAtEdge(self))
                || (dev.inky.client.module.modules.movement.Scaffold.INSTANCE != null
                    && dev.inky.client.module.modules.movement.Scaffold.INSTANCE.holdAtEdge())) {
            cir.setReturnValue(true);
        }
    }
}
