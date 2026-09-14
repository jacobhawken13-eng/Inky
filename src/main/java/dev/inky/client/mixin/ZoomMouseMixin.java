package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.render.Zoom;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom: while zoomed, the scroll wheel zooms instead of changing the hotbar slot. */
@Mixin(MouseHandler.class)
public class ZoomMouseMixin {

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void inky$zoomScroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        Freecam freecam = Freecam.INSTANCE;
        if (freecam != null && freecam.capturesScroll()) {
            freecam.onScroll(yoffset);
            ci.cancel();
            return;
        }
        Zoom zoom = Zoom.INSTANCE;
        if (zoom == null || !zoom.capturesScroll()) return;
        zoom.onScroll(yoffset);
        ci.cancel();
    }
}
