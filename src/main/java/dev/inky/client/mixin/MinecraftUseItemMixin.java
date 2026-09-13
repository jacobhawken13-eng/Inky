package dev.inky.client.mixin;

import dev.inky.client.module.modules.player.GhostHand;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GhostHand: gets first look at every right-click, to open a container behind a wall. */
@Mixin(Minecraft.class)
public class MinecraftUseItemMixin {

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void inky$ghostHand(CallbackInfo ci) {
        if (GhostHand.INSTANCE != null && GhostHand.INSTANCE.tryOpen()) ci.cancel();
    }
}
