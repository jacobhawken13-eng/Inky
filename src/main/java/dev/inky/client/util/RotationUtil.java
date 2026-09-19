package dev.inky.client.util;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public final class RotationUtil {

    private RotationUtil() {}

    /** Yaw in degrees pointing from {@code from} to {@code to}. */
    public static float getYaw(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
    }

    /** Pitch in degrees pointing from {@code from} to {@code to}. */
    public static float getPitch(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        return (float) -Math.toDegrees(Math.atan2(dy, dist));
    }

    public static float[] getRotations(Vec3 from, Vec3 to) {
        return new float[]{ getYaw(from, to), getPitch(from, to) };
    }

    public static float[] getEntityRotations(Entity self, Entity target) {
        return getRotations(self.getEyePosition(), target.getEyePosition());
    }

    /**
     * Rotations to where {@code target} will be in {@code ticks} ticks, at the point of its
     * predicted box nearest your eyes (pulled a little inside it), so the look still lands on the
     * box when the attack arrives. Falls back to its eyes until its movement has been seen.
     */
    public static float[] getPredictedRotations(Entity self, Entity target, int ticks) {
        var tracker = dev.inky.client.core.predict.MotionTracker.INSTANCE;
        if (ticks <= 0 || !tracker.tracked(target)) return getEntityRotations(self, target);
        var box = tracker.predictBox(target, ticks);
        double inset = Math.min(0.1, Math.min(box.getXsize(), box.getYsize()) / 4);
        box = box.deflate(inset);
        Vec3 eye = self.getEyePosition();
        if (box.contains(eye)) return getRotations(eye, box.getCenter());
        Vec3 aim = new Vec3(Mth.clamp(eye.x, box.minX, box.maxX), Mth.clamp(eye.y, box.minY, box.maxY), Mth.clamp(eye.z, box.minZ, box.maxZ));
        return getRotations(eye, aim);
    }

    /** Steps toward a target angle by at most {@code speed} degrees. */
    public static float smoothRotation(float current, float target, float speed) {
        float diff = Mth.wrapDegrees(target - current);
        if (Math.abs(diff) <= speed) return target;
        return current + Math.signum(diff) * speed;
    }

    /**
     * Eases {@code current} toward {@code target} by a fraction of the remaining angle, so the
     * motion decelerates as it converges instead of sweeping linearly and snapping at the end.
     */
    public static float easeAngle(float current, float target, float factor) {
        float diff = Mth.wrapDegrees(target - current);
        float f    = Mth.clamp(factor, 0.05f, 1f);
        return current + diff * f;
    }

    /** Absolute angle between two yaw values, 0 to 180. */
    public static float angleDifference(float a, float b) {
        return Math.abs(Mth.wrapDegrees(a - b));
    }
}
