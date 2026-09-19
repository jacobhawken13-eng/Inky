package dev.inky.client.core;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Central arbiter for server-side ("silent") rotations.
 *
 * <p>A rotation reaches the server only inside the game's own movement packet, never as a packet
 * of its own. Anti-cheats that replay the client (Grim) treat every movement packet as a tick, so
 * an extra rotation packet made two ticks out of one (Timer), put the attack after the tick's
 * movement (Post) and repeated the same look (AimDuplicateLook).
 *
 * <p>How it works: modules {@link #request} a rotation during their tick, which runs at the start
 * of the client tick. For the length of the player's own tick the requested rotation is swapped in,
 * so movement, the jump boost and the movement packet all use it, then the real rotation is put
 * back and the camera never moves. Walking keys are remapped against the swapped-in yaw so you
 * still go where the camera faces ({@link #remapKeys}), which keeps the movement consistent with
 * the keys the server is told about.
 *
 * <p>An action that depends on the rotation (an attack, a placement) waits until the server has
 * it: {@link #lookHits} checks the rotation from the last movement packet, the same one the server
 * checks the action against.
 */
public class RotationManager {

    public static RotationManager INSTANCE;

    private final Minecraft mc = Minecraft.getInstance();

    private float   yaw, pitch;
    private int     priority = Integer.MIN_VALUE;
    private boolean active;

    /** The rotation in the last movement packet sent, which is what the server believes. */
    private float   serverYaw, serverPitch;
    private boolean serverKnown;

    /** The real rotation, held while the requested one is swapped in for the player's tick. */
    private float   realYaw, realPitch;
    private boolean swapped;

    public RotationManager() {
        INSTANCE = this;
    }

    /** Requests a rotation for this tick's movement packet. The highest priority wins; ties go to the later request. */
    public void request(float yaw, float pitch, int priority) {
        if (active && priority < this.priority) return;
        this.yaw      = yaw;
        this.pitch    = Mth.clamp(pitch, -90f, 90f);
        this.priority = priority;
        this.active   = true;
    }

    /**
     * Requests a rotation at top priority and says whether the server already has it, to within a
     * degree. Prefer {@link #lookHits} before an action: it checks what the server will check.
     */
    public boolean face(float yaw, float pitch) {
        request(yaw, pitch, Integer.MAX_VALUE);
        return aligned(yaw, pitch, 1f);
    }

    public boolean aligned(float yaw, float pitch, float tolerance) {
        return Math.abs(Mth.wrapDegrees(yaw - serverYaw())) <= tolerance && Math.abs(pitch - serverPitch()) <= tolerance;
    }

    public boolean isActive() { return active; }
    public float   getYaw()   { return yaw; }
    public float   getPitch() { return pitch; }

    /**
     * The camera's yaw: the real one while a silent rotation is swapped in for the player's tick,
     * which is what the walking keys are relative to.
     */
    public float cameraYaw(LocalPlayer p) {
        return swapped ? realYaw : p.getYRot();
    }

    public float serverYaw()   { return serverKnown || mc.player == null ? serverYaw : mc.player.getYRot(); }
    public float serverPitch() { return serverKnown || mc.player == null ? serverPitch : mc.player.getXRot(); }

    /** Where the server believes you are looking. */
    public Vec3 serverLook() {
        return Vec3.directionFromRotation(serverPitch(), serverYaw());
    }

    /**
     * True when the look the server has, from your eyes, hits the box within the given reach. This
     * is the test an anti-cheat applies to an attack or a placement.
     */
    public boolean lookHits(AABB box, double reach) {
        if (mc.player == null) return false;
        Vec3 eye = mc.player.getEyePosition();
        if (box.contains(eye)) return true;
        return box.clip(eye, eye.add(serverLook().scale(reach))).isPresent();
    }

    /**
     * Runs a click with the player turned to the rotation the server has, so the game predicts
     * what the server will do: a door, stairs or a log take their facing from it. Put back before
     * anything is drawn, so the camera never shows it.
     */
    public void withServerRotation(LocalPlayer p, Runnable action) {
        float yaw = p.getYRot(), pitch = p.getXRot();
        p.setYRot(yaw + Mth.wrapDegrees(serverYaw() - yaw));
        p.setXRot(serverPitch());
        try {
            action.run();
        } finally {
            p.setYRot(yaw);
            p.setXRot(pitch);
        }
    }

    /** Called for every movement packet with a rotation that goes out. */
    public void onRotationSent(float yaw, float pitch) {
        serverYaw = yaw;
        serverPitch = pitch;
        serverKnown = true;
    }

    public void onDisconnect() {
        serverKnown = false;
        active = false;
        swapped = false;
    }

    // -- The player's tick -------------------------------------------------------------------------

    /** Start of the player's tick: swap in the requested rotation. */
    public void beginPlayerTick(LocalPlayer p) {
        if (!active || swapped) return;
        realYaw = p.getYRot();
        realPitch = p.getXRot();
        // The nearest equivalent angle, so the yaw sent never jumps by whole turns.
        p.setYRot(realYaw + Mth.wrapDegrees(yaw - realYaw));
        p.setXRot(pitch);
        swapped = true;
    }

    /** End of the player's tick: put the real rotation back, and forget the request. */
    public void endPlayerTick(LocalPlayer p) {
        if (swapped) {
            p.setYRot(realYaw);
            p.setXRot(realPitch);
            // The tick copied the swapped rotation into the previous-frame fields; the camera must
            // interpolate from where it really was.
            p.yRotO = realYaw;
            p.xRotO = realPitch;
            swapped = false;
        }
        active = false;
        priority = Integer.MIN_VALUE;
    }

    /**
     * Walking keys for the swapped-in yaw that best keep the direction you meant relative to the
     * camera, as {forward, backward, left, right}; null when nothing needs changing.
     */
    public boolean[] remapKeys(boolean forward, boolean backward, boolean left, boolean right) {
        if (!swapped) return null;
        float f = (forward ? 1 : 0) - (backward ? 1 : 0);
        float s = (left ? 1 : 0) - (right ? 1 : 0);
        if (f == 0 && s == 0) return null;
        double delta = Mth.wrapDegrees((double) mc.player.getYRot() - realYaw);
        if (Math.abs(delta) < 1e-3) return null;
        // Direction of travel in the camera's frame, then turned into the swapped yaw's frame.
        double want = Math.atan2(s, f) + Math.toRadians(delta);
        int best = Math.floorMod((int) Math.round(want / (Math.PI / 4)), 8);
        // 0 = forward, counter-clockwise in steps of 45 degrees towards the left.
        int[][] keys = { {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1} };
        int nf = keys[best][0], ns = keys[best][1];
        return new boolean[]{ nf > 0, nf < 0, ns > 0, ns < 0 };
    }
}
