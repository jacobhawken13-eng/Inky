package dev.inky.client.module.modules.render;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.SafeFiles;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds stashes and bases while you explore.
 *
 * <p>Every chunk you load is looked at once (again when it loads again), nearest first, a couple a
 * tick. Each gets two scores:
 * <ul>
 *   <li><b>Stash</b>, from containers: a shulker box counts 3 (only players place them), an ender
 *       chest 2, a chest, trapped chest or barrel 1.</li>
 *   <li><b>Base</b>, from things players build and use: a beacon 5, an enchanting table 3, an anvil,
 *       brewing stand, shulker box or ender chest 2, a bed, furnace, crafting table, sign, banner,
 *       item frame or armour stand 1.</li>
 * </ul>
 * A find adds up the chunk and the eight around it, so a base spread over a few chunks still
 * counts. Villages come with beds and workstations, so a chunk with a village bell only counts the
 * signs no village has. When an area passes its threshold you are told, and it can be added as a
 * waypoint (so it is also on the World Map) and boxed in the world. Finds are kept per world, so
 * coming back to one does not announce it again.
 */
public class StashFinder extends Module {

    public static StashFinder INSTANCE;

    public final NumberSetting<Integer> stashScore = register(new NumberSetting<>("Stash Score",
        "Container score an area needs to count as a stash: shulker 3, ender chest 2, chest or barrel 1", 12, 3, 100));
    public final NumberSetting<Integer> baseScore = register(new NumberSetting<>("Base Score",
        "Score an area needs to count as a base: beacon 5, enchanting table 3, anvils and brewing stands 2, beds, furnaces, signs and the like 1", 12, 3, 100));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Say when a stash or base is found, and how far", true));
    public final BooleanSetting addWaypoints = register(new BooleanSetting("Add Waypoints",
        "Add each find as a waypoint, which also puts it on the World Map", true));
    public final BooleanSetting highlight = register(new BooleanSetting("Highlight", "Box each find in the world", true));
    public final ColorSetting stashColor = register(new ColorSetting("Stash Colour", "Box colour for stashes", 0xFFFFC23A));
    public final ColorSetting baseColor = register(new ColorSetting("Base Colour", "Box colour for bases", 0xFFB26BFF));

    public enum Kind { STASH, BASE }

    /** A find: what, where the counted blocks are, and its scores when last seen. */
    public record Find(Kind kind, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int stash, int base) {
        public BlockPos centre() {
            return new BlockPos((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
        }

        /**
         * Where to point you: the middle across, at the top of what was counted. An area can reach
         * far down (a chest in a cave under a base), so its middle height could be deep in the
         * rock below the base itself.
         */
        public BlockPos marker() {
            return new BlockPos((minX + maxX) / 2, maxY + 1, (minZ + maxZ) / 2);
        }

        /** True when the two are the same place seen twice: close across, whatever their heights. */
        boolean near(Find other) {
            long dx = (minX + maxX) / 2 - (other.minX + other.maxX) / 2, dz = (minZ + maxZ) / 2 - (other.minZ + other.maxZ) / 2;
            return dx * dx + dz * dz <= 48 * 48;
        }
    }

    /** One chunk's scores, and each counted block with its weight (positions as longs). */
    private record ChunkScore(int stash, int base, long[] positions, int[] weights) {}

    private static final int CHUNKS_PER_TICK = 2;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-stashes.json");

    private final Long2ObjectOpenHashMap<ChunkScore> scores = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet scanned = new LongOpenHashSet();
    private final Map<String, List<Find>> finds = new LinkedHashMap<>();
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private boolean loaded;
    private String areaKey = "";
    private int ticks;

    public StashFinder() {
        super("StashFinder", "Finds stashes and bases as you explore", Category.RENDER);
        INSTANCE = this;
        stashColor.visibleWhen(highlight::get);
        baseColor.visibleWhen(highlight::get);
    }

    @Override
    public void onWorldChanged() {
        scores.clear();
        scanned.clear();
        areaKey = "";
    }

    @Override
    protected void onSettingChanged() {
        scanned.clear(); // look again with the new thresholds
    }

    /** Finds in the current world and dimension. */
    public List<Find> current() {
        load();
        return finds.getOrDefault(WaypointManager.worldKey() + "|" + WaypointManager.dimension(), List.of());
    }

    // -- Scanning -----------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (!key.equals(areaKey)) {
            areaKey = key;
            scores.clear();
            scanned.clear();
        }
        ticks++;
        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        int radius = mc.options.renderDistance().get() + 1;
        int budget = CHUNKS_PER_TICK;
        outer:
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    long k = chunkKey(pcx + dx, pcz + dz);
                    if (scanned.contains(k)) continue;
                    if (scan(pcx + dx, pcz + dz)) {
                        scanned.add(k);
                        if (--budget == 0) break outer;
                    }
                }
            }
        }
        // Chunks that unloaded are looked at again when they come back, as they may have changed.
        if (ticks % 100 == 0) {
            scanned.removeIf(k -> mc.level.getChunkSource().getChunk((int) (k >> 32), (int) k, ChunkStatus.FULL, false) == null);
        }
    }

    /** Scores one loaded chunk and checks the area around it. Returns false when it is not loaded. */
    private boolean scan(int cx, int cz) {
        LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null || chunk.isEmpty()) return false;

        it.unimi.dsi.fastutil.longs.LongArrayList counted = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList weights = new it.unimi.dsi.fastutil.ints.IntArrayList();
        int stash = 0, base = 0, weak = 0;
        boolean village = false;
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            Block b = be.getBlockState().getBlock();
            int s = 0, strong = 0, soft = 0;
            if (b instanceof ShulkerBoxBlock) { s = 3; strong = 2; }
            else if (b == Blocks.ENDER_CHEST) { s = 2; strong = 2; }
            else if (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.BARREL) s = 1;
            else if (b == Blocks.BEACON) strong = 5;
            else if (b == Blocks.ENCHANTING_TABLE) strong = 3;
            else if (b == Blocks.BREWING_STAND) strong = 2;
            else if (b == Blocks.BELL) village = true;
            else if (b instanceof BedBlock || b instanceof SignBlock || b instanceof AbstractBannerBlock
                || b == Blocks.FURNACE || b == Blocks.BLAST_FURNACE || b == Blocks.SMOKER) soft = 1;
            if (s + strong + soft == 0) continue;
            stash += s;
            base += strong;
            weak += soft;
            counted.add(be.getBlockPos().asLong());
            weights.add(s + strong + soft);
        }
        // Anvils and crafting tables have no block entity: look for them in the sections that have any.
        LevelChunkSection[] sections = chunk.getSections();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(st -> isAnvil(st.getBlock()) || st.getBlock() == Blocks.CRAFTING_TABLE)) continue;
            int secY = chunk.getMinY() + si * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                Block b = section.getBlockState(x, y, z).getBlock();
                boolean anvil = isAnvil(b);
                if (!anvil && b != Blocks.CRAFTING_TABLE) continue;
                if (anvil) base += 2; else weak += 1;
                counted.add(BlockPos.asLong((cx << 4) + x, secY + y, (cz << 4) + z));
                weights.add(anvil ? 2 : 1);
            }
        }
        // Item frames and armour stands are entities.
        AABB area = new AABB(cx << 4, mc.level.getMinY(), cz << 4, (cx << 4) + 16, mc.level.getMaxY(), (cz << 4) + 16);
        for (var e : mc.level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, area,
                e -> e instanceof ItemFrame || e instanceof ArmorStand)) {
            weak += 1;
            counted.add(e.blockPosition().asLong());
            weights.add(1);
        }
        // A village has beds, furnaces and the like of its own: there only the strong signs count.
        if (!village) base += weak;

        long k = chunkKey(cx, cz);
        if (stash == 0 && base == 0) scores.remove(k);
        else scores.put(k, new ChunkScore(stash, base, counted.toLongArray(), weights.toIntArray()));
        checkArea(cx, cz);
        return true;
    }

    private static boolean isAnvil(Block b) {
        return b == Blocks.ANVIL || b == Blocks.CHIPPED_ANVIL || b == Blocks.DAMAGED_ANVIL;
    }

    private static void grow(int[] box, long p) {
        int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
        box[0] = Math.min(box[0], x); box[1] = Math.min(box[1], y); box[2] = Math.min(box[2], z);
        box[3] = Math.max(box[3], x); box[4] = Math.max(box[4], y); box[5] = Math.max(box[5], z);
    }

    /** Adds up the chunk and its neighbours, and records a find when the total passes a threshold. */
    private void checkArea(int cx, int cz) {
        int stash = 0, base = 0;
        it.unimi.dsi.fastutil.longs.LongArrayList positions = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList weights = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkScore c = scores.get(chunkKey(cx + dx, cz + dz));
                if (c == null) continue;
                stash += c.stash();
                base += c.base();
                positions.addElements(positions.size(), c.positions());
                weights.addElements(weights.size(), c.weights());
            }
        }
        Kind kind = stash >= stashScore.asInt() ? Kind.STASH : base >= baseScore.asInt() ? Kind.BASE : null;
        if (kind == null || positions.isEmpty()) return;
        int[] box = cluster(positions, weights);
        record(new Find(kind, box[0], box[1], box[2], box[3], box[4], box[5], stash, base));
    }

    /**
     * The box around the main group of what was counted. Everything still counts towards the
     * score, but a single chest in a cave far below a base no longer stretches the box down to it:
     * the box keeps to the blocks near the weighted middle (within 12 up or down, 24 across).
     */
    private static int[] cluster(it.unimi.dsi.fastutil.longs.LongArrayList positions, it.unimi.dsi.fastutil.ints.IntArrayList weights) {
        double total = 0, sx = 0, sz = 0;
        for (int i = 0; i < positions.size(); i++) {
            long p = positions.getLong(i);
            int w = weights.getInt(i);
            total += w;
            sx += (double) BlockPos.getX(p) * w;
            sz += (double) BlockPos.getZ(p) * w;
        }
        double mx = sx / total, mz = sz / total;
        // Weighted median height: one far-off block barely moves it, unlike an average.
        Integer[] order = new Integer[positions.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingInt(i -> BlockPos.getY(positions.getLong(i))));
        double half = total / 2, run = 0;
        int medianY = BlockPos.getY(positions.getLong(order[0]));
        for (int i : order) {
            run += weights.getInt(i);
            if (run >= half) { medianY = BlockPos.getY(positions.getLong(i)); break; }
        }
        int[] box = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE };
        for (int i = 0; i < positions.size(); i++) {
            long p = positions.getLong(i);
            double dx = BlockPos.getX(p) - mx, dz = BlockPos.getZ(p) - mz;
            if (Math.abs(BlockPos.getY(p) - medianY) <= 12 && dx * dx + dz * dz <= 24 * 24) grow(box, p);
        }
        if (box[0] == Integer.MAX_VALUE) for (int i = 0; i < positions.size(); i++) grow(box, positions.getLong(i));
        return box;
    }

    /** Keeps a find, merged into one already known nearby; says so the first time. */
    private void record(Find find) {
        load();
        List<Find> list = finds.computeIfAbsent(areaKey, k -> new ArrayList<>());
        for (int i = 0; i < list.size(); i++) {
            Find old = list.get(i);
            if (!old.near(find)) continue;
            // The same place seen again, perhaps more of it: keep the larger area and scores.
            Kind kind = old.kind() == Kind.STASH || find.kind() == Kind.STASH ? Kind.STASH : Kind.BASE;
            Find merged = new Find(kind,
                Math.min(old.minX(), find.minX()), Math.min(old.minY(), find.minY()), Math.min(old.minZ(), find.minZ()),
                Math.max(old.maxX(), find.maxX()), Math.max(old.maxY(), find.maxY()), Math.max(old.maxZ(), find.maxZ()),
                Math.max(old.stash(), find.stash()), Math.max(old.base(), find.base()));
            if (!merged.equals(old)) {
                list.set(i, merged);
                save();
            }
            return;
        }
        list.add(find);
        save();

        long same = list.stream().filter(f -> f.kind() == find.kind()).count();
        BlockPos c = find.marker();
        String name = (find.kind() == Kind.STASH ? "Stash " : "Base ") + same;
        int dist = (int) Math.round(Math.sqrt(mc.player.blockPosition().distSqr(c)));
        String what = find.kind() == Kind.STASH ? "container score " + find.stash() : "base score " + find.base();
        InkyClient.LOG.info("StashFinder: {} at {} {} {} ({}, {} m away)", name, c.getX(), c.getY(), c.getZ(), what, dist);
        if (notify.get()) {
            InkyClient.NOTIFICATIONS.push(name + " found at " + c.getX() + ", " + c.getZ() + " (" + dist + " m, " + what + ")", true);
        }
        if (addWaypoints.get()) WaypointManager.INSTANCE.add(name, c.getX(), c.getY(), c.getZ(), false);
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    // -- Drawing ------------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (!highlight.get() || mc.player == null || mc.level == null) return;
        List<Find> list = current();
        if (list.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        double far = (mc.options.renderDistance().get() + 2) * 16.0;
        List<AABB> stashes = new ArrayList<>(), bases = new ArrayList<>();
        for (Find f : list) {
            if (mc.player.blockPosition().distSqr(f.centre()) > far * far) continue;
            AABB box = new AABB(f.minX(), f.minY(), f.minZ(), f.maxX() + 1, f.maxY() + 1, f.maxZ() + 1)
                .inflate(0.5).move(-cam.x, -cam.y, -cam.z);
            (f.kind() == Kind.STASH ? stashes : bases).add(box);
        }
        draw(event, stashes, stashColor);
        draw(event, bases, baseColor);
    }

    private static void draw(RenderWorldEvent event, List<AABB> boxes, ColorSetting colour) {
        if (boxes.isEmpty()) return;
        float[] c = RenderUtil.rgba(colour.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }

    // -- Storage ------------------------------------------------------------------------------------

    private void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) return;
        try {
            JsonObject root = gson.fromJson(Files.readString(FILE), JsonObject.class);
            if (root == null) return;
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                List<Find> list = new ArrayList<>();
                for (JsonElement el : e.getValue().getAsJsonArray()) {
                    JsonObject o = el.getAsJsonObject();
                    list.add(new Find(Kind.valueOf(o.get("kind").getAsString().toUpperCase(Locale.ROOT)),
                        o.get("minX").getAsInt(), o.get("minY").getAsInt(), o.get("minZ").getAsInt(),
                        o.get("maxX").getAsInt(), o.get("maxY").getAsInt(), o.get("maxZ").getAsInt(),
                        o.get("stash").getAsInt(), o.get("base").getAsInt()));
                }
                finds.put(e.getKey(), list);
            }
        } catch (Exception e) {
            SafeFiles.keepBroken(FILE, e);
        }
    }

    private void save() {
        JsonObject root = new JsonObject();
        finds.forEach((key, list) -> {
            JsonArray arr = new JsonArray();
            for (Find f : list) {
                JsonObject o = new JsonObject();
                o.addProperty("kind", f.kind().name().toLowerCase(Locale.ROOT));
                o.addProperty("minX", f.minX()); o.addProperty("minY", f.minY()); o.addProperty("minZ", f.minZ());
                o.addProperty("maxX", f.maxX()); o.addProperty("maxY", f.maxY()); o.addProperty("maxZ", f.maxZ());
                o.addProperty("stash", f.stash());
                o.addProperty("base", f.base());
                arr.add(o);
            }
            root.add(key, arr);
        });
        try {
            SafeFiles.writeString(FILE, gson.toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save stash finds", e);
        }
    }
}
