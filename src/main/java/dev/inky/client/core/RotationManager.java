package dev.inky.client.core;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;

/**
 * Central arbiter for server-side rotations.
 *
 * <p>Two ways in:
 * <ul>
 *   <li>{@link #face} sends the rotation immediately. Use it right before an attack or a
 *       placement. The server processes packets in order, so the rotation has to arrive before
 *       the action it justifies; requesting it for the end of the tick sent it after the attack,
 *       which made "silent" aim useless against any server that checks it.</li>
 *   <li>{@link #request} queues a rotation for the end of the tick, highest priority wins. Use it
 *       for continuous aim that is not tied to a specific packet.</li>
 * </ul>
 *
 * <p>The camera is never touched in either case.
 */
public class RotationManager {

    public static RotationManager INSTANCE;

    private final Minecraft mc = Minecraft.getInstance();

    private float   yaw, pitch;
    private int     priority = Integer.MIN_VALUE;
    private boolean active;

    private boolean sentThisTick;
    private float   sentYaw, sentPitch;

    public RotationManager() {
        INSTANCE = this;
    }

    /** Sends a rotation right now, ahead of whatever packet the caller sends next. */
    public void face(float yaw, float pitch) {
        if (mc.player == null || mc.player.connection == null) return;
        float y = Mth.wrapDegrees(yaw), p = Mth.clamp(pitch, -90f, 90f);
        mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(y, p, mc.player.onGround(), mc.player.horizontalCollision));
        sentThisTick = true;
        sentYaw = y;
        sentPitch = p;
    }

    /** Queues a rotation for the end of this tick. On ties the later request wins. */
    public void request(float yaw, float pitch, int priority) {
        if (active && priority < this.priority) return;
        this.yaw      = Mth.wrapDegrees(yaw);
        this.pitch    = Mth.clamp(pitch, -90f, 90f);
        this.priority = priority;
        this.active   = true;
    }

    public boolean isActive() { return active; }
    public float   getYaw()   { return yaw; }
    public float   getPitch() { return pitch; }

    /** Called once per tick after module dispatch. */
    public void flush() {
        if (active && mc.player != null && mc.player.connection != null) {
            boolean duplicate = sentThisTick && sentYaw == yaw && sentPitch == pitch;
            if (!duplicate) {
                mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(
                    yaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
            }
        }
        active = false;
        priority = Integer.MIN_VALUE;
        sentThisTick = false;
    }
}
