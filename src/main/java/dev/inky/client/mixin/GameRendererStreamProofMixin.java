package dev.inky.client.mixin;

import dev.inky.client.core.streamproof.StreamProofOverlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * StreamProof: clears the overlay before the world draws, takes out what the hand or an open
 * screen should cover once the world is drawn, and presents it after the GUI.
 */
@Mixin(GameRenderer.class)
public class GameRendererStreamProofMixin {

    @Inject(method = "render", at = @At("HEAD"))
    private void inky$beginOverlay(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        StreamProofOverlay.beginFrame();
    }

    /** After the world and hand, before the depth buffer is cleared for the GUI. */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V", shift = At.Shift.AFTER))
    private void inky$afterLevel(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        StreamProofOverlay.afterLevel();
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER))
    private void inky$endOverlay(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        StreamProofOverlay.endFrame();
    }
}
