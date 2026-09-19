package dev.inky.client.core.map;

import dev.inky.client.InkyClient;
import dev.inky.client.core.WaypointManager;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Every valuable block XRay has ever seen, per world and dimension, kept after its chunk unloads
 * and saved between sessions. Blocks that turn out to be gone (mined, or never real) are dropped
 * the next time their chunk is looked at. Shown on the world map.
 */
public final class OreMemory {

    /** What was found. The order is the saved id, so only append. */
    public enum Ore {
        DIAMOND("Diamond", 0xFF33E6FF), EMERALD("Emerald", 0xFF2BE05A), GOLD("Gold", 0xFFFFD700),
        IRON("Iron", 0xFFD8C0A0), DEBRIS("Ancient Debris", 0xFFB06A48), COAL("Coal", 0xFF6A6A6A),
        COPPER("Copper", 0xFFE08040), REDSTONE("Redstone", 0xFFFF2828), LAPIS("Lapis", 0xFF2A55E0),
        QUARTZ("Quartz", 0xFFF0E8E0), CONTAINER("Chest", 0xFFFFD000), SPAWNER("Spawner", 0xFFC020C0),
        AMETHYST("Amethyst", 0xFFC080FF), SUSPICIOUS("Suspicious Block", 0xFFC8B070);

        public final String label;
        public final int color;

        Ore(String label, int color) {
            this.label = label;
            this.color = color;
        }

        /** Worth a vein label in the world; the rest are too common. */
        public boolean valuable() {
            return this == DIAMOND || this == EMERALD || this == DEBRIS || this == GOLD || this == SPAWNER || this == CONTAINER;
        }

        /** Rare enough to mark on the world map without burying it. */
        public boolean mapWorthy() {
            return this == DIAMOND || this == EMERALD || this == DEBRIS || this == SPAWNER;
        }
    }

    /** Touching blocks of one kind, summed up: what, how many, and where the middle is. */
    public record Vein(Ore ore, int count, int x, int y, int z) {}

    /** Veins per chunk, worked out when first asked for and forgotten when the chunk changes. */
    private final Long2ObjectOpenHashMap<List<Vein>> veins = new Long2ObjectOpenHashMap<>();

    public void forEachVein(Consumer<Vein> action) {
        for (var e : chunks.long2ObjectEntrySet()) {
            List<Vein> list = veins.get(e.getLongKey());
            if (list == null) {
                list = cluster(e.getValue());
                veins.put(e.getLongKey(), list);
            }
            for (Vein v : list) action.accept(v);
        }
    }

    private static List<Vein> cluster(Long2ByteOpenHashMap blocks) {
        List<Vein> out = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        Ore[] values = Ore.values();
        for (Long2ByteMap.Entry start : blocks.long2ByteEntrySet()) {
            if (!seen.add(start.getLongKey())) continue;
            byte type = start.getByteValue();
            queue.enqueue(start.getLongKey());
            int n = 0;
            long sx = 0, sy = 0, sz = 0;
            while (!queue.isEmpty()) {
                long p = queue.dequeueLong();
                n++;
                sx += BlockPos.getX(p);
                sy += BlockPos.getY(p);
                sz += BlockPos.getZ(p);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long q = BlockPos.offset(p, dx, dy, dz);
                    if (blocks.containsKey(q) && blocks.get(q) == type && seen.add(q)) queue.enqueue(q);
                }
            }
            out.add(new Vein(values[type], n, (int) Math.floorDiv(sx, n), (int) Math.floorDiv(sy, n), (int) Math.floorDiv(sz, n)));
        }
        return out;
    }

    public static Ore of(Block b) {
        if (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE) return Ore.DIAMOND;
        if (b == Blocks.EMERALD_ORE || b == Blocks.DEEPSLATE_EMERALD_ORE) return Ore.EMERALD;
        if (b == Blocks.GOLD_ORE || b == Blocks.DEEPSLATE_GOLD_ORE || b == Blocks.NETHER_GOLD_ORE) return Ore.GOLD;
        if (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE) return Ore.IRON;
        if (b == Blocks.ANCIENT_DEBRIS) return Ore.DEBRIS;
        if (b == Blocks.COAL_ORE || b == Blocks.DEEPSLATE_COAL_ORE) return Ore.COAL;
        if (b == Blocks.COPPER_ORE || b == Blocks.DEEPSLATE_COPPER_ORE) return Ore.COPPER;
        if (b == Blocks.REDSTONE_ORE || b == Blocks.DEEPSLATE_REDSTONE_ORE) return Ore.REDSTONE;
        if (b == Blocks.LAPIS_ORE || b == Blocks.DEEPSLATE_LAPIS_ORE) return Ore.LAPIS;
        if (b == Blocks.NETHER_QUARTZ_ORE) return Ore.QUARTZ;
        if (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.BARREL) return Ore.CONTAINER;
        if (b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT) return Ore.SPAWNER;
        if (b == Blocks.BUDDING_AMETHYST) return Ore.AMETHYST;
        if (b == Blocks.SUSPICIOUS_SAND || b == Blocks.SUSPICIOUS_GRAVEL) return Ore.SUSPICIOUS;
        return null;
    }

    public static final OreMemory INSTANCE = new OreMemory();

    private String key = "";
    private Path file;
    /** Remembered blocks, grouped by chunk column so one chunk can be replaced cheaply. */
    private final Long2ObjectOpenHashMap<Long2ByteOpenHashMap> chunks = new Long2ObjectOpenHashMap<>();
    private int count;
    private boolean dirty;

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** Only these are kept: the common ores would swamp the file and the map. */
    public static boolean remembered(Ore ore) {
        return ore.valuable() || ore == Ore.IRON || ore == Ore.AMETHYST || ore == Ore.SUSPICIOUS;
    }

    private OreMemory() {}

    /** Switches to the current world and dimension, loading what was saved for it. */
    public void sync() {
        String k = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (k.equals(key)) return;
        save();
        key = k;
        chunks.clear();
        veins.clear();
        count = 0;
        file = FabricLoader.getInstance().getConfigDir().resolve("inky-map")
            .resolve(safe(WaypointManager.worldKey())).resolve(safe(WaypointManager.dimension())).resolve("ores.bin");
        if (!Files.isRegularFile(file)) return;
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                long pos = in.readLong();
                byte type = in.readByte();
                if (type < 0 || type >= Ore.values().length) continue;
                chunks.computeIfAbsent(chunkKey(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4), c -> new Long2ByteOpenHashMap())
                    .put(pos, type);
                count++;
            }
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not read ore memory {}", file, e);
        }
        int dropped = dropFakeChunks();
        if (dropped > 0) InkyClient.LOG.info("Ore memory: forgot {} saved chunks full of fake ores", dropped);
    }

    private static String safe(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    /** Replaces what is remembered inside one chunk column with what was just found there. */
    public void replaceChunk(int cx, int cz, Long2ByteOpenHashMap found) {
        long k = chunkKey(cx, cz);
        veins.remove(k);
        Long2ByteOpenHashMap old = found.isEmpty() ? chunks.remove(k) : chunks.put(k, found);
        if (old != null) count -= old.size();
        count += found.size();
        if (old == null ? !found.isEmpty() : !old.equals(found)) dirty = true;
    }

    /**
     * Forgets every chunk whose remembered blocks can only be anti-xray fakes: more diamonds and
     * debris than vanilla ever buries in one chunk, or half a 16x16 layer of a single ore. They
     * get in when fakes are remembered before the server is caught faking them. Returns how many
     * chunks were dropped.
     */
    public int dropFakeChunks() {
        it.unimi.dsi.fastutil.longs.LongArrayList fake = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap perLayer = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        for (var e : chunks.long2ObjectEntrySet()) {
            int rare = 0, run = 0;
            perLayer.clear();
            for (Long2ByteMap.Entry b : e.getValue().long2ByteEntrySet()) {
                byte type = b.getByteValue();
                if (type == Ore.DIAMOND.ordinal() || type == Ore.DEBRIS.ordinal()) rare++;
                if (type == Ore.CONTAINER.ordinal() || type == Ore.SPAWNER.ordinal()) continue;
                run = Math.max(run, perLayer.addTo(((long) BlockPos.getY(b.getLongKey()) << 8) | type, 1) + 1);
            }
            if (rare > 100 || run >= 128) fake.add(e.getLongKey());
        }
        for (int i = 0; i < fake.size(); i++) {
            Long2ByteOpenHashMap old = chunks.remove(fake.getLong(i));
            veins.remove(fake.getLong(i));
            count -= old.size();
        }
        if (!fake.isEmpty()) dirty = true;
        return fake.size();
    }

    public void forEach(BiConsumer<Long, Ore> action) {
        Ore[] values = Ore.values();
        for (Long2ByteOpenHashMap chunk : chunks.values()) {
            for (Long2ByteMap.Entry e : chunk.long2ByteEntrySet()) action.accept(e.getLongKey(), values[e.getByteValue()]);
        }
    }

    public int size() {
        return count;
    }

    /** Forgets everything remembered for the current world and dimension. */
    public void clear() {
        chunks.clear();
        veins.clear();
        count = 0;
        dirty = true;
        save();
    }

    public void save() {
        if (!dirty || file == null) return;
        dirty = false;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("ores.bin.tmp");
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp)))) {
                out.writeInt(count);
                for (Long2ByteOpenHashMap chunk : chunks.values()) {
                    for (Long2ByteMap.Entry e : chunk.long2ByteEntrySet()) {
                        out.writeLong(e.getLongKey());
                        out.writeByte(e.getByteValue());
                    }
                }
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not save ore memory {}", file, e);
        }
    }
}
