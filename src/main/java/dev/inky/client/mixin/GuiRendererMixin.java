package dev.inky.client.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.inky.client.core.streamproof.StreamProofOverlay;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** StreamProof: the overlay's own GUI renderer draws into the hidden overlay target. */
@Mixin(GuiRenderer.class)
public class GuiRendererMixin {

    @Redirect(method = "draw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private RenderTarget inky$overlayTarget(GameRenderer gameRenderer) {
        RenderTarget overlay = StreamProofOverlay.targetFor(this);
        return overlay != null ? overlay : gameRenderer.mainRenderTarget();
    }
}
