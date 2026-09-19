package dev.inky.client.core.predict;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BallisticsTest {

    private static final Ballistics.Projectile ARROW = new Ballistics.Projectile(3.0, 0.05, 0.99);

    /** Flies a shot the way the game does and returns its height at the given distance. */
    private static double fly(Ballistics.Projectile p, float pitch, double dist) {
        double[] h = Ballistics.heightAt(p, Math.toRadians(-pitch), dist);
        assertNotNull(h, "the shot reaches " + dist);
        return h[0];
    }

    @Test
    void hitsTargetsAtManyDistancesAndHeights() {
        for (double dist : new double[]{ 3, 10, 25, 40, 60, 80 }) {
            for (double dy : new double[]{ -15, -3, 0, 4, 12 }) {
                Ballistics.Shot shot = Ballistics.solve(ARROW, dist, dy);
                assertNotNull(shot, "in range: " + dist + ", " + dy);
                assertEquals(dy, fly(ARROW, shot.pitch(), dist), 0.02, "height at " + dist + " for " + dy);
                assertTrue(shot.ticks() > 0);
            }
        }
    }

    @Test
    void aimsHigherTheFurtherAway() {
        float near = Ballistics.solve(ARROW, 10, 0).pitch();
        float far = Ballistics.solve(ARROW, 50, 0).pitch();
        assertTrue(far < near, "negative pitch is up: " + far + " should be above " + near);
        assertTrue(near < 0, "even a near level shot aims slightly up");
    }

    @Test
    void takesTheFlatArc() {
        // Both arcs reach 40 blocks; the flat one is the one worth shooting.
        assertTrue(Ballistics.solve(ARROW, 40, 0).pitch() > -20f);
    }

    @Test
    void outOfRangeIsNull() {
        assertNull(Ballistics.solve(new Ballistics.Projectile(0.5, 0.05, 0.99), 200, 0));
    }

    @Test
    void flightTimeGrowsWithDistance() {
        assertTrue(Ballistics.solve(ARROW, 60, 0).ticks() > Ballistics.solve(ARROW, 20, 0).ticks());
        assertEquals(20 / 3.0, Ballistics.solve(ARROW, 20, 0).ticks(), 1.0);
    }
}
