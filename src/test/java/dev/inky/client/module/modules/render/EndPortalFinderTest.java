package dev.inky.client.module.modules.render;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndPortalFinderTest {

    /** A line from (x, z) aimed exactly at (tx, tz), the way an eye aims at the stronghold's chunk corner. */
    private static EndPortalFinder.Bearing toward(double x, double z, double tx, double tz) {
        return new EndPortalFinder.Bearing(x, z, Math.atan2(tz - z, tx - x), false, 0);
    }

    @Test
    void twoThrowsFindTheChunkCorner() {
        // A stronghold chunk corner 1600 blocks out, thrown at from two places 300 blocks apart.
        var estimate = EndPortalFinder.triangulate(List.of(toward(0, 0, 1616, -432), toward(0, 300, 1616, -432)));
        assertNotNull(estimate);
        assertEquals(1616, estimate.x());
        assertEquals(-432, estimate.z());
    }

    @Test
    void smallAimErrorsStillSnapToTheRightCorner() {
        // Each heading off by a tenth of a degree, which at 1600 blocks is nearly 3 blocks sideways.
        double tx = 1616, tz = -432;
        var a = toward(0, 0, tx, tz);
        var b = toward(200, 400, tx, tz);
        var estimate = EndPortalFinder.triangulate(List.of(
            new EndPortalFinder.Bearing(a.x(), a.z(), a.angle() + Math.toRadians(0.1), false, 0),
            new EndPortalFinder.Bearing(b.x(), b.z(), b.angle() - Math.toRadians(0.1), false, 0)));
        assertNotNull(estimate);
        assertTrue(Math.abs(estimate.x() - tx) <= 32 && Math.abs(estimate.z() - tz) <= 32,
            "within two chunks: " + estimate);
        assertEquals(0, Math.floorMod(estimate.x(), 16));
        assertEquals(0, Math.floorMod(estimate.z(), 16));
    }

    @Test
    void oneLineOrParallelLinesGiveNoAnswer() {
        assertNull(EndPortalFinder.triangulate(List.of(toward(0, 0, 1000, 0))));
        // Two throws from nearly the same line of sight barely cross, so no guess is made.
        assertNull(EndPortalFinder.triangulate(List.of(toward(0, 0, 2000, 0), toward(10, 0.1, 2000, 0.5))));
    }

    @Test
    void aCrossingBehindTheThrowsIsRejected() {
        // Both head west but spread apart (one drifts north, one south), so they only meet if run
        // backwards, east of where they were thrown. That crossing is not a stronghold.
        var a = new EndPortalFinder.Bearing(0, 0, Math.toRadians(-170), false, 0);
        var b = new EndPortalFinder.Bearing(0, 100, Math.toRadians(170), false, 0);
        assertNull(EndPortalFinder.triangulate(List.of(a, b)));
    }
}
