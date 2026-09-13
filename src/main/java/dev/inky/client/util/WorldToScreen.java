package dev.inky.client.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Projects world positions to GUI coordinates with the current frame's camera matrices.
 *
 * <p>The camera render state is extracted before the HUD, so labels drawn with the HUD line up
 * with the world in the same frame. Call {@link #begin()} once per frame, then {@link #project}.
 */
public final class WorldToScreen {

    /** A projected point: GUI position, view depth, and GUI units per block at that depth. */
    public record Point(float x, float y, float depth, float unitsPerBlock) {}

    private static final Matrix4f VIEW_PROJ = new Matrix4f();
    private static float projY;
    private static Vec3 camPos = Vec3.ZERO;
    private static int screenW, screenH;
    private static boolean ready;

    private WorldToScreen() {}

    /** Captures this frame's camera. Returns false when there is no world camera to project with. */
    public static boolean begin() {
        Minecraft mc = Minecraft.getInstance();
        var cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        if (mc.level == null || !cam.initialized) return ready = false;
        VIEW_PROJ.set(cam.projectionMatrix).mul(cam.viewRotationMatrix);
        projY = cam.projectionMatrix.m11();
        camPos = cam.pos;
        screenW = mc.getWindow().getGuiScaledWidth();
        screenH = mc.getWindow().getGuiScaledHeight();
        return ready = true;
    }

    public static Vec3 cameraPos() { return camPos; }

    /** The GUI position of a world point, or null when it is behind the camera or well off screen. */
    public static Point project(double x, double y, double z) {
        if (!ready) return null;
        // Subtract in double precision first, so far-out coordinates keep their accuracy.
        Vector4f v = new Vector4f((float) (x - camPos.x), (float) (y - camPos.y), (float) (z - camPos.z), 1f);
        VIEW_PROJ.transform(v);
        if (v.w <= 0.05f) return null;
        float nx = v.x / v.w, ny = v.y / v.w;
        if (Math.abs(nx) > 1.2f || Math.abs(ny) > 1.2f) return null;
        return new Point((nx * 0.5f + 0.5f) * screenW, (0.5f - ny * 0.5f) * screenH, v.w, projY * screenH * 0.5f / v.w);
    }
}
