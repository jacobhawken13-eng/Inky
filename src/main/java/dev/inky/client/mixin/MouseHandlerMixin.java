package dev.inky.client.mixin;

import dev.inky.client.core.CpsTracker;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.lwjgl.glfw.GLFW;

/** Feeds the CPS counter. */
@Mixin(MouseHandler.class)
public class MouseHandlerMixin {

    @Inject(method = "onButton", at = @At("HEAD"))
    private void inky$cps(long handle, MouseButtonInfo rawButtonInfo, int action, CallbackInfo ci) {
        if (action == GLFW.GLFW_PRESS) CpsTracker.click(rawButtonInfo.button());
    }
}
