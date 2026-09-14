package dev.inky.client.mixin;

import dev.inky.client.module.modules.render.Zoom;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Zoom Lower Sensitivity: scales mouse turning for the local player while zoomed. */
@Mixin(Entity.class)
public class ZoomTurnMixin {

    @ModifyVariable(method = "turn", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double inky$zoomYaw(double xo) {
        return xo * scale();
    }

    @ModifyVariable(method = "turn", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double inky$zoomPitch(double yo) {
        return yo * scale();
    }

    private double scale() {
        Zoom zoom = Zoom.INSTANCE;
        return zoom != null && (Object) this == Minecraft.getInstance().player ? zoom.sensitivityScale() : 1.0;
    }
}
