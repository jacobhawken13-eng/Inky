package dev.inky.client.core.map;

import dev.inky.client.InkyClient;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The explored map of one world and dimension: a colour per block column, in 512x512-block
 * regions. Each colour is a vanilla map colour packed with its shade (0 means not explored), so a
 * region is 256 KB in memory and far less on disk, where it is gzipped under
 * {@code config/inky-map/<world>/<dimension>/}.
 */
public final class MapStore {

    public static final int REGION_SHIFT = 9;
    public static final int REGION_SIZE = 1 << REGION_SHIFT;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Inky map saver");
        t.setDaemon(true);
        return t;
    });

    public static final class Region {
        public final int rx, rz;
        public final byte[] colors = new byte[REGION_SIZE * REGION_SIZE];
        /** Bumped on every change, so textures know when to refresh. Carried over when the region is reloaded. */
        public int version;
        boolean dirty;

        Region(int rx, int rz) {
            this.rx = rx;
            this.rz = rz;
        }
    }

    private final Path dir;

    /**
     * Each region's version, kept after the region is dropped from memory. A reloaded region used
     * to start again at 0, so a map tile made before you explored more of it could match and never
     * be redrawn; and tiles of regions not in memory were never checked at all.
     */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap versions = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    /** The region's current version, whether or not it is in memory; 0 for one never changed this session. */
    public int version(int rx, int rz) {
        return versions.get(key(rx, rz));
    }
    private final Long2ObjectOpenHashMap<Region> regions = new Long2ObjectOpenHashMap<>();

    /** Regions with a saved file, listed once so far-out views never probe the disk for nothing. */
    private final LongOpenHashSet onDisk = new LongOpenHashSet();

    /** Saved colours still being written, so a region reloaded meanwhile reads these rather than the old file. */
    private final java.util.concurrent.ConcurrentHashMap<Long, byte[]> pending = new java.util.concurrent.ConcurrentHashMap<>();

    public MapStore(String worldKey, String dimension) {
        this.dir = FabricLoader.getInstance().getConfigDir().resolve("inky-map")
            .resolve(safe(worldKey)).resolve(safe(dimension));
        if (Files.isDirectory(dir)) {
            try (var files = Files.list(dir)) {
                files.forEach(f -> {
                    String n = f.getFileName().toString();
                    if (!n.startsWith("r.") || !n.endsWith(".bin")) return;
                    String[] parts = n.substring(2, n.length() - 4).split("\\.");
                    if (parts.length != 2) return;
                    try {
                        onDisk.add(key(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
                    } catch (NumberFormatException ignored) {
                        // not one of ours
                    }
                });
            } catch (IOException e) {
                InkyClient.LOG.warn("Could not list map folder {}", dir, e);
            }
        }
    }

    /** True when anything is recorded for this region, in memory or on disk. */
    public boolean has(int rx, int rz) {
        long k = key(rx, rz);
        return regions.containsKey(k) || onDisk.contains(k);
    }

    /** True when the region's colours are in memory, so reading it costs nothing. */
    public boolean loaded(int rx, int rz) {
        return regions.containsKey(key(rx, rz));
    }

    /**
     * The region's colours for a far-out view: from memory when loaded, otherwise read from disk
     * without keeping them, so looking at a huge area does not fill memory.
     */
    public Region peek(int rx, int rz) {
        Region r = regions.get(key(rx, rz));
        if (r != null) return r;
        return onDisk.contains(key(rx, rz)) ? load(rx, rz) : null;
    }

    private static String safe(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    private static long key(int rx, int rz) {
        return ((long) rx << 32) | (rz & 0xFFFFFFFFL);
    }

    private Path file(int rx, int rz) {
        return dir.resolve("r." + rx + "." + rz + ".bin");
    }

    /** The region, loading it from disk if needed; null when nothing is recorded there and create is false. */
    public Region region(int rx, int rz, boolean create) {
        long k = key(rx, rz);
        Region r = regions.get(k);
        if (r != null) return r;
        if (onDisk.contains(k)) {
            r = load(rx, rz);
            if (r != null) {
                regions.put(k, r);
                return r;
            }
        }
        if (!create) return null;
        r = new Region(rx, rz);
        r.version = versions.get(k);
        regions.put(k, r);
        return r;
    }

    private Region load(int rx, int rz) {
        Region loaded = loadColours(rx, rz);
        if (loaded != null) loaded.version = versions.get(key(rx, rz));
        return loaded;
    }

    private Region loadColours(int rx, int rz) {
        byte[] waiting = pending.get(key(rx, rz));
        if (waiting != null) {
            Region r = new Region(rx, rz);
            System.arraycopy(waiting, 0, r.colors, 0, waiting.length);
            return r;
        }
        Path f = file(rx, rz);
        if (!Files.isRegularFile(f)) return null;
        try (InputStream in = new GZIPInputStream(Files.newInputStream(f))) {
            Region r = new Region(rx, rz);
            byte[] data = in.readNBytes(r.colors.length);
            System.arraycopy(data, 0, r.colors, 0, data.length);
            return r;
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not read map region {}", f, e);
            return null;
        }
    }

    /** Records a column's colour. Returns true when it changed. */
    public boolean set(int x, int z, byte packed) {
        Region r = region(x >> REGION_SHIFT, z >> REGION_SHIFT, true);
        int i = (x & (REGION_SIZE - 1)) + (z & (REGION_SIZE - 1)) * REGION_SIZE;
        if (r.colors[i] == packed) return false;
        r.colors[i] = packed;
        r.dirty = true;
        r.version++;
        versions.put(key(r.rx, r.rz), r.version);
        return true;
    }

    public byte get(int x, int z) {
        Region r = region(x >> REGION_SHIFT, z >> REGION_SHIFT, false);
        if (r == null) return 0;
        return r.colors[(x & (REGION_SIZE - 1)) + (z & (REGION_SIZE - 1)) * REGION_SIZE];
    }

    /** Writes every changed region on a background thread. */
    public void saveDirty() {
        List<Region> dirty = new ArrayList<>();
        for (Region r : regions.values()) if (r.dirty) dirty.add(r);
        for (Region r : dirty) {
            r.dirty = false;
            byte[] copy = r.colors.clone();
            Path f = file(r.rx, r.rz);
            long k = key(r.rx, r.rz);
            onDisk.add(k);
            pending.put(k, copy);
            IO.execute(() -> {
                write(f, copy);
                pending.remove(k, copy);
            });
        }
    }

    private static void write(Path f, byte[] data) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
                out.write(data);
            }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not save map region {}", f, e);
        }
    }

    /** Drops regions far from the given block position that have nothing left to save. */
    public void trim(int blockX, int blockZ, int keepRegions) {
        if (regions.size() <= keepRegions) return;
        int prx = blockX >> REGION_SHIFT, prz = blockZ >> REGION_SHIFT;
        regions.values().removeIf(r -> !r.dirty && Math.max(Math.abs(r.rx - prx), Math.abs(r.rz - prz)) > 4);
    }

    /** Number of region files on disk plus regions not saved yet; a rough "how much is explored". */
    public int regionCount() {
        return regions.size();
    }
}
