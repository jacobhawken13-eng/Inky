package dev.inky.client.schematic;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ShortTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class SchematicReaderTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static byte[] gzip(CompoundTag tag) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, out);
        return out.toByteArray();
    }

    @Test
    void readsOldMcEditSchematicsThroughTheFlatteningTable() throws Exception {
        // A 3x1x1 pre-1.13 schematic: grass block, spruce log (17:1), oak stairs facing west (53:1),
        // stored with numeric ids and data values the way MCEdit and old WorldEdit saved them.
        CompoundTag root = new CompoundTag();
        root.put("Width", ShortTag.valueOf((short) 3));
        root.put("Height", ShortTag.valueOf((short) 1));
        root.put("Length", ShortTag.valueOf((short) 1));
        root.putString("Materials", "Alpha");
        root.putByteArray("Blocks", new byte[] {2, 17, 53});
        root.putByteArray("Data", new byte[] {0, 1, 1});
        Schematic s = SchematicReader.read("old.schematic", gzip(root));
        assertEquals("MCEdit", s.format());
        assertEquals(Blocks.GRASS_BLOCK, s.get(0, 0, 0).getBlock());
        assertEquals(Blocks.SPRUCE_LOG, s.get(1, 0, 0).getBlock());
        assertEquals(Blocks.OAK_STAIRS, s.get(2, 0, 0).getBlock());
        assertEquals(Direction.WEST, s.get(2, 0, 0).getValue(StairBlock.FACING));
        assertTrue(s.unknownBlocks().isEmpty(), "unknown: " + s.unknownBlocks());
    }

    @Test
    void oldTallGrassComesOutAsTodaysShortGrass() throws Exception {
        // 31:1 was "tall grass" before 1.13, "grass" until 1.20.3, and "short_grass" now.
        CompoundTag root = new CompoundTag();
        root.put("Width", ShortTag.valueOf((short) 1));
        root.put("Height", ShortTag.valueOf((short) 1));
        root.put("Length", ShortTag.valueOf((short) 1));
        root.putByteArray("Blocks", new byte[] {31});
        root.putByteArray("Data", new byte[] {1});
        Schematic s = SchematicReader.read("grass.schematic", gzip(root));
        assertEquals(Blocks.SHORT_GRASS, s.get(0, 0, 0).getBlock());
    }

    @Test
    void readsSpongeWithRenamedBlocksUpgraded() throws Exception {
        // A Sponge v2 file from 1.14 (data version 1976) naming blocks that have been renamed since.
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 2);
        root.putInt("DataVersion", 1976);
        root.put("Width", ShortTag.valueOf((short) 2));
        root.put("Height", ShortTag.valueOf((short) 1));
        root.put("Length", ShortTag.valueOf((short) 1));
        CompoundTag palette = new CompoundTag();
        palette.put("minecraft:grass_path", IntTag.valueOf(0));
        palette.put("minecraft:oak_stairs[facing=north,half=top,shape=straight,waterlogged=false]", IntTag.valueOf(1));
        root.put("Palette", palette);
        root.putByteArray("BlockData", new byte[] {0, 1});
        Schematic s = SchematicReader.read("old.schem", gzip(root));
        assertEquals(Blocks.DIRT_PATH, s.get(0, 0, 0).getBlock());
        assertEquals(Direction.NORTH, s.get(1, 0, 0).getValue(StairBlock.FACING));
        assertEquals(net.minecraft.world.level.block.state.properties.Half.TOP, s.get(1, 0, 0).getValue(BlockStateProperties.HALF));
    }

    @Test
    void litematicaBitsRunOverLongBoundaries() {
        // Three bits per entry: entry 21 starts at bit 63 and runs into the next long.
        long[] packed = new long[2];
        int bits = 3;
        for (int i = 0; i < 40; i++) {
            long v = i % 8;
            long start = (long) i * bits;
            int word = (int) (start >> 6), bit = (int) (start & 63);
            packed[word] |= v << bit;
            if (bit + bits > 64) packed[word + 1] |= v >>> (64 - bit);
        }
        for (int i = 0; i < 40; i++) assertEquals(i % 8, SchematicReader.litematicaGet(packed, i, bits, 7), "entry " + i);
    }

    @Test
    void readsVanillaStructureFilesFromTheGame() throws Exception {
        try (var in = SchematicReaderTest.class.getResourceAsStream("/data/minecraft/structure/igloo/bottom.nbt")) {
            assertNotNull(in, "the game jar should be on the test classpath");
            Schematic s = SchematicReader.read("bottom.nbt", in.readAllBytes());
            assertEquals("Structure", s.format());
            assertTrue(s.solidCount() > 50, "igloo basement has blocks: " + s.solidCount());
            assertTrue(s.unknownBlocks().isEmpty(), "unknown: " + s.unknownBlocks());
        }
    }

    /**
     * Real downloads, when a folder of them is given with -Dinky.schematicSamples=path. They are
     * other people's builds, so they are not kept in the repository.
     */
    @Test
    void readsRealDownloads() throws Exception {
        String dir = System.getProperty("inky.schematicSamples");
        if (dir == null) return;
        try (Stream<Path> files = Files.list(Path.of(dir))) {
            for (Path file : files.filter(f -> SchematicReader.supported(f.getFileName().toString())).sorted().toList()) {
                Schematic s = SchematicReader.read(file);
                System.out.printf("[samples] %-28s %-11s %4dx%-4dx%-4d %8d blocks, %3d states, unknown %s%n",
                    file.getFileName(), s.format(), s.sizeX(), s.sizeY(), s.sizeZ(), s.solidCount(), s.palette().length, s.unknownBlocks());
                assertTrue(s.solidCount() > 0, file + " has no blocks");
            }
        }
    }
}
