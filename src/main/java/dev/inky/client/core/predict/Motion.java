package dev.inky.client.core.predict;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The movement physics a walking entity follows, one tick at a time, and the reading of a
 * movement history into what the entity is doing. Pure: the world is reached only through a
 * {@link Collider}, so the physics can be tested without a game.
 *
 * <p>Order within a tick is vanilla's (LivingEntity.travel): a jump sets the vertical speed, the
 * entity moves by its velocity and is stopped by what it hits, then gravity and air drag apply.
 *
 * <p>Horizontal input is unknown for anyone but you, so walking is taken as steady: the speed you
 * see is the speed a held key gives, which is what it settles to within a few ticks. Turning is
 * read from how the direction of travel has been changing (circle strafing), and jumping from
 * whether the entity has been jumping again as soon as it lands (bunny hopping).
 */
public final class Motion {

    private Motion() {}

    public static final double GRAVITY = 0.08, AIR_DRAG = 0.98, JUMP = 0.42;
    /** The fastest turn believed, in radians per tick; beyond it the reading is noise. */
    public static final double MAX_TURN = 0.35;

    /** Moves a box through the world as far as it can go, like Entity.collideBoundingBox. */
    @FunctionalInterface
    public interface Collider {
        Vec3 collide(AABB box, Vec3 move);
    }

    /** Where an entity is and how it is moving at the start of a tick. */
    public record State(AABB box, double vx, double vy, double vz, boolean onGround) {
        public Vec3 feet() { return new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2); }
    }

    /**
     * What the entity is doing, read from its history: how fast it is turning, whether it jumps
     * every time it lands, and whether it is flying (elytra, creative, swimming), where the path is
     * a straight line.
     */
    public record Profile(double turnPerTick, boolean autoJump, boolean linear) {
        public static final Profile STEADY = new Profile(0, false, false);
    }

    /** One tick of movement. */
    public static State step(State s, Profile p, Collider world) {
        double vx = s.vx(), vy = s.vy(), vz = s.vz();
        if (p.turnPerTick() != 0) {
            double c = Math.cos(p.turnPerTick()), sn = Math.sin(p.turnPerTick());
            double rx = vx * c - vz * sn, rz = vx * sn + vz * c;
            vx = rx;
            vz = rz;
        }
        if (!p.linear() && s.onGround() && p.autoJump()) vy = JUMP;

        Vec3 move = new Vec3(vx, vy, vz);
        Vec3 got = world.collide(s.box(), move);
        boolean hitY = Math.abs(got.y - move.y) > 1e-7;
        boolean onGround = hitY && move.y < 0;
        if (Math.abs(got.x - move.x) > 1e-7) vx = 0;
        if (Math.abs(got.z - move.z) > 1e-7) vz = 0;
        if (hitY) vy = 0;
        if (!p.linear()) vy = (vy - GRAVITY) * AIR_DRAG;

        return new State(s.box().move(got), vx, vy, vz, onGround);
    }

    /** The states for the next {@code ticks} ticks, not counting the one given. */
    public static List<State> simulate(State start, Profile p, Collider world, int ticks) {
        State[] out = new State[Math.max(0, ticks)];
        State s = start;
        for (int i = 0; i < out.length; i++) out[i] = s = step(s, p, world);
        return List.of(out);
    }

    /**
     * The average turn per tick of the direction of travel, over horizontal velocities from oldest
     * to newest. Samples slower than a creep are skipped, as their direction is meaningless.
     */
    public static double turnRate(List<double[]> velocities) {
        double sum = 0;
        int n = 0;
        double[] prev = null;
        for (double[] v : velocities) {
            if (Math.hypot(v[0], v[1]) < 0.03) { prev = null; continue; }
            if (prev != null) {
                double a = Math.atan2(v[1], v[0]) - Math.atan2(prev[1], prev[0]);
                while (a > Math.PI) a -= 2 * Math.PI;
                while (a < -Math.PI) a += 2 * Math.PI;
                sum += a;
                n++;
            }
            prev = v;
        }
        if (n < 2) return 0; // one change of direction is a turn, not turning
        double rate = sum / n;
        if (Math.abs(rate) < 0.01) return 0;
        return Math.max(-MAX_TURN, Math.min(MAX_TURN, rate));
    }
}
