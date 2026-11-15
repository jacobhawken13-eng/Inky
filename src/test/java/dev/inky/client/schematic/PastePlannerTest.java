package dev.inky.client.schematic;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PastePlannerTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Every pasted cell is in exactly one box, of the right block, and no box is too big. */
    private static void assertExact(Placement p, List<PastePlanner.Box> boxes, boolean air) {
        Map<Long, BlockState> covered = new HashMap<>();
        for (PastePlanner.Box b : boxes) {
            assertTrue(b.volume() <= PastePlanner.FILL_LIMIT, "box over the fill limit: " + b.volume());
            for (int y = b.y0(); y <= b.y1(); y++)
                for (int z = b.z0(); z <= b.z1(); z++)
                    for (int x = b.x0(); x <= b.x1(); x++) {
                        assertNull(covered.put(BlockPos.asLong(x, y, z), b.state()), "covered twice at " + x + " " + y + " " + z);
                    }
        }
        BlockPos o = p.origin();
        for (int y = 0; y < p.schematic().sizeY(); y++)
            for (int z = 0; z < p.placedSizeZ(); z++)
                for (int x = 0; x < p.placedSizeX(); x++) {
                    BlockPos w = o.offset(x, y, z);
                    BlockState want = p.stateAt(w);
                    BlockState got = covered.get(w.asLong());
                    if (want.isAir() && !air) assertNull(got, "air pasted at " + w);
                    else if (!StateMatch.technical(want)) assertEquals(want, got, "at " + w);
                }
    }

    @Test
    void solidBlocksBecomeAFewBigFills() {
        // A 40x20x40 stone block with an oak plank pillar through it: 32 000 blocks.
        var b = Schematic.builder("test", "test", 40, 20, 40);
        for (int y = 0; y < 20; y++)
            for (int z = 0; z < 40; z++)
                for (int x = 0; x < 40; x++)
                    b.set(x, y, z, x == 10 && z == 10 ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.STONE.defaultBlockState());
        Placement p = new Placement(b.build(), new BlockPos(100, 64, -50), Rotation.NONE, false);
        var boxes = PastePlanner.plan(p, false, null);
        assertExact(p, boxes, false);
        assertTrue(boxes.size() <= 12, "32 000 blocks should take a handful of fills, took " + boxes.size());
    }

    @Test
    void turnedAndMirroredPastesMatchThePlacement() {
        var b = Schematic.builder("stairs", "test", 5, 2, 3);
        b.set(0, 0, 0, Blocks.OAK_STAIRS.defaultBlockState());
        b.set(4, 1, 2, Blocks.GLASS.defaultBlockState());
        b.set(2, 0, 1, Blocks.STONE.defaultBlockState());
        Placement p = new Placement(b.build(), new BlockPos(0, 0, 0), Rotation.CLOCKWISE_90, true);
        assertExact(p, PastePlanner.plan(p, false, null), false);
        assertExact(p, PastePlanner.plan(p, true, null), true);
    }

    @Test
    void undoPutsBackExactlyWhatWasReplaced() {
        var rec = new UndoRecord("t", 10, 60, 10, 8, 4, 8);
        BlockState stone = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState(), glass = Blocks.GLASS.defaultBlockState();
        // A paste of oak planks over a row of stone and a row of air.
        for (int x = 10; x < 18; x++) {
            rec.note(x, 60, 10, stone, Blocks.OAK_PLANKS.defaultBlockState());
            rec.note(x, 61, 10, air, Blocks.OAK_PLANKS.defaultBlockState());
        }
        rec.note(12, 62, 12, glass, glass);                          // nothing changed: nothing to put back
        rec.note(10, 60, 10, Blocks.DIRT.defaultBlockState(), air);  // changed again: the first state stays
        rec.note(99, 60, 10, stone, air);                            // outside the region: ignored
        assertEquals(16, rec.changed());
        Map<Long, BlockState> back = new HashMap<>();
        for (var b : rec.plan())
            for (int y = b.y0(); y <= b.y1(); y++)
                for (int z = b.z0(); z <= b.z1(); z++)
                    for (int x = b.x0(); x <= b.x1(); x++) assertNull(back.put(BlockPos.asLong(x, y, z), b.state()));
        assertEquals(16, back.size(), "only what was noted is touched");
        for (int x = 10; x < 18; x++) {
            assertEquals(stone, back.get(BlockPos.asLong(x, 60, 10)));
            assertEquals(air, back.get(BlockPos.asLong(x, 61, 10)));
        }
        assertEquals(2, rec.plan().size(), "the two rows merge into one fill each");
    }

    /** Real downloads, when given with -Pinky.schematicSamples=path: how many commands each takes. */
    @Test
    void realDownloads() throws Exception {
        String dir = System.getProperty("inky.schematicSamples");
        if (dir == null) return;
        try (Stream<Path> files = Files.list(Path.of(dir))) {
            for (Path f : files.filter(x -> SchematicReader.supported(x.getFileName().toString())).sorted().toList()) {
                Schematic s = SchematicReader.read(f);
                if ((long) s.sizeX() * s.sizeY() * s.sizeZ() > 20_000_000L) continue; // the megabuild: too slow for a unit test
                Placement p = new Placement(s, BlockPos.ZERO, Rotation.NONE, false);
                long t = System.currentTimeMillis();
                var boxes = PastePlanner.plan(p, false, null);
                System.out.printf("[paste] %-28s %8d blocks -> %6d commands (%.1fx fewer), %d ms%n",
                    f.getFileName(), s.solidCount(), boxes.size(), s.solidCount() / (double) Math.max(1, boxes.size()), System.currentTimeMillis() - t);
                assertExact(p, boxes, false);
            }
        }
    }
}
