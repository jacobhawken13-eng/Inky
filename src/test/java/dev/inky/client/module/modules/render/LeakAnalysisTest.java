package dev.inky.client.module.modules.render;

import dev.inky.client.module.modules.render.LeakAnalysis.Dimension;
import dev.inky.client.module.modules.render.LeakAnalysis.Finding;
import dev.inky.client.module.modules.render.LeakAnalysis.Spot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LeakAnalysisTest {

    private static Spot peak(int x, int y, int z, int light) { return new Spot(x, y, z, light, true, true); }
    private static Spot solid(int x, int y, int z, int light) { return new Spot(x, y, z, light, false, true); }

    @Test
    void anAmethystGeodeIsOneNaturalFinding() {
        // The screenshot case: dozens of light-4 peaks a few blocks apart.
        List<Spot> spots = new ArrayList<>();
        for (int i = 0; i < 30; i++) spots.add(peak(100 + (i % 6) * 2, 20 + (i / 6), 50 + (i % 3) * 2, i % 2 == 0 ? 4 : 5));
        List<Finding> out = LeakAnalysis.analyse(spots, Dimension.OVERWORLD);
        assertEquals(1, out.size(), "one cluster, one finding");
        assertTrue(out.get(0).natural());
        assertTrue(out.get(0).score() < 20, "a geode is not a base: " + out.get(0));
        assertEquals(30, out.get(0).spots());
    }

    @Test
    void aLitFurnaceRanksAboveATorchAboveLava() {
        List<Spot> spots = new ArrayList<>();
        spots.add(peak(0, 10, 0, 13));                       // furnace
        spots.add(peak(200, 10, 0, 14));                     // torch, alone
        for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) spots.add(solid(400 + x, -40, z, 15)); // lava lake
        List<Finding> out = LeakAnalysis.analyse(spots, Dimension.OVERWORLD);
        assertEquals(3, out.size());
        assertTrue(out.get(0).reason().contains("furnace"), out.get(0).reason());
        assertTrue(out.get(1).reason().contains("torch"), out.get(1).reason());
        assertEquals("lava under ground", out.get(2).reason());
        assertTrue(out.get(2).natural());
        assertTrue(out.get(0).score() > out.get(1).score() && out.get(1).score() > out.get(2).score());
    }

    @Test
    void torchesInARowAreAHiddenTunnel() {
        List<Spot> spots = new ArrayList<>();
        for (int i = 0; i < 4; i++) spots.add(peak(i * 8, 12, 0, 14));
        List<Finding> out = LeakAnalysis.analyse(spots, Dimension.OVERWORLD);
        assertEquals(1, out.size(), "8 blocks apart is still one finding");
        assertTrue(out.get(0).score() >= 80, out.get(0).toString());
        assertTrue(out.get(0).contains(24, 12, 0));
    }

    @Test
    void aLitRoomBehindAntiXray() {
        List<Spot> spots = new ArrayList<>();
        spots.add(peak(5, 5, 5, 14));
        for (int x = 2; x < 9; x++) for (int z = 2; z < 9; z++) spots.add(solid(x, 5, z, 10));
        Finding f = LeakAnalysis.analyse(spots, Dimension.OVERWORLD).get(0);
        assertTrue(f.reason().contains("room"), f.reason());
        assertEquals(5, f.ax());
        assertEquals(14, f.maxLight());
    }

    @Test
    void aGeodeBesideALitRoomStaysSeparateAndTheRoomsEdgeIsNoFinding() {
        // The in-game self-test's layout: a lit room, and 8 blocks on a geode.
        List<Spot> spots = new ArrayList<>();
        spots.add(peak(19, 0, -1, 14));
        spots.add(peak(21, 0, 1, 13));
        for (int x = 17; x <= 21; x++) for (int z = -2; z <= 2; z++) spots.add(solid(x, 1, z, 12 - Math.abs(z) * 4)); // fades to 4 at the edge
        for (int i = 0; i < 6; i++) spots.add(peak(17 + (i % 3) * 2, 0, 10 + (i / 3) * 4, 4));
        List<Finding> out = LeakAnalysis.analyse(spots, Dimension.OVERWORLD);
        assertEquals(2, out.size(), out.toString());
        assertTrue(out.get(0).reason().contains("furnace"));
        assertFalse(out.get(0).contains(19, 0, 12), "the geode is not part of the room");
        assertTrue(out.get(1).natural());
        assertTrue(out.get(1).contains(19, 0, 12));
    }

    @Test
    void theNetherDiscountsItsOwnLights() {
        List<Spot> spots = List.of(peak(0, 70, 0, 15));
        int over = LeakAnalysis.analyse(spots, Dimension.OVERWORLD).get(0).score();
        int nether = LeakAnalysis.analyse(spots, Dimension.NETHER).get(0).score();
        assertTrue(nether < over / 2);
    }

    @Test
    void farApartSpotsStaySeparate() {
        List<Spot> spots = List.of(peak(0, 0, 0, 14), peak(40, 0, 0, 14), peak(-3, -60, 0, 14));
        assertEquals(3, LeakAnalysis.analyse(spots, Dimension.OVERWORLD).size());
    }
}
