package dev.inky.client.schematic;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SchematicWriterTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Schematic sample() {
        // Big enough for palette ids past one varint byte and blocks in several sections.
        var b = Schematic.builder("sample", "test", 40, 20, 33);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
        var all = net.minecraft.core.registries.BuiltInRegistries.BLOCK.stream().limit(200).map(bl -> bl.defaultBlockState()).toList();
        for (int y = 0; y < 20; y++)
            for (int z = 0; z < 33; z++)
                for (int x = 0; x < 40; x++) {
                    if ((x + y + z) % 3 == 0) continue; // air between
                    b.set(x, y, z, y == 5 ? stairs : all.get((x * 7 + z * 3 + y) % all.size()));
                }
        return b.build();
    }

    @Test
    void savedSchematicReadsBackTheSame(@TempDir Path dir) throws Exception {
        Schematic s = sample();
        Path file = dir.resolve("out.schem");
        SchematicWriter.write(s, file);
        Schematic back = SchematicReader.read(file);
        assertEquals(s.sizeX(), back.sizeX());
        assertEquals(s.sizeY(), back.sizeY());
        assertEquals(s.sizeZ(), back.sizeZ());
        assertTrue(back.unknownBlocks().isEmpty(), "unknown: " + back.unknownBlocks());
        for (int y = 0; y < s.sizeY(); y++)
            for (int z = 0; z < s.sizeZ(); z++)
                for (int x = 0; x < s.sizeX(); x++) assertEquals(s.get(x, y, z), back.get(x, y, z), "at " + x + " " + y + " " + z);
        assertEquals(s.solidCount(), back.solidCount());
    }

    @Test
    void previewDrawsTheBuildAndTurns() {
        var b = Schematic.builder("tower", "test", 5, 12, 3);
        for (int y = 0; y < 12; y++) for (int z = 0; z < 3; z++) for (int x = 0; x < 5; x++) b.set(x, y, z, Blocks.STONE.defaultBlockState());
        SchematicPreview p = SchematicPreview.render(b.build(), 64, 8);
        assertEquals(8, p.ready());
        int filled = 0;
        for (int c : p.frame(0)) if ((c >>> 24) == 0xFF) filled++;
        assertTrue(filled > 64 * 64 / 10, "the tower should fill a good part of the picture, filled " + filled);
        assertFalse(java.util.Arrays.equals(p.frame(0), p.frame(1)), "frames should differ as it turns");
    }

    @Test
    void anUndoCanBeRedone() {
        BlockState stone = Blocks.STONE.defaultBlockState(), planks = Blocks.OAK_PLANKS.defaultBlockState();
        var paste = new UndoRecord("t", 0, 0, 0, 4, 1, 1);
        for (int x = 0; x < 4; x++) paste.note(x, 0, 0, stone, planks);
        // Undoing sends the record's plan; what it replaces (the planks) goes into the redo record.
        var redo = paste.blank();
        for (var box : paste.plan())
            for (int x = box.x0(); x <= box.x1(); x++) redo.note(x, 0, 0, planks, box.state());
        assertEquals(4, redo.changed());
        var boxes = redo.plan();
        assertEquals(1, boxes.size());
        assertEquals(planks, boxes.get(0).state());
    }
}
