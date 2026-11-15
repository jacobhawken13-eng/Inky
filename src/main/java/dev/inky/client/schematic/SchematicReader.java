package dev.inky.client.schematic;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.BlockStateData;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads every schematic format the big schematic sites hand out.
 *
 * <ul>
 *   <li><b>Sponge {@code .schem}</b>, versions 1, 2 and 3 (WorldEdit, FAWE, schemat.io). Blocks are a
 *       palette of state strings and a run of varints.</li>
 *   <li><b>Litematica {@code .litematic}</b>. One or more regions, each a palette and bits packed into
 *       longs across long boundaries.</li>
 *   <li><b>Vanilla {@code .nbt}</b> from structure blocks. A palette and a list of positioned blocks.</li>
 *   <li><b>MCEdit {@code .schematic}</b> from before 1.13, as most of Planet Minecraft's older builds
 *       are: numeric ids and data values, mapped to block states with the game's own flattening table
 *       ({@code BlockStateData}). A {@code .schematic} saved by newer WorldEdit is really Sponge
 *       inside, and is read as that.</li>
 *   <li><b>{@code .zip}</b> holding any of these, as sites often wrap downloads.</li>
 * </ul>
 * Blocks from an older version are brought up to date with the game's own data fixers, the same way
 * it upgrades old worlds, so renamed blocks (grass path, short grass) come out right.
 */
public final class SchematicReader {

    /** The data version the pre-1.13 flattening table produces its block states in. */
    private static final int FLATTENING_VERSION = 1451;

    private SchematicReader() {}

    public static boolean supported(String fileName) {
        String n = fileName.toLowerCase(Locale.ROOT);
        return n.endsWith(".schem") || n.endsWith(".schematic") || n.endsWith(".litematic") || n.endsWith(".nbt") || n.endsWith(".zip");
    }

    public static Schematic read(Path file) throws IOException {
        String name = file.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) return readZip(file);
        try (InputStream in = Files.newInputStream(file)) {
            return read(name, in.readAllBytes());
        }
    }

    /** The first schematic inside a zip. */
    private static Schematic readZip(Path file) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                // By hand: Path.of throws on names another system allows ("a: b?.schem").
                String entryName = entry.getName().replace('\\', '/');
                entryName = entryName.substring(entryName.lastIndexOf('/') + 1);
                if (entry.isDirectory() || entryName.toLowerCase(Locale.ROOT).endsWith(".zip") || !supported(entryName)) continue;
                return read(entryName, zip.readAllBytes());
            }
        }
        throw new IOException("No schematic inside " + file.getFileName());
    }

    public static Schematic read(String fileName, byte[] bytes) throws IOException {
        CompoundTag root = readNbt(bytes);
        String name = fileName.replaceFirst("\\.[^.]+$", "");
        // Tell the format by what is inside rather than the file name: sites rename freely.
        if (root.contains("Regions")) return litematic(name, root);
        if (root.contains("Schematic")) return sponge(name, root.getCompoundOrEmpty("Schematic"));
        if (root.contains("Palette") || root.contains("BlockData") || root.getIntOr("Version", 0) >= 1 && root.contains("Width")) {
            return sponge(name, root);
        }
        if (root.contains("Blocks") && root.contains("Data")) return mcedit(name, root);
        if (root.contains("palette") || root.contains("palettes")) return structure(name, root);
        throw new IOException("Not a schematic this can read: " + fileName);
    }

    /** Schematic files are gzipped NBT, but some tools save them plain. */
    private static CompoundTag readNbt(byte[] bytes) throws IOException {
        boolean gzip = bytes.length > 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B;
        if (gzip) return NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
        return NbtIo.read(new java.io.DataInputStream(new ByteArrayInputStream(bytes)), NbtAccounter.unlimitedHeap());
    }

    // -- Sponge (.schem) ----------------------------------------------------------------------------

    private static Schematic sponge(String name, CompoundTag tag) throws IOException {
        int version = tag.getIntOr("Version", 1);
        int width = unsigned(tag, "Width"), height = unsigned(tag, "Height"), length = unsigned(tag, "Length");
        int dataVersion = tag.getIntOr("DataVersion", 1976); // version 1 files predate the field: 1.14-era
        CompoundTag palette;
        byte[] data;
        if (version >= 3) {
            CompoundTag blocks = tag.getCompoundOrEmpty("Blocks");
            palette = blocks.getCompoundOrEmpty("Palette");
            data = blocks.getByteArray("Data").orElseThrow(() -> new IOException("No block data"));
        } else {
            palette = tag.getCompoundOrEmpty("Palette");
            data = tag.getByteArray("BlockData").orElseThrow(() -> new IOException("No block data"));
        }

        Schematic.Builder out = Schematic.builder(name, "Sponge v" + version, width, height, length);
        Map<Integer, BlockState> states = new HashMap<>();
        for (String key : palette.keySet()) {
            int id = palette.getIntOr(key, -1);
            if (id >= 0) states.put(id, fromString(key, dataVersion, out));
        }

        int index = 0, i = 0;
        while (i < data.length && index < width * height * length) {
            // Unsigned varint, seven bits at a time.
            int value = 0, shift = 0, b;
            do {
                b = data[i++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && i < data.length);
            int x = index % width, z = (index / width) % length, y = index / (width * length);
            out.set(x, y, z, states.getOrDefault(value, Blocks.AIR.defaultBlockState()));
            index++;
        }
        return out.build();
    }

    private static int unsigned(CompoundTag tag, String key) {
        Tag t = tag.get(key);
        int v = t instanceof NumericTag n ? n.intValue() : 0;
        return t instanceof net.minecraft.nbt.ShortTag ? v & 0xFFFF : v;
    }

    // -- Litematica (.litematic) --------------------------------------------------------------------

    private static Schematic litematic(String name, CompoundTag root) {
        int dataVersion = root.getIntOr("MinecraftDataVersion", 2586);
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        String title = root.getCompoundOrEmpty("Metadata").getStringOr("Name", name);

        // Each region sits at its own position; the schematic is the box around all of them.
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (String key : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(key);
            int[] min = regionMin(r), size = regionSize(r);
            minX = Math.min(minX, min[0]); minY = Math.min(minY, min[1]); minZ = Math.min(minZ, min[2]);
            maxX = Math.max(maxX, min[0] + size[0]); maxY = Math.max(maxY, min[1] + size[1]); maxZ = Math.max(maxZ, min[2] + size[2]);
        }
        if (minX == Integer.MAX_VALUE) return Schematic.builder(title, "Litematica", 1, 1, 1).build();

        Schematic.Builder out = Schematic.builder(title, "Litematica", maxX - minX, maxY - minY, maxZ - minZ);
        for (String key : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(key);
            int[] min = regionMin(r), size = regionSize(r);
            ListTag paletteTag = r.getListOrEmpty("BlockStatePalette");
            BlockState[] palette = new BlockState[paletteTag.size()];
            for (int i = 0; i < palette.length; i++) palette[i] = fromTag(paletteTag.getCompoundOrEmpty(i), dataVersion, out);
            long[] packed = r.getLongArray("BlockStates").orElse(new long[0]);
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.length - 1)));
            long mask = (1L << bits) - 1;
            int volume = size[0] * size[1] * size[2];
            for (int index = 0; index < volume; index++) {
                int id = (int) litematicaGet(packed, index, bits, mask);
                if (id <= 0 || id >= palette.length) continue;
                int x = index % size[0], z = (index / size[0]) % size[2], y = index / (size[0] * size[2]);
                out.set(min[0] - minX + x, min[1] - minY + y, min[2] - minZ + z, palette[id]);
            }
        }
        return out.build();
    }

    /** Entries are packed back to back, so one can run over from one long into the next. */
    static long litematicaGet(long[] array, int index, int bits, long mask) {
        long startOffset = (long) index * bits;
        int start = (int) (startOffset >> 6), end = (int) (((long) (index + 1) * bits - 1) >> 6);
        int startBit = (int) (startOffset & 0x3F);
        if (start >= array.length) return 0;
        if (start == end) return (array[start] >>> startBit) & mask;
        if (end >= array.length) return (array[start] >>> startBit) & mask;
        return ((array[start] >>> startBit) | (array[end] << (64 - startBit))) & mask;
    }

    private static int[] regionSize(CompoundTag r) {
        CompoundTag s = r.getCompoundOrEmpty("Size");
        return new int[] {Math.abs(s.getIntOr("x", 0)), Math.abs(s.getIntOr("y", 0)), Math.abs(s.getIntOr("z", 0))};
    }

    /** A negative size means the region grows the other way from its position. */
    private static int[] regionMin(CompoundTag r) {
        CompoundTag p = r.getCompoundOrEmpty("Position"), s = r.getCompoundOrEmpty("Size");
        int[] out = new int[3];
        String[] axes = {"x", "y", "z"};
        for (int i = 0; i < 3; i++) {
            int pos = p.getIntOr(axes[i], 0), size = s.getIntOr(axes[i], 0);
            out[i] = size < 0 ? pos + size + 1 : pos;
        }
        return out;
    }

    // -- Vanilla structure (.nbt) -------------------------------------------------------------------

    private static Schematic structure(String name, CompoundTag root) {
        int dataVersion = root.getIntOr("DataVersion", 1343);
        ListTag size = root.getListOrEmpty("size");
        int sx = size.getIntOr(0, 1), sy = size.getIntOr(1, 1), sz = size.getIntOr(2, 1);
        ListTag paletteTag = root.contains("palette") ? root.getListOrEmpty("palette")
            : root.getListOrEmpty("palettes").getListOrEmpty(0);
        Schematic.Builder out = Schematic.builder(name, "Structure", sx, sy, sz);
        BlockState[] palette = new BlockState[paletteTag.size()];
        for (int i = 0; i < palette.length; i++) palette[i] = fromTag(paletteTag.getCompoundOrEmpty(i), dataVersion, out);
        ListTag blocks = root.getListOrEmpty("blocks");
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag b = blocks.getCompoundOrEmpty(i);
            ListTag pos = b.getListOrEmpty("pos");
            int state = b.getIntOr("state", -1);
            if (state < 0 || state >= palette.length) continue;
            out.set(pos.getIntOr(0, 0), pos.getIntOr(1, 0), pos.getIntOr(2, 0), palette[state]);
        }
        return out.build();
    }

    // -- MCEdit (.schematic, before 1.13) -----------------------------------------------------------

    private static Schematic mcedit(String name, CompoundTag root) throws IOException {
        int width = unsigned(root, "Width"), height = unsigned(root, "Height"), length = unsigned(root, "Length");
        byte[] ids = root.getByteArray("Blocks").orElseThrow(() -> new IOException("No blocks"));
        byte[] data = root.getByteArray("Data").orElse(new byte[ids.length]);
        byte[] add = root.getByteArray("AddBlocks").orElse(null);
        Schematic.Builder out = Schematic.builder(name, "MCEdit", width, height, length);
        Map<Integer, BlockState> cache = new HashMap<>();
        for (int i = 0; i < ids.length && i < width * height * length; i++) {
            int id = ids[i] & 0xFF;
            if (add != null && (i >> 1) < add.length) {
                // Four high bits per block, two blocks to a byte: the even block in the low half.
                int nibble = (i & 1) == 0 ? add[i >> 1] & 0xF : (add[i >> 1] >> 4) & 0xF;
                id |= nibble << 8;
            }
            if (id == 0) continue;
            int key = id << 4 | (i < data.length ? data[i] & 0xF : 0);
            BlockState state = cache.computeIfAbsent(key, k -> legacy(k, out));
            int x = i % width, z = (i / width) % length, y = i / (width * length);
            out.set(x, y, z, state);
        }
        return out.build();
    }

    private static BlockState legacy(int idAndData, Schematic.Builder out) {
        Dynamic<?> flattened = BlockStateData.getTag(idAndData);
        Tag tag = flattened.convert(NbtOps.INSTANCE).getValue();
        if (!(tag instanceof CompoundTag compound)) return Blocks.AIR.defaultBlockState();
        return fromTag(compound, FLATTENING_VERSION, out);
    }

    // -- Block states -------------------------------------------------------------------------------

    /** "minecraft:oak_stairs[facing=east,half=bottom]" as a state tag, then read like any other. */
    private static BlockState fromString(String text, int dataVersion, Schematic.Builder out) {
        CompoundTag tag = new CompoundTag();
        int bracket = text.indexOf('[');
        String blockName = bracket < 0 ? text : text.substring(0, bracket);
        tag.putString("Name", blockName.contains(":") ? blockName : "minecraft:" + blockName);
        if (bracket >= 0 && text.endsWith("]")) {
            CompoundTag props = new CompoundTag();
            for (String pair : text.substring(bracket + 1, text.length() - 1).split(",")) {
                int eq = pair.indexOf('=');
                if (eq > 0) props.putString(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
            tag.put("Properties", props);
        }
        return fromTag(tag, dataVersion, out);
    }

    /** A {Name, Properties} tag, upgraded to this version of the game, as a block state. */
    private static BlockState fromTag(CompoundTag tag, int dataVersion, Schematic.Builder out) {
        CompoundTag upgraded = upgrade(tag, dataVersion);
        if (!known(upgraded)) {
            // Tools often stamp the current version on files that still use old names (a script
            // writing "chain" long after it became "iron_chain"): run the renames again from the start.
            CompoundTag retried = upgrade(tag, FLATTENING_VERSION);
            if (known(retried)) upgraded = retried;
        }
        if (!known(upgraded)) {
            out.unknown(upgraded.getStringOr("Name", "?"));
            return Blocks.AIR.defaultBlockState();
        }
        return NbtUtils.readBlockState(BuiltInRegistries.BLOCK, upgraded);
    }

    private static boolean known(CompoundTag tag) {
        Identifier id = Identifier.tryParse(tag.getStringOr("Name", ""));
        return id != null && BuiltInRegistries.BLOCK.containsKey(id);
    }

    private static CompoundTag upgrade(CompoundTag tag, int fromVersion) {
        int current = SharedConstants.getCurrentVersion().dataVersion().version();
        if (fromVersion >= current) return tag;
        try {
            Dynamic<Tag> fixed = DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<>(NbtOps.INSTANCE, tag), fromVersion, current);
            return fixed.getValue() instanceof CompoundTag c ? c : tag;
        } catch (RuntimeException e) {
            return tag; // an odd old tag: keep it as it was
        }
    }
}
