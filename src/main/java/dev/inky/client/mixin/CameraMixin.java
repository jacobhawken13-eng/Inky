package dev.inky.client.mixin;

import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.render.Zoom;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yRot, float xRot);
    @Shadow private boolean detached;

    /**
     * Zoom. The projection is built from the camera fov field, which {@code update} fills from
     * this method; hooking {@code getFov} (as before) changed nothing that drew the world.
     */
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void inky$zoom(float partialTicks, CallbackInfoReturnable<Float> cir) {
        // currentFactor eases toward the target every frame, including back out after Zoom turns off.
        Zoom zoom = Zoom.INSTANCE;
        if (zoom != null) {
            float factor = zoom.currentFactor();
            if (factor > 1.001F) cir.setReturnValue(cir.getReturnValueF() / factor);
        }
    }

    /** Freecam: take position and rotation right after vanilla aligns with the player. */
    @Inject(
        method = "update",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;alignWithEntity(F)V", shift = At.Shift.AFTER)
    )
    private void inky$freecam(DeltaTracker deltaTracker, CallbackInfo ci) {
        Freecam fc = Freecam.INSTANCE;
        if (fc == null || !fc.isEnabled()) return;
        this.detached = true;
        setRotation(fc.getYaw(), fc.getPitch());
        setPosition(fc.getInterpolatedPos(deltaTracker.getGameTimeDeltaPartialTick(true)));
    }
}
