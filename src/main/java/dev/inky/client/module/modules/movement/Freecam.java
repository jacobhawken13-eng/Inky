package dev.inky.client.module.modules.movement;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Detaches the camera from the body.
 *
 * <p>The camera has its own position and rotation. Mouse movement is routed to the camera by the
 * entity mixin instead of turning the player, so looking around no longer rotates your body on
 * the server. The body is pinned in place every tick.
 */
public class Freecam extends Module {

    public static Freecam INSTANCE;

    public final NumberSetting<Float> speed = register(
        new NumberSetting<>("Speed", "Camera movement speed", 1.0f, 0.1f, 5.0f));

    private Vec3 cameraPos, prevCameraPos;
    private float camYaw, camPitch;

    private Vec3  savedPos;

    public Freecam() {
        super("Freecam", "Detaches your camera so you can look around", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        if (mc.player == null) { disable(); return; }
        cameraPos     = mc.player.getEyePosition();
        prevCameraPos = cameraPos;
        savedPos      = mc.player.position();
        camYaw        = mc.player.getYRot();
        camPitch      = mc.player.getXRot();
    }

    @Override
    protected void onDisable() {
        if (mc.player != null && savedPos != null) {
            mc.player.setPos(savedPos.x, savedPos.y, savedPos.z);
            mc.player.setDeltaMovement(Vec3.ZERO);
        }
    }

    @Override public void onWorldChanged() { cameraPos = null; savedPos = null; }

    /** Receives mouse turn deltas in place of the player. Same scaling as vanilla. */
    public void turn(double dx, double dy) {
        camYaw  += (float) dx * 0.15F;
        camPitch = Mth.clamp(camPitch + (float) dy * 0.15F, -90F, 90F);
    }

    public float getYaw()   { return camYaw; }
    public float getPitch() { return camPitch; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || cameraPos == null || savedPos == null) return;

        prevCameraPos = cameraPos;

        mc.player.setPos(savedPos.x, savedPos.y, savedPos.z);
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.fallDistance = 0;

        var move = mc.player.input.getMoveVector();
        boolean up   = mc.player.input.keyPresses.jump();
        boolean down = mc.player.input.keyPresses.shift();

        double s = speed.asFloat() * 0.4;
        Vec3 forward = RenderUtil.viewVector(camYaw, camPitch);
        double yaw = Math.toRadians(camYaw);
        Vec3 right = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));

        Vec3 delta = forward.scale(move.y * s).add(right.scale(move.x * s))
                .add(0, (up ? s : 0) - (down ? s : 0), 0);
        cameraPos = cameraPos.add(delta);
    }

    public Vec3 getInterpolatedPos(float tickDelta) {
        if (cameraPos == null) return Vec3.ZERO;
        if (prevCameraPos == null) return cameraPos;
        return prevCameraPos.lerp(cameraPos, tickDelta);
    }
}
