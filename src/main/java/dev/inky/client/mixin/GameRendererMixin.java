package dev.inky.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.inky.client.module.modules.render.NoRender;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoRender: suppresses the damage tilt and the walking view bob. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void inky$noHurtCam(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
        if (NoRender.INSTANCE != null && NoRender.INSTANCE.noHurtCam()) ci.cancel();
    }

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void inky$noViewBob(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
        if (NoRender.INSTANCE != null && NoRender.INSTANCE.noViewBob()) ci.cancel();
    }
}
