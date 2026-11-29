package dev.inky.client.module.modules.render;

import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.MapStore;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * Records the ground of every chunk you load, like a map item that never runs out, and shows it
 * on a full-screen map (M by default). The map is kept for each server or world and dimension and
 * saved between sessions. In dimensions with a roof, such as the Nether, it maps the floor you are
 * walking on rather than the bedrock ceiling.
 */
public class WorldMap extends Module {

    public static WorldMap INSTANCE;

    public final BooleanSetting showPlayers = register(new BooleanSetting("Show Players",
        "Show other players you can see on the map", true));
    public final BooleanSetting showTrails = register(new BooleanSetting("Player Trails",
        "Draw the path each player took while you could see them", true));
    public final dev.inky.client.core.setting.NumberSetting<Integer> rememberMinutes = register(
        new dev.inky.client.core.setting.NumberSetting<>("Remember Players",
            "How long a player stays on the map after leaving your range, in minutes, at their last known spot", 30, 1, 240));
    public final BooleanSetting showWaypoints = register(new BooleanSetting("Show Waypoints",
        "Show your waypoints and deaths on the map", true));
    public final BooleanSetting showOres = register(new BooleanSetting("Show Ores",
        "Show the valuable blocks XRay has remembered (XRay's Ore Memory)", true));
    public final BooleanSetting showPortals = register(new BooleanSetting("Show Portals",
        "Show nether portals PortalPreview has remembered", true));
    public final BooleanSetting showBases = register(new BooleanSetting("Show Bases",
        "Show the places BaseFinder thinks are bases, with how sure it is", true));

    private static final int CHUNKS_PER_TICK = 6;

    private MapStore store;
    private String storeKey = "";
    private final LongOpenHashSet scanned = new LongOpenHashSet();
    private int ticks;

    public WorldMap() {
        super("World Map", "Remembers where you have explored; press M to open the map", Category.RENDER);
        INSTANCE = this;
        enable();
    }

    @Override
    protected void onDisable() {
        if (store != null) store.saveDirty();
    }

    @Override
    public void onWorldChanged() {
        if (store != null) store.saveDirty();
        store = null;
        storeKey = "";
        scanned.clear();
    }

    /** The map of the world and dimension you are in, or null outside a world. */
    public MapStore store() {
        if (mc.level == null) return null;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (store == null || !key.equals(storeKey)) {
            if (store != null) store.saveDirty();
            store = new MapStore(WaypointManager.worldKey(), WaypointManager.dimension());
            storeKey = key;
            dev.inky.client.ui.MapScreen.releaseTextures();
            scanned.clear();
        }
        return store;
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        MapStore map = store();
        ticks++;
        dev.inky.client.core.map.PlayerTracker.INSTANCE.tick(mc);
        dev.inky.client.core.map.OreMemory.INSTANCE.sync();

        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;

        // The chunks around you change as you build and dig; look at them again every two seconds.
        if (ticks % 40 == 0) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) scan(map, pcx + dx, pcz + dz);
        }

        // Everything else once each time it loads, nearest first.
        int radius = mc.options.renderDistance().get() + 1;
        int budget = CHUNKS_PER_TICK;
        outer:
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    long k = chunkKey(pcx + dx, pcz + dz);
                    if (scanned.contains(k)) continue;
                    if (scan(map, pcx + dx, pcz + dz)) {
                        scanned.add(k);
                        if (--budget == 0) break outer;
                    }
                }
            }
        }

        // Forget chunks that unloaded, so they are looked at again when they come back.
        if (ticks % 100 == 0) {
            scanned.removeIf(k -> mc.level.getChunkSource().getChunk((int) (k >> 32), (int) k, ChunkStatus.FULL, false) == null);
        }
        if (ticks % 600 == 0) {
            map.saveDirty();
            map.trim(mc.player.getBlockX(), mc.player.getBlockZ(), 64);
        }
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** Records one loaded chunk. Returns false when it is not loaded. */
    private boolean scan(MapStore map, int cx, int cz) {
        LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null || chunk.isEmpty()) return false;
        LevelChunk north = mc.level.getChunkSource().getChunk(cx, cz - 1, ChunkStatus.FULL, false);

        int baseX = cx << 4, baseZ = cz << 4;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] depth = new int[1];
        int[] prevRow = new int[16];
        for (int x = 0; x < 16; x++) {
            prevRow[x] = north != null && !north.isEmpty()
                ? columnTop(north, baseX + x, baseZ - 1, pos, depth, null)
                : Integer.MIN_VALUE;
        }
        MapColor[] color = new MapColor[1];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = baseX + x, wz = baseZ + z;
                int y = columnTop(chunk, wx, wz, pos, depth, color);
                if (color[0] == MapColor.NONE) {
                    prevRow[x] = Integer.MIN_VALUE;
                    continue;
                }
                MapColor.Brightness shade;
                int dither = (wx + wz) & 1;
                if (color[0] == MapColor.WATER) {
                    double d = depth[0] * 0.1 + dither * 0.2;
                    shade = d < 0.5 ? MapColor.Brightness.HIGH : d > 0.9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                } else if (prevRow[x] == Integer.MIN_VALUE) {
                    shade = MapColor.Brightness.NORMAL;
                } else {
                    // Slopes facing north are lit, like on a vanilla map.
                    double d = (y - prevRow[x]) * 0.8 + (dither - 0.5) * 0.4;
                    shade = d > 0.6 ? MapColor.Brightness.HIGH : d < -0.6 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                prevRow[x] = y;
                map.set(wx, wz, color[0].getPackedId(shade));
            }
        }
        return true;
    }

    /**
     * The top of a column: its height, with its map colour in {@code color[0]} (NONE when nothing
     * is found) and how deep any water on top is in {@code depth[0]}.
     */
    private int columnTop(LevelChunk chunk, int wx, int wz, BlockPos.MutableBlockPos pos, int[] depth, MapColor[] color) {
        int minY = mc.level.getMinY();
        depth[0] = 0;
        int y;
        BlockState state;
        if (mc.level.dimensionType().hasCeiling()) {
            // Start just above your head, get out of any rock, then drop to the floor.
            y = Math.min(mc.player.getBlockY() + 2, mc.level.getMaxY());
            pos.set(wx, y, wz);
            state = chunk.getBlockState(pos);
            int limit = 48;
            while (state.getMapColor(mc.level, pos) != MapColor.NONE && y > minY && limit-- > 0) {
                pos.setY(--y);
                state = chunk.getBlockState(pos);
            }
        } else {
            y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) + 1;
            pos.set(wx, y, wz);
            state = chunk.getBlockState(pos);
        }
        while (state.getMapColor(mc.level, pos) == MapColor.NONE && y > minY) {
            pos.setY(--y);
            state = chunk.getBlockState(pos);
        }
        if (y <= minY) {
            if (color != null) color[0] = MapColor.NONE;
            return y;
        }
        if (!state.getFluidState().isEmpty()) {
            BlockPos.MutableBlockPos below = pos.mutable();
            int by = y;
            BlockState b;
            do {
                below.setY(--by);
                b = chunk.getBlockState(below);
                depth[0]++;
            } while (by > minY && !b.getFluidState().isEmpty() && depth[0] < 32);
            if (!state.isFaceSturdy(mc.level, pos, Direction.UP)) state = state.getFluidState().createLegacyBlock();
        }
        if (color != null) color[0] = state.getMapColor(mc.level, pos);
        return y;
    }
}
