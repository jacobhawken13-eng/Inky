package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.ElytraFly;
import dev.inky.client.module.modules.movement.GhostBridge;
import dev.inky.client.module.modules.player.GhostHand;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Right-click and left-click hooks: GhostHand opens containers behind walls, ElytraFly fires fake rockets, GhostBridge draws. */
@Mixin(Minecraft.class)
public class MinecraftUseItemMixin {

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void inky$ghostHand(CallbackInfo ci) {
        var corners = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
        if (corners != null && corners.onUse()) ci.cancel();
        else if (GhostHand.INSTANCE != null && GhostHand.INSTANCE.tryOpen()) ci.cancel();
        else if (ElytraFly.INSTANCE != null && ElytraFly.INSTANCE.fakeFireworkClick()) ci.cancel();
        else if (GhostBridge.INSTANCE != null && GhostBridge.INSTANCE.onUse()) ci.cancel();
    }

    /** GhostBridge: left-click erases a ghost block instead of attacking. */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void inky$ghostErase(CallbackInfoReturnable<Boolean> cir) {
        var corners = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
        if (corners != null && corners.onAttack()) cir.setReturnValue(false);
        else if (GhostBridge.INSTANCE != null && GhostBridge.INSTANCE.onAttack()) cir.setReturnValue(false);
    }

    /** CornerTool: holding left click must not start breaking the block either. */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void inky$cornerNoBreak(boolean down, CallbackInfo ci) {
        var corners = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
        if (corners != null && corners.active()) ci.cancel();
    }
}
