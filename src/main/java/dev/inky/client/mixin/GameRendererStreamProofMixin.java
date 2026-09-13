package dev.inky.client.mixin;

import dev.inky.client.core.streamproof.StreamProofOverlay;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** StreamProof: clears the overlay before the world draws, and presents it after the GUI. */
@Mixin(GameRenderer.class)
public class GameRendererStreamProofMixin {

    @Inject(method = "render", at = @At("HEAD"))
    private void inky$beginOverlay(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        StreamProofOverlay.beginFrame();
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER))
    private void inky$endOverlay(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        StreamProofOverlay.endFrame();
    }
}
