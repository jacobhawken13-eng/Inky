package dev.inky.client.core.predict;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MotionTest {

    /** A floor at y = 0, and a wall at x = wallX when given. */
    private static Motion.Collider world(double wallX) {
        return (box, move) -> {
            double y = move.y;
            if (box.minY + y < 0) y = -box.minY;
            double x = move.x;
            if (box.maxX + x > wallX) x = Math.max(0, wallX - box.maxX);
            return new Vec3(x, y, move.z);
        };
    }

    private static final Motion.Collider FLOOR = world(Double.MAX_VALUE);

    private static AABB player(double x, double y, double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
    }

    @Test
    void standingStaysPut() {
        Motion.State s = new Motion.State(player(0, 0, 0), 0, -0.0784, 0, true);
        for (Motion.State t : Motion.simulate(s, Motion.Profile.STEADY, FLOOR, 40)) {
            assertEquals(0, t.box().minY, 1e-9);
            assertTrue(t.onGround());
        }
    }

    @Test
    void bunnyHopReachesVanillaJumpHeightAndLandsAfterTwelveTicks() {
        Motion.State s = new Motion.State(player(0, 0, 0), 0, 0, 0, true);
        Motion.Profile hop = new Motion.Profile(0, true, false);
        List<Motion.State> path = Motion.simulate(s, hop, FLOOR, 12);
        double apex = path.stream().mapToDouble(t -> t.box().minY).max().orElseThrow();
        assertEquals(1.2522, apex, 1e-3); // the vanilla jump height
        assertTrue(path.get(11).onGround(), "lands on the 12th tick, as a vanilla jump does");
        for (int i = 0; i < 11; i++) assertFalse(path.get(i).onGround(), "airborne at tick " + i);
    }

    @Test
    void fallsAndLands() {
        Motion.State s = new Motion.State(player(0, 10, 0), 0, 0, 0, false);
        List<Motion.State> path = Motion.simulate(s, Motion.Profile.STEADY, FLOOR, 60);
        Motion.State end = path.get(path.size() - 1);
        assertEquals(0, end.box().minY, 1e-9);
        assertTrue(end.onGround());
    }

    @Test
    void walkingKeepsItsSpeedAndStopsAtAWall() {
        Motion.State s = new Motion.State(player(0, 0, 0), 0.28, -0.0784, 0, true); // sprinting speed
        List<Motion.State> path = Motion.simulate(s, Motion.Profile.STEADY, world(3.0), 30);
        assertEquals(0.28 * 5, path.get(4).feet().x, 1e-9);
        Motion.State end = path.get(path.size() - 1);
        assertEquals(3.0, end.box().maxX, 1e-9);
        assertEquals(0, end.vx(), 1e-9);
    }

    @Test
    void turningFollowsACircle() {
        double step = 0.1, r = 0.25;
        List<double[]> vel = new ArrayList<>();
        for (int i = 0; i < 8; i++) vel.add(new double[]{ Math.cos(i * step) * r, Math.sin(i * step) * r });
        assertEquals(step, Motion.turnRate(vel), 1e-9);

        Motion.State s = new Motion.State(player(0, 0, 0), r, -0.0784, 0, true);
        List<Motion.State> path = Motion.simulate(s, new Motion.Profile(step, false, false), FLOOR, 5);
        Motion.State last = path.get(4);
        assertEquals(Math.cos(5 * step) * r, last.vx(), 1e-9);
        assertEquals(Math.sin(5 * step) * r, last.vz(), 1e-9);
    }

    @Test
    void straightLineAndStandingAreNotTurning() {
        List<double[]> line = new ArrayList<>();
        for (int i = 0; i < 8; i++) line.add(new double[]{ 0.2, 0.1 });
        assertEquals(0, Motion.turnRate(line));

        List<double[]> still = new ArrayList<>();
        for (int i = 0; i < 8; i++) still.add(new double[]{ 0.001 * i, 0 });
        assertEquals(0, Motion.turnRate(still));
    }

    @Test
    void linearFlightIgnoresGravity() {
        Motion.State s = new Motion.State(player(0, 50, 0), 1.0, -0.5, 0, false);
        Motion.State end = Motion.simulate(s, new Motion.Profile(0, false, true), FLOOR, 10).get(9);
        assertEquals(45, end.box().minY, 1e-9);
        assertEquals(10, end.feet().x, 1e-9);
    }
}
