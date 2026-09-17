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
        /** Bumped on every change, so textures know when to refresh. */
        public int version;
        boolean dirty;

        Region(int rx, int rz) {
            this.rx = rx;
            this.rz = rz;
        }
    }

    private final Path dir;
    private final Long2ObjectOpenHashMap<Region> regions = new Long2ObjectOpenHashMap<>();
    /** Regions known to have no file and nothing recorded yet. */
    private final LongOpenHashSet absent = new LongOpenHashSet();

    public MapStore(String worldKey, String dimension) {
        this.dir = FabricLoader.getInstance().getConfigDir().resolve("inky-map")
            .resolve(safe(worldKey)).resolve(safe(dimension));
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
        if (!absent.contains(k)) {
            r = load(rx, rz);
            if (r != null) {
                regions.put(k, r);
                return r;
            }
            absent.add(k);
        }
        if (!create) return null;
        absent.remove(k);
        r = new Region(rx, rz);
        regions.put(k, r);
        return r;
    }

    private Region load(int rx, int rz) {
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
            IO.execute(() -> write(f, copy));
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
