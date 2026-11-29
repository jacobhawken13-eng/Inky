package dev.inky.client.module.modules.render;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DigSitesTest {

    private static void tunnel(DigSites d, int x0, int y, int z, int length, long t) {
        // The Donut watch sample: a tunnel four wide, dug block by block.
        for (int i = 0; i < length; i++) for (int w = 0; w < 4; w++) for (int h = 0; h < 3; h++) d.add(x0 + i, y + h, z + w, null, null, t);
    }

    @Test
    void aTunnelIsSomeoneDigging() {
        DigSites d = new DigSites();
        tunnel(d, -205488, 9, -108439, 30, 1000);
        List<DigSites.Site> s = d.sites(20);
        assertEquals(1, s.size(), "30 blocks across two columns is one site");
        assertEquals(DigSites.Kind.DIGGING, s.get(0).kind());
        assertEquals(360, s.get(0).dug());
        assertEquals(9, s.get(0).minY());
        assertEquals(11, s.get(0).maxY());
    }

    @Test
    void chestsAndSignsMakeItABase() {
        DigSites d = new DigSites();
        tunnel(d, 0, -45, 0, 6, 1000);
        d.add(2, -45, 1, "chest", BaseScoring.block("minecraft:chest"), 2000);
        d.add(3, -45, 1, "chest", BaseScoring.block("minecraft:chest"), 2000);
        d.add(4, -44, 1, "oak_sign", BaseScoring.block("minecraft:oak_sign"), 3000);
        d.blockEntity(4, -44, 1, "signs", 2.5, 3000); // the same sign's text: counted once
        DigSites.Site s = d.sites(20).get(0);
        assertEquals(DigSites.Kind.BASE, s.kind());
        assertTrue(s.score() >= 80, "score " + s.score());
        assertTrue(s.notableText().contains("chests ×2"), s.notableText());
        assertTrue(s.notableText().contains("signs") && !s.notableText().contains("signs ×"), s.notableText());
        assertEquals(3000, s.last());
    }

    @Test
    void placingLotsIsBuilding() {
        DigSites d = new DigSites();
        for (int i = 0; i < 40; i++) d.add(i % 8, -20, i / 8, "stone_bricks", BaseScoring.block("minecraft:stone_bricks"), 1000);
        assertEquals(DigSites.Kind.BUILDING, d.sites(20).get(0).kind());
    }

    @Test
    void farApartSitesAndTinyOnesAndForgetting() {
        DigSites d = new DigSites();
        tunnel(d, 0, -30, 0, 5, 1000);
        tunnel(d, 500, -30, 500, 5, 5000);
        d.add(1000, -30, 1000, null, null, 5000); // one block: noise
        assertEquals(2, d.sites(20).size());
        d.forget(6000, 2000);
        assertEquals(1, d.sites(20).size(), "the quiet one is forgotten");
        assertEquals(60, d.air(d.sites(20).get(0)).size());
    }

    @Test
    void structureBlocksAreNotABase() {
        DigSites d = new DigSites();
        tunnel(d, 0, -30, 0, 5, 1000);
        d.add(1, -30, 1, "bell", BaseScoring.block("minecraft:bell"), 1000);
        assertNotEquals(DigSites.Kind.BASE, d.sites(20).get(0).kind());
    }
}
