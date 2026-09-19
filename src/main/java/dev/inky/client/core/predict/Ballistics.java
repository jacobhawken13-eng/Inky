package dev.inky.client.core.predict;

/**
 * Aiming a projectile that falls: the pitch that puts it at a given height a given horizontal
 * distance away, with the tick-by-tick drag and gravity the game uses. Pure, so it is tested
 * without a game.
 *
 * <p>Vanilla order within a projectile's tick: it moves by its velocity, then the velocity is
 * scaled by the drag and gravity is taken off.
 */
public final class Ballistics {

    private Ballistics() {}

    /** A projectile type: launch speed in blocks per tick, gravity, and drag per tick. */
    public record Projectile(double speed, double gravity, double drag) {}

    /** A solution: pitch in degrees (negative is up, as in the game) and ticks in flight. */
    public record Shot(float pitch, double ticks) {}

    private static final int MAX_TICKS = 400;

    /**
     * Height reached at horizontal distance {@code dist} when launched at {@code angle} radians
     * above the horizon, and the ticks taken, or null when it never gets that far.
     */
    static double[] heightAt(Projectile p, double angle, double dist) {
        double x = 0, y = 0, vx = Math.cos(angle) * p.speed(), vy = Math.sin(angle) * p.speed();
        for (int t = 0; t < MAX_TICKS; t++) {
            double nx = x + vx, ny = y + vy;
            if (nx >= dist) {
                double f = vx <= 0 ? 0 : (dist - x) / vx;
                return new double[]{ y + vy * f, t + f };
            }
            x = nx;
            y = ny;
            vx *= p.drag();
            vy = vy * p.drag() - p.gravity();
            if (vx < 1e-4 || y < -512) return null;
        }
        return null;
    }

    /**
     * The launch angle, in radians, that reaches the greatest height at horizontal distance
     * {@code dist}. Below it the height rises with the angle (the flat arc), above it it falls
     * again (the lob). Not the angle that carries furthest: a target close and high above needs
     * a steeper shot than that.
     */
    static double highestAngle(Projectile p, double dist) {
        double lo = Math.toRadians(-89), hi = Math.toRadians(85);
        for (int i = 0; i < 60; i++) {
            double m1 = lo + (hi - lo) / 3, m2 = hi - (hi - lo) / 3;
            if (height(p, m1, dist) < height(p, m2, dist)) lo = m1; else hi = m2;
        }
        return (lo + hi) / 2;
    }

    private static double height(Projectile p, double angle, double dist) {
        double[] h = heightAt(p, angle, dist);
        return h == null ? Double.NEGATIVE_INFINITY : h[0];
    }

    /**
     * The flatter of the two arcs that hit a point {@code dist} blocks away horizontally and
     * {@code dy} blocks up, or null when the point is out of range.
     */
    public static Shot solve(Projectile p, double dist, double dy) {
        if (dist < 0.05) return new Shot(dy >= 0 ? -90f : 90f, Math.abs(dy) / p.speed());
        double top = highestAngle(p, dist);
        double[] best = heightAt(p, top, dist);
        if (best == null || best[0] < dy) return null;
        double lo = Math.toRadians(-89), hi = top;
        double[] at = best;
        for (int i = 0; i < 50; i++) {
            double mid = (lo + hi) / 2;
            double[] h = heightAt(p, mid, dist);
            if (h == null || h[0] < dy) lo = mid; else { hi = mid; at = h; }
        }
        return new Shot((float) -Math.toDegrees(hi), at[1]);
    }
}
