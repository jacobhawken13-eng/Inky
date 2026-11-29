package dev.inky.client.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DepthProbeTest {

    /** One band as a probe row: minY, average non-air per section, ores, buried, lit sections, mobs (81 sections). */
    private static DepthProbe.Band band(int minY, int avg, int ores, int buried, int lit, int mobs) {
        DepthProbe.Band b = new DepthProbe.Band();
        b.minY = minY;
        b.sections = 81;
        b.shownNonAir = b.serverNonAir = avg * 81;
        b.ores = ores;
        b.buriedOres = buried;
        b.blockLit = lit;
        b.mobs = mobs;
        return b;
    }

    @Test
    void readsTheDonutSmpReport() {
        // The probe taken on donutsmp.net at Y 63 on 2026-11-16, lowest band first.
        DepthProbe.Band[] bands = {
            band(-64, 4096, 0, 0, 0, 0), band(-48, 4096, 0, 0, 0, 0), band(-32, 4096, 0, 0, 0, 0),
            band(-16, 4066, 4, 0, 1, 0), band(0, 4047, 3, 2, 1, 0), band(16, 4076, 4, 0, 2, 0),
            band(32, 4095, 66, 4, 11, 0), band(48, 3841, 71, 6, 32, 12), band(64, 60, 0, 0, 25, 1),
            band(80, 1, 0, 0, 5, 0), band(96, 0, 0, 0, 2, 0), band(112, 0, 0, 0, 2, 0) };
        String all = String.join("\n", DepthProbe.verdict(bands, 63));
        assertTrue(all.contains("Y -64 to -17 arrives completely solid"), all);
        assertTrue(all.contains("buried ores are hidden"), all);
        assertTrue(all.contains("only ores touching air are shown"), all);
        assertTrue(all.contains("No mobs were sent below Y 48"), all);
        assertTrue(all.contains("Block light is real down to about Y -16"), all);
        assertFalse(all.contains("no sign of fake ores"), all);
        System.out.println(all);
    }

    @Test
    void findsTheBubbleAroundYou() {
        long[] sections = { 4, 32, 64, 96, 128 };
        long[] air = { 4 * 600, 32 * 400, 64 * 3, 96 * 2, 128 * 2 };
        String b = DepthProbe.bubble(air, sections);
        assertNotNull(b);
        assertTrue(b.contains("within 1 chunk"), b);
        long[] even = { 4 * 300, 32 * 310, 64 * 290, 96 * 305, 128 * 300 };
        assertNull(DepthProbe.bubble(even, sections), "a natural world has caves everywhere");
    }

    @Test
    void aNaturalWorldIsNotCalledFilled() {
        DepthProbe.Band[] bands = { band(-64, 3900, 120, 100, 20, 3), band(-48, 3800, 150, 120, 30, 5), band(48, 3000, 80, 60, 30, 10) };
        String all = String.join("\n", DepthProbe.verdict(bands, 63));
        assertFalse(all.contains("completely solid"), all);
        assertFalse(all.contains("buried ores are hidden"), all);
    }
}
