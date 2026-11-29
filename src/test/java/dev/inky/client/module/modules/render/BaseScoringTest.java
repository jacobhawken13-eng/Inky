package dev.inky.client.module.modules.render;

import dev.inky.client.module.modules.render.BaseScoring.Candidate;
import dev.inky.client.module.modules.render.BaseScoring.Category;
import dev.inky.client.module.modules.render.BaseScoring.Clue;
import dev.inky.client.module.modules.render.BaseScoring.Structure;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BaseScoringTest {

    private static List<Clue> smallBase(int x, int z) {
        List<Clue> c = new ArrayList<>();
        for (int i = 0; i < 6; i++) c.add(Clue.of(x + i, 64, z, Category.BLOCKS, "chests", 1));
        c.add(Clue.of(x + 2, 64, z + 3, Category.BLOCKS, "beds", 2));
        c.add(Clue.of(x + 3, 64, z + 3, Category.BLOCKS, "crafting table", 1));
        c.add(Clue.of(x + 4, 64, z + 3, Category.BLOCKS, "enchanting table", 4));
        c.add(Clue.of(x + 1, 65, z + 1, Category.ENTITIES, "item frames", 1));
        c.add(Clue.of(x + 5, 64, z + 6, Category.SOUNDS, "piston sounds", 2.5));
        return c;
    }

    @Test
    void aBaseIsOnePlaceAndConfident() {
        List<Candidate> out = BaseScoring.candidates(smallBase(1000, 2000));
        assertEquals(1, out.size());
        Candidate c = out.get(0);
        assertTrue(c.confidence() >= 70, "a base with storage, a bed, an enchanting table, frames and redstone: " + c);
        assertEquals(3, c.categories().size());
        assertEquals(Structure.NONE, c.structure());
        assertTrue(c.ay() == 64 || c.ay() == 65);
        assertTrue(c.summary().contains("chests ×6"), c.summary());
    }

    @Test
    void aVillageIsDiscountedAndNamed() {
        List<Clue> v = smallBase(0, 0);
        v.add(Clue.marker(4, 64, 4, Structure.VILLAGE));
        Candidate village = BaseScoring.candidates(v).get(0);
        Candidate base = BaseScoring.candidates(smallBase(0, 0)).get(0);
        assertEquals(Structure.VILLAGE, village.structure());
        assertTrue(village.confidence() < base.confidence() - 25);
    }

    @Test
    void manyOfOneKindHaveDiminishingReturns() {
        List<Clue> lots = new ArrayList<>();
        for (int i = 0; i < 100; i++) lots.add(Clue.of(i % 10, 64, i / 10, Category.BLOCKS, "chests", 1));
        Candidate c = BaseScoring.candidates(lots).get(0);
        assertTrue(c.score() < 20, "100 chests alone score " + c.score());
    }

    @Test
    void farApartPlacesStaySeparateAndSortByScore() {
        List<Clue> all = new ArrayList<>(smallBase(0, 0));
        all.add(Clue.of(500, 70, 500, Category.ENTITIES, "item frames", 1));
        List<Candidate> out = BaseScoring.candidates(all);
        assertEquals(2, out.size());
        assertTrue(out.get(0).score() > out.get(1).score());
    }

    @Test
    void aFarChestDoesNotStretchTheBox() {
        List<Clue> c = smallBase(0, 0);
        c.add(Clue.of(3, 10, 3, Category.BLOCKS, "chests", 1));
        Candidate cand = BaseScoring.candidates(c).get(0);
        assertTrue(cand.minY() >= 48, "box bottom " + cand.minY());
    }

    @Test
    void soundsAndEventsHaveMeanings() {
        assertEquals("piston sounds", BaseScoring.sound("minecraft:block.piston.extend").kind());
        assertEquals("doors used", BaseScoring.sound("minecraft:block.wooden_door.open").kind());
        assertEquals("doors used", BaseScoring.sound("minecraft:block.iron_trapdoor.close").kind());
        assertEquals("containers opened", BaseScoring.sound("minecraft:block.chest.open").kind());
        assertEquals("mob deaths", BaseScoring.sound("minecraft:entity.zombie.death").kind());
        assertEquals("beacon hum", BaseScoring.sound("minecraft:block.beacon.ambient").kind());
        assertNull(BaseScoring.sound("minecraft:ambient.cave"));
        assertNull(BaseScoring.sound("minecraft:entity.zombie.ambient"));
        assertEquals("anvil used", BaseScoring.levelEvent(1030).kind());
        assertEquals("blocks broken", BaseScoring.levelEvent(2001).kind());
        assertNull(BaseScoring.levelEvent(2003));
    }

    @Test
    void blocksAreClassified() {
        assertEquals("beacon", BaseScoring.block("minecraft:beacon").kind());
        assertEquals("shulker boxes", BaseScoring.block("minecraft:purple_shulker_box").kind());
        assertEquals("beds", BaseScoring.block("minecraft:red_bed").kind());
        assertEquals("signs", BaseScoring.block("minecraft:oak_wall_hanging_sign").kind());
        assertEquals("anvils", BaseScoring.block("minecraft:chipped_anvil").kind());
        assertEquals(Structure.VILLAGE, BaseScoring.block("minecraft:bell").structure());
        assertEquals(Structure.DUNGEON, BaseScoring.block("minecraft:spawner").structure());
        assertEquals(Structure.TRIAL, BaseScoring.block("minecraft:vault").structure());
        assertNull(BaseScoring.block("minecraft:stone"));
        assertNull(BaseScoring.block("minecraft:oak_log"));
        assertNull(BaseScoring.block("minecraft:mossy_cobblestone"));
        assertTrue(BaseScoring.block("minecraft:beacon").weight() > BaseScoring.block("minecraft:crafting_table").weight());
    }

    @Test
    void confidenceIsMonotonic() {
        assertTrue(BaseScoring.confidence(5) < BaseScoring.confidence(10));
        assertTrue(BaseScoring.confidence(30) > 85);
        assertEquals(0, BaseScoring.confidence(0));
    }
}
