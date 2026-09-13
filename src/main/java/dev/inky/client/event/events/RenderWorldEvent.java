package dev.inky.client.event.events;

import dev.inky.client.event.Event;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Fired once per frame during the world render pass.
 *
 * <p>26.2 renders the world by submission rather than immediate mode: modules hand geometry to
 * the {@link SubmitNodeCollector}, which the engine batches and draws. {@link #getPoseStack()}
 * is already translated to camera space by the dispatcher, so submitted geometry uses world
 * coordinates relative to the camera.
 */
public class RenderWorldEvent extends Event {
    private final PoseStack           poseStack;
    private final Camera              camera;
    private final float               tickDelta;
    private final SubmitNodeCollector collector;

    public RenderWorldEvent(PoseStack poseStack, Camera camera, float tickDelta, SubmitNodeCollector collector) {
        this.poseStack = poseStack;
        this.camera    = camera;
        this.tickDelta = tickDelta;
        this.collector = collector;
    }

    public PoseStack           getPoseStack() { return poseStack; }
    public Camera              getCamera()    { return camera; }
    public float               getTickDelta() { return tickDelta; }
    public SubmitNodeCollector getCollector() { return collector; }
}
