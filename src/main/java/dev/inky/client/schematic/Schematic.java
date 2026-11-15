package dev.inky.client.schematic;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * A structure read from a schematic file: a box of block states, whatever format it came from.
 *
 * <p>Blocks are kept in 16x16x16 sections that are only made once something is put in them, each a
 * run of palette indices, so a build that is mostly air (a tower, a floating island, a world
 * download) costs memory for its blocks rather than for its whole box.
 */
public final class Schematic {

    private static final int SECTION = 16, SECTION_VOLUME = SECTION * SECTION * SECTION;

    private final String name;
    private final String format;
    private final int sizeX, sizeY, sizeZ;
    private final int sectionsX, sectionsY, sectionsZ;
    private final BlockState[] palette;
    /** One per section, x fastest then z then y; null where the section is all air. */
    private final short[][] sections;
    private final int solidCount;
    /** Blocks the file named but this version of the game does not have. */
    private final List<String> unknown;

    private Schematic(Builder b) {
        this.name = b.name;
        this.format = b.format;
        this.sizeX = b.sizeX;
        this.sizeY = b.sizeY;
        this.sizeZ = b.sizeZ;
        this.sectionsX = b.sectionsX;
        this.sectionsY = b.sectionsY;
        this.sectionsZ = b.sectionsZ;
        this.palette = b.palette.toArray(new BlockState[0]);
        this.sections = b.sections;
        this.unknown = List.copyOf(b.unknown);
        int solid = 0;
        for (short[] section : sections) {
            if (section == null) continue;
            for (short id : section) if (!palette[id].isAir()) solid++;
        }
        this.solidCount = solid;
    }

    public String name() { return name; }
    public String format() { return format; }
    public int sizeX() { return sizeX; }
    public int sizeY() { return sizeY; }
    public int sizeZ() { return sizeZ; }
    public List<String> unknownBlocks() { return unknown; }
    public BlockState[] palette() { return palette; }

    /** How many blocks are not air. */
    public int solidCount() { return solidCount; }

    /** The palette index at this spot in the schematic's own coordinates: 0 is air. */
    public int paletteIndex(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) return 0;
        short[] section = sections[sectionIndex(x >> 4, y >> 4, z >> 4, sectionsX, sectionsZ)];
        return section == null ? 0 : section[inSection(x & 15, y & 15, z & 15)];
    }

    /** The block at this spot in the schematic's own coordinates. */
    public BlockState get(int x, int y, int z) {
        return palette[paletteIndex(x, y, z)];
    }

    /** True when this 16x16x16 section holds anything, so a scan can skip empty ones. */
    public boolean sectionHasBlocks(int sx, int sy, int sz) {
        if (sx < 0 || sy < 0 || sz < 0 || sx >= sectionsX || sy >= sectionsY || sz >= sectionsZ) return false;
        return sections[sectionIndex(sx, sy, sz, sectionsX, sectionsZ)] != null;
    }

    private static int sectionIndex(int sx, int sy, int sz, int sectionsX, int sectionsZ) {
        return (sy * sectionsZ + sz) * sectionsX + sx;
    }

    private static int inSection(int x, int y, int z) {
        return (y * SECTION + z) * SECTION + x;
    }

    /** A new builder for a box of this size, all air. */
    public static Builder builder(String name, String format, int sizeX, int sizeY, int sizeZ) {
        return new Builder(name, format, sizeX, sizeY, sizeZ);
    }

    /** Collects blocks one at a time and interns their states into a palette. */
    public static final class Builder {
        private final String name, format;
        private final int sizeX, sizeY, sizeZ, sectionsX, sectionsY, sectionsZ;
        private final short[][] sections;
        private final java.util.List<BlockState> palette = new java.util.ArrayList<>();
        private final java.util.Map<BlockState, Integer> ids = new java.util.HashMap<>();
        private final java.util.List<String> unknown = new java.util.ArrayList<>();

        private Builder(String name, String format, int sizeX, int sizeY, int sizeZ) {
            if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) throw new IllegalArgumentException("Empty schematic: " + sizeX + "x" + sizeY + "x" + sizeZ);
            if (sizeX > 16384 || sizeY > 4096 || sizeZ > 16384) throw new IllegalArgumentException("Schematic is too big: " + sizeX + "x" + sizeY + "x" + sizeZ);
            this.name = name;
            this.format = format;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.sectionsX = (sizeX + 15) >> 4;
            this.sectionsY = (sizeY + 15) >> 4;
            this.sectionsZ = (sizeZ + 15) >> 4;
            this.sections = new short[sectionsX * sectionsY * sectionsZ][];
            idOf(Blocks.AIR.defaultBlockState()); // palette 0 is always air
        }

        public int idOf(BlockState state) {
            return ids.computeIfAbsent(state, s -> {
                if (palette.size() >= Short.MAX_VALUE) throw new IllegalArgumentException("Too many different blocks");
                palette.add(s);
                return palette.size() - 1;
            });
        }

        public void set(int x, int y, int z, BlockState state) {
            if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) return;
            int id = idOf(state);
            int s = sectionIndex(x >> 4, y >> 4, z >> 4, sectionsX, sectionsZ);
            if (sections[s] == null) {
                if (id == 0) return; // air into an empty section changes nothing
                sections[s] = new short[SECTION_VOLUME];
            }
            sections[s][inSection(x & 15, y & 15, z & 15)] = (short) id;
        }

        public void unknown(String blockName) {
            if (!unknown.contains(blockName)) unknown.add(blockName);
        }

        public Schematic build() {
            return new Schematic(this);
        }
    }
}
