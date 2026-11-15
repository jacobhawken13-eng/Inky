package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.GammaOverride;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.OreMemory;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.WorldToScreen;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reveals valuable blocks by hiding everything else from the chunk mesh, and outlines each
 * revealed block in a colour you choose. Each colour is shown in the settings only while its
 * block group is enabled.
 */
public class XRay extends Module {

    public static XRay INSTANCE;

    public final BooleanSetting diamonds   = register(mesh(new BooleanSetting("Diamonds", "Diamond ore", true)));
    public final BooleanSetting emeralds   = register(mesh(new BooleanSetting("Emeralds", "Emerald ore", true)));
    public final BooleanSetting gold       = register(mesh(new BooleanSetting("Gold", "Gold and nether gold ore", true)));
    public final BooleanSetting iron       = register(mesh(new BooleanSetting("Iron", "Iron ore", true)));
    public final BooleanSetting ancient    = register(mesh(new BooleanSetting("Ancient Debris", "Ancient debris", true)));
    public final BooleanSetting common     = register(mesh(new BooleanSetting("Common Ores", "Coal, copper, redstone, lapis, quartz", true)));
    public final BooleanSetting chests     = register(mesh(new BooleanSetting("Containers", "Chests, barrels, ender chests", true)));
    public final BooleanSetting spawners   = register(mesh(new BooleanSetting("Spawners", "Spawners, trial spawners, vaults", true)));
    public final BooleanSetting amethyst   = register(mesh(new BooleanSetting("Amethyst", "Budding amethyst and clusters", false)));
    public final BooleanSetting suspicious = register(mesh(new BooleanSetting("Suspicious", "Suspicious sand and gravel", false)));
    public final BooleanSetting lava       = register(mesh(new BooleanSetting("Lava", "Lava", false)));
    public final BooleanSetting glowstone  = register(mesh(new BooleanSetting("Glowstone", "Glowstone", false)));
    public final BooleanSetting exposedOnly = register(mesh(new BooleanSetting("Exposed Only",
        "Only blocks touching air, plus the ones the server reveals as you dig next to them", false)));

    public enum AntiXray { AUTO, OFF }

    public final EnumSetting<AntiXray> antiXray = register(new EnumSetting<>("Anti-XRay Check",
        "Auto: spot servers that fake or hide ores (Paper anti-xray, any engine mode) and then only show the real ones: "
            + "ores touching air, and ores the server reveals as you dig next to them",
        AntiXray.AUTO));
    public final BooleanSetting oreMemory = register(new BooleanSetting("Ore Memory",
        "Remember valuable blocks in every chunk you load, even after you leave, and show them on the World Map", true));
    public final BooleanSetting veinLabels = register(new BooleanSetting("Vein Labels",
        "One label per vein of valuable ore: what it is, how many, how far", true));
    public final BooleanSetting labelCommon = register(new BooleanSetting("Label Common Ores",
        "Label iron, copper, coal, redstone, lapis, quartz, amethyst and the rest too. Rare ores still get their labels first", true));

    public final BooleanSetting fullbright = register(new BooleanSetting("Fullbright", "Max brightness while active", true));
    public final BooleanSetting outline    = register(new BooleanSetting("Outline", "Outline each vein in its colour: its outer edges, fading with distance", true));
    public final NumberSetting<Integer> outlineRange = register(new NumberSetting<>("Outline Range", "Outline scan radius", 32, 8, 96));

    public final ColorSetting diamondColor    = colour("Diamond Colour", 0xFF33E6FF, diamonds);
    public final ColorSetting emeraldColor    = colour("Emerald Colour", 0xFF2BE05A, emeralds);
    public final ColorSetting goldColor       = colour("Gold Colour", 0xFFFFD700, gold);
    public final ColorSetting ironColor       = colour("Iron Colour", 0xFFD8C0A0, iron);
    public final ColorSetting ancientColor    = colour("Debris Colour", 0xFF8B5A3C, ancient);
    public final ColorSetting coalColor       = colour("Coal Colour", 0xFF6A6A6A, common);
    public final ColorSetting copperColor     = colour("Copper Colour", 0xFFE08040, common);
    public final ColorSetting redstoneColor   = colour("Redstone Colour", 0xFFFF2828, common);
    public final ColorSetting lapisColor      = colour("Lapis Colour", 0xFF2A55E0, common);
    public final ColorSetting quartzColor     = colour("Quartz Colour", 0xFFF0E8E0, common);
    public final ColorSetting containerColor  = colour("Container Colour", 0xFFFFD000, chests);
    public final ColorSetting spawnerColor    = colour("Spawner Colour", 0xFFC020C0, spawners);
    public final ColorSetting amethystColor   = colour("Amethyst Colour", 0xFFC080FF, amethyst);
    public final ColorSetting suspiciousColor = colour("Suspicious Colour", 0xFFC8B070, suspicious);
    public final ColorSetting lavaColor       = colour("Lava Colour", 0xFFFF5000, lava);
    public final ColorSetting glowstoneColor  = colour("Glowstone Colour", 0xFFFFE060, glowstone);

    private static final Set<Block> ALWAYS_VISIBLE = Set.of(Blocks.BEDROCK, Blocks.OBSIDIAN);

    private final List<BlockPos> outlineCache = new ArrayList<>();
    private long lastScan;
    private boolean gammaClaimed;

    public XRay() {
        super("XRay", "Reveals and outlines ores through walls", Category.RENDER);
        INSTANCE = this;
    }

    private <T extends BooleanSetting> T mesh(T setting) {
        setting.onChanged(() -> { if (isEnabled()) { reload(); lastScan = 0; } });
        return setting;
    }

    private ColorSetting colour(String name, int argb, BooleanSetting group) {
        ColorSetting c = register(new ColorSetting(name, "Outline colour", argb));
        c.visibleWhen(() -> group.get() && outline.get());
        return c;
    }

    @Override protected void onEnable()  { applyBrightness(); reload(); }

    @Override
    protected void onDisable() {
        confirmed.clear();
        releaseBrightness();
        reload();
        outlineCache.clear();
        veins = List.of();
        OreMemory.INSTANCE.save();
    }

    @Override
    public void onWorldChanged() {
        outlineCache.clear();
        lastScan = 0;
        scannedChunks.clear();
        confirmed.clear();
        verdictLevel = null;
        OreMemory.INSTANCE.save();
    }

    // -- Chunk scan: ore memory and the anti-xray check -----------------------------------

    /** What the server's anti-xray is doing, as far as we can tell. */
    public enum Verdict { UNKNOWN, NONE, FAKE_ORES, HIDDEN_ORES }

    private static final int VERDICT_CHUNKS = 12;
    private static final int CHUNKS_PER_TICK = 2;

    /**
     * One chunk is enough to catch fake ores. Vanilla buries a few dozen diamonds and debris in a
     * chunk at most, and never fills half of a 16x16 layer with one ore; engine mode 2 buries
     * thousands of random ores, and engine mode 3 fills whole layers with a single one.
     */
    private static final int FAKE_RARE_PER_CHUNK = 100;
    private static final int FAKE_LAYER_RUN = 128;

    private final LongOpenHashSet scannedChunks = new LongOpenHashSet();
    private String verdictKey = "";
    /**
     * The level the verdict belongs to. A server network (a lobby, then survival) keeps the same
     * address and dimension name while switching backend servers, and only one of them may run
     * anti-xray, so the check starts over whenever the level itself is replaced.
     */
    private Object verdictLevel;

    /**
     * Ores the server sent in a block update rather than with the chunk. Paper's anti-xray sends
     * the real blocks around any block that changes, so these are real even when buried; they
     * stay visible under Exposed Only. Read by the chunk mesher on worker threads.
     */
    private final Set<Long> confirmed = ConcurrentHashMap.newKeySet();
    private Verdict verdict = Verdict.UNKNOWN;
    private int sampleChunks, hiddenRare, hiddenAny, exposedAny;
    private int scanTicks;

    public Verdict verdict() { return verdict; }

    /** Chunks scanned, and the most buried diamond/debris and single-ore layer run seen in one; for tests. */
    public int debugChunks, debugMaxRare, debugMaxRun;

    /** Starts the anti-xray check over; used by the server test. */
    public void debugResetVerdict() {
        setVerdict(Verdict.UNKNOWN, false);
        sampleChunks = hiddenRare = hiddenAny = exposedAny = 0;
        scannedChunks.clear();
        confirmed.clear();
    }

    /**
     * Engine mode 3 gives every hidden block in a 16x16 layer of a section the same fake block, so
     * a fake covers most of its layer. Vanilla never puts this many of one ore in one layer.
     */
    public static final int FAKE_LAYER_MIN = 48;

    /**
     * Fewer fakes still give a layer away when they outnumber its rock: anti-xray replaced all the
     * buried stone, while in real ground rock always outnumbers any one ore by far.
     */
    public static final int FAKE_LAYER_PART = 12;

    private static final Block[] ROCK = {
        Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE,
        Blocks.DIRT, Blocks.GRAVEL, Blocks.NETHERRACK, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.END_STONE
    };

    /**
     * Air counts as real when it joins at least this many air blocks. Servers that also fake air
     * scatter single air blocks through the rock (engine mode 2), which would make every fake ore
     * beside one look exposed; real caves and the open sky are far bigger.
     */
    public static final int REAL_AIR_MIN = 8;

    /** Blocks anti-xray lays down as fakes; only these can be judged by their layer. */
    public static boolean layerFakeable(Block b) {
        return OreMemory.of(b) != null || b == Blocks.OBSIDIAN || b == Blocks.ENDER_CHEST || b == Blocks.MOSSY_COBBLESTONE;
    }

    /**
     * Tells real blocks from anti-xray fakes by the blocks around them. Keeps caches, so make one
     * per chunk rebuild or scan and use it on one thread only.
     */
    public static final class FakeFilter {
        private final java.util.function.Function<BlockPos, net.minecraft.world.level.block.state.BlockState> level;
        private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<Block>> layers =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        private final it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap air = new it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap();
        private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

        /** @param level reads the real block states */
        public FakeFilter(java.util.function.Function<BlockPos, net.minecraft.world.level.block.state.BlockState> level) {
            this.level = level;
        }

        /**
         * Real as far as the blocks can tell: not one of a layer of fakes, and touching real air.
         * Blocks the server revealed are real regardless; the caller checks those.
         */
        public boolean looksReal(BlockPos pos, Block block) {
            return !(layerFakeable(block) && inFakeLayer(pos, block)) && touchesRealAir(pos);
        }

        /**
         * One of at least {@link #FAKE_LAYER_MIN} of the same block in its 16x16 section layer: a
         * layer of engine mode 3 fakes. What such a fake touches proves nothing, as servers that
         * also fake air lay whole layers of it between the ore sheets.
         */
        public boolean inFakeLayer(BlockPos pos, Block block) {
            int sx = pos.getX() & ~15, sz = pos.getZ() & ~15, y = pos.getY();
            long key = BlockPos.asLong(sx, y, sz);
            var counts = layers.get(key);
            if (counts == null) {
                counts = new it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<>();
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) counts.addTo(level.apply(probe.set(sx + x, y, sz + z)).getBlock(), 1);
                }
                layers.put(key, counts);
            }
            int n = counts.getInt(block);
            if (n >= FAKE_LAYER_MIN) return true;
            if (n < FAKE_LAYER_PART) return false;
            // A layer cut up by caves has fewer fakes, but they still replaced all its buried stone.
            int rock = 0;
            for (Block r : ROCK) rock += counts.getInt(r);
            return n > rock;
        }

        /** Next to air that is part of a real cave or the open sky. */
        public boolean touchesRealAir(BlockPos pos) {
            for (Direction d : Direction.values()) {
                BlockPos n = pos.relative(d);
                if (level.apply(n).isAir() && realAir(n)) return true;
            }
            return false;
        }

        /** Air joined to at least {@link #REAL_AIR_MIN} air blocks; the search stops once it has that many. */
        private boolean realAir(BlockPos start) {
            long k = start.asLong();
            if (air.containsKey(k)) return air.get(k);
            it.unimi.dsi.fastutil.longs.LongArrayList seen = new it.unimi.dsi.fastutil.longs.LongArrayList();
            it.unimi.dsi.fastutil.longs.LongOpenHashSet visited = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
            seen.add(k);
            visited.add(k);
            boolean joinsReal = false;
            search:
            for (int i = 0; i < seen.size() && seen.size() < REAL_AIR_MIN; i++) {
                long p = seen.getLong(i);
                for (Direction d : Direction.values()) {
                    long q = BlockPos.offset(p, d);
                    if (!visited.add(q)) continue;
                    if (air.get(q)) { joinsReal = true; break search; } // air already known to be real (absent reads false)
                    if (level.apply(probe.set(BlockPos.getX(q), BlockPos.getY(q), BlockPos.getZ(q))).isAir()) seen.add(q);
                }
            }
            boolean real = joinsReal || seen.size() >= REAL_AIR_MIN;
            // Either way every block reached shares the answer: a big pocket, or all of a small one.
            for (int i = 0; i < seen.size(); i++) air.put(seen.getLong(i), real);
            return real;
        }
    }

    /**
     * Whether a block XRay would show is real while Exposed Only is in force: revealed by the
     * server, or judged real by its surroundings. Main thread.
     */
    private boolean realOnFakeServer(BlockPos pos, Block block, FakeFilter filter) {
        return confirmedReal(pos) || filter.looksReal(pos, block);
    }

    /** True when the server itself showed this block to be a real ore; safe from any thread. */
    public boolean confirmedReal(BlockPos pos) {
        return !confirmed.isEmpty() && confirmed.contains(pos.asLong());
    }

    /** A block the server sent on its own, after the chunk; called on the main thread. */
    public void onServerBlock(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (!isEnabled()) return;
        Block b = state.getBlock();
        if (OreMemory.of(b) != null || colourFor(b) != null) confirmed.add(pos.asLong());
        else if (!confirmed.isEmpty()) confirmed.remove(pos.asLong());
    }

    /** A chunk arrived again, fakes and all, so what was revealed in it no longer holds. */
    public void onChunkData(int cx, int cz) {
        if (confirmed.isEmpty()) return;
        confirmed.removeIf(p -> BlockPos.getX(p) >> 4 == cx && BlockPos.getZ(p) >> 4 == cz);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (!key.equals(verdictKey) || mc.level != verdictLevel) {
            // Each world and dimension gets its own verdict; the Nether has its own anti-xray settings.
            verdictKey = key;
            verdictLevel = mc.level;
            setVerdict(Verdict.UNKNOWN, false);
            sampleChunks = hiddenRare = hiddenAny = exposedAny = 0;
            scannedChunks.clear();
            confirmed.clear();
        }
        OreMemory.INSTANCE.sync();
        scanTicks++;

        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        if (scanTicks % 40 == 0) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) scanChunk(pcx + dx, pcz + dz);
        }
        int radius = mc.options.renderDistance().get() + 1;
        int budget = CHUNKS_PER_TICK;
        outer:
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    long k = ((long) (pcx + dx) << 32) | ((pcz + dz) & 0xFFFFFFFFL);
                    if (scannedChunks.contains(k)) continue;
                    if (scanChunk(pcx + dx, pcz + dz)) {
                        scannedChunks.add(k);
                        if (--budget == 0) break outer;
                    }
                }
            }
        }
        if (scanTicks % 100 == 0) {
            scannedChunks.removeIf(k -> mc.level.getChunkSource()
                .getChunk((int) (k >> 32), (int) k, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null);
            if (!confirmed.isEmpty()) {
                confirmed.removeIf(p -> mc.level.getChunkSource().getChunk(BlockPos.getX(p) >> 4, BlockPos.getZ(p) >> 4,
                    net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) == null);
            }
        }
        if (scanTicks % 1200 == 0) OreMemory.INSTANCE.save();
    }

    /** Looks through one loaded chunk. Returns false when it is not loaded. */
    private boolean scanChunk(int cx, int cz) {
        LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
        if (chunk == null || chunk.isEmpty()) return false;

        Long2ByteOpenHashMap found = new Long2ByteOpenHashMap();
        int rare = 0, hidden = 0, exposed = 0, layerRun = 0;
        int[] layer = new int[OreMemory.Ore.values().length];
        FakeFilter filter = exposedOnly() ? new FakeFilter(mc.level::getBlockState) : null;
        LevelChunkSection[] sections = chunk.getSections();
        int bottomY = chunk.getMinY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(s -> OreMemory.of(s.getBlock()) != null)) continue;
            int secY = bottomY + si * 16;
            for (int y = 0; y < 16; y++) {
                java.util.Arrays.fill(layer, 0);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        OreMemory.Ore ore = OreMemory.of(section.getBlockState(x, y, z).getBlock());
                        if (ore == null) continue;
                        pos.set((cx << 4) + x, secY + y, (cz << 4) + z);
                        boolean open = isExposed(pos);
                        boolean ground = ore != OreMemory.Ore.CONTAINER && ore != OreMemory.Ore.SPAWNER
                            && ore != OreMemory.Ore.SUSPICIOUS && ore != OreMemory.Ore.AMETHYST;
                        if (ground) {
                            // Counted exposed or not: a server that also fakes air puts its ore sheets next to it.
                            layerRun = Math.max(layerRun, ++layer[ore.ordinal()]);
                            if (open) exposed++;
                            else {
                                hidden++;
                                if (ore == OreMemory.Ore.DIAMOND || ore == OreMemory.Ore.DEBRIS) rare++;
                            }
                        }
                        if (!OreMemory.remembered(ore)) continue;
                        // On a server that fakes ores, keep only the real ones: those the server revealed,
                        // and ores that are exposed and not part of a layer of fakes.
                        boolean real = !exposedOnly() || (ground
                            ? realOnFakeServer(pos, section.getBlockState(x, y, z).getBlock(), filter)
                            : confirmedReal(pos) || !filter.inFakeLayer(pos, section.getBlockState(x, y, z).getBlock()));
                        if (real) found.put(pos.asLong(), (byte) ore.ordinal());
                    }
                }
            }
        }

        debugChunks++;
        debugMaxRare = Math.max(debugMaxRare, rare);
        debugMaxRun = Math.max(debugMaxRun, layerRun);

        // Every chunk is judged, not only the first few, so a verdict of NONE can still be overturned.
        if (verdict != Verdict.FAKE_ORES && (rare > FAKE_RARE_PER_CHUNK || layerRun >= FAKE_LAYER_RUN)) {
            InkyClient.LOG.info("XRay anti-xray check: FAKE_ORES (chunk {} {}: {} buried diamond/debris, {} of one ore in one layer)",
                cx, cz, rare, layerRun);
            setVerdict(Verdict.FAKE_ORES, true);
            int dropped = OreMemory.INSTANCE.dropFakeChunks();
            if (dropped > 0) InkyClient.LOG.info("XRay: forgot {} remembered chunks full of fake ores", dropped);
            scannedChunks.clear();
            return false; // scanned again next tick, remembering only the real ores
        }

        if (verdict == Verdict.UNKNOWN) {
            sampleChunks++;
            hiddenRare += rare;
            hiddenAny += hidden;
            exposedAny += exposed;
            if (sampleChunks >= VERDICT_CHUNKS) decide();
            return true; // nothing is remembered until we know whether the server fakes ores
        }
        if (oreMemory.get()) OreMemory.INSTANCE.replaceChunk(cx, cz, found);
        return true;
    }

    private void decide() {
        Verdict v;
        // Vanilla buries about 5 to 30 diamonds and debris per chunk; fake-ore anti-xray buries thousands.
        if (hiddenRare / (double) sampleChunks > 150) v = Verdict.FAKE_ORES;
        else if (hiddenAny == 0 && exposedAny >= 5) v = Verdict.HIDDEN_ORES;         // ores only ever next to air
        else v = Verdict.NONE;
        InkyClient.LOG.info("XRay anti-xray check: {} ({} chunks, {} buried diamond/debris, {} buried ores, {} exposed ores)",
            v, sampleChunks, hiddenRare, hiddenAny, exposedAny);
        setVerdict(v, true);
        scannedChunks.clear(); // look again, now remembering what counts
    }

    private void setVerdict(Verdict v, boolean announce) {
        boolean wasForced = exposedOnly();
        verdict = v;
        if (announce && antiXray.getValue() == AntiXray.AUTO) {
            if (v == Verdict.FAKE_ORES) {
                InkyClient.NOTIFICATIONS.push("XRay: this server fills the ground with fake ores. Showing only ores touching air, which are real", false);
            } else if (v == Verdict.HIDDEN_ORES) {
                InkyClient.NOTIFICATIONS.push("XRay: this server hides buried ores. Only ores touching air can be seen", false);
            }
        }
        if (wasForced != exposedOnly() && isEnabled()) {
            reload();
            lastScan = 0;
        }
    }

    // -- Vein labels ----------------------------------------------------------------------

    private record Vein(OreMemory.Ore ore, int count, double x, double y, double z) {}

    private List<Vein> veins = List.of();

    /** Groups the outlined blocks into veins of touching blocks. */
    private void buildVeins() {
        Map<Long, OreMemory.Ore> byPos = new java.util.HashMap<>();
        for (BlockPos p : outlineCache) {
            OreMemory.Ore ore = OreMemory.of(mc.level.getBlockState(p).getBlock());
            if (ore != null && (ore.valuable() || labelCommon.get())) byPos.put(p.asLong(), ore);
        }
        List<Vein> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>();
        for (Map.Entry<Long, OreMemory.Ore> start : byPos.entrySet()) {
            if (!seen.add(start.getKey())) continue;
            OreMemory.Ore ore = start.getValue();
            queue.add(start.getKey());
            int n = 0;
            double sx = 0, sy = 0, sz = 0;
            while (!queue.isEmpty()) {
                long p = queue.poll();
                n++;
                sx += BlockPos.getX(p) + 0.5;
                sy += BlockPos.getY(p) + 0.5;
                sz += BlockPos.getZ(p) + 0.5;
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long q = BlockPos.offset(p, dx, dy, dz);
                    if (byPos.get(q) == ore && seen.add(q)) queue.add(q);
                }
            }
            out.add(new Vein(ore, n, sx / n, sy / n, sz / n));
        }
        veins = out;
    }

    /** Draws the vein labels; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !veinLabels.get() || veins.isEmpty() || mc.player == null || !WorldToScreen.begin()) return;
        Vec3 cam = WorldToScreen.cameraPos();
        List<Vein> sorted = new ArrayList<>(veins);
        // Rare ores claim label space first, nearest first; common ores fill in what is left, so a
        // cave of iron never pushes a diamond's label off the screen.
        sorted.sort(java.util.Comparator.<Vein>comparingInt(v -> v.ore().valuable() ? 0 : 1)
            .thenComparingDouble(v -> cam.distanceToSqr(v.x(), v.y(), v.z())));
        Font font = mc.font;

        // Nearest first, so a near vein keeps its label and the far one it would cover gives way.
        List<VeinLabel> labels = new ArrayList<>();
        List<float[]> taken = new ArrayList<>();
        for (Vein v : sorted) {
            if (labels.size() >= MAX_LABELS) break;
            WorldToScreen.Point pt = WorldToScreen.project(v.x(), v.y() + 1.1, v.z());
            if (pt == null) continue;
            double dist = Math.sqrt(cam.distanceToSqr(v.x(), v.y(), v.z()));
            VeinLabel l = layout(font, v, pt, dist);
            // A label that would cover one already placed moves up above it, a few times at most;
            // veins close together used to lose their labels altogether.
            float step = LABEL_H * l.scale() + 3;
            float[] box = null;
            int screenH = mc.getWindow().getGuiScaledHeight();
            for (int tries = 0; tries <= 6; tries++) {
                // Where it belongs, then one step up, one down, two up, two down...
                int shift = (tries + 1) / 2 * (tries % 2 == 1 ? -1 : 1);
                float y = l.y() + shift * step;
                float[] b = { l.x() - l.w() * l.scale() / 2f - 2, y - LABEL_H * l.scale() - 2, l.x() + l.w() * l.scale() / 2f + 2, y + 2 };
                if (tries > 0 && (b[1] < 0 || b[3] > screenH)) continue; // moved off the screen

                boolean overlaps = false;
                for (float[] t : taken) {
                    if (b[0] < t[2] && b[2] > t[0] && b[1] < t[3] && b[3] > t[1]) { overlaps = true; break; }
                }
                if (!overlaps) {
                    box = b;
                    if (shift != 0) l = new VeinLabel(l.vein(), l.x(), y, l.scale(), l.opacity(), l.w(), l.name(), l.count(), l.dist(), l.centre());
                    break;
                }
            }
            if (box == null) continue;
            taken.add(box);
            labels.add(l);
        }

        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            for (int i = labels.size() - 1; i >= 0; i--) drawLabel(g, font, labels.get(i)); // far first, near on top
        } finally {
            Draw.setUiScale(prevScale);
            Draw.setOpacity(1f);
        }
    }

    private static final int MAX_LABELS = 20, LABEL_H = 16, PAD = 3, ICON = 12, GAP = 4;

    private record VeinLabel(Vein vein, float x, float y, float scale, float opacity, int w,
                             String name, String count, String dist, WorldToScreen.Point centre) {}

    private VeinLabel layout(Font font, Vein v, WorldToScreen.Point pt, double dist) {
        // Near veins are full size and opaque; far ones shrink a little and fade, so the closest stand out.
        float t = (float) Math.max(0, Math.min(1, (dist - 16) / 80));
        float scale = 1f - 0.2f * t, opacity = 1f - 0.45f * t;
        String name = v.ore().label;
        String count = v.count() > 1 ? "×" + v.count() : null;
        String distText = dist >= 1000 ? String.format(java.util.Locale.ROOT, "%.1fkm", dist / 1000) : Math.round(dist) + "m";
        int w = PAD + ICON + GAP + Draw.widthBold(font, name)
            + (count != null ? GAP + Draw.width(font, count) + 6 : 0)
            + GAP + 1 + GAP + Draw.width(font, distText) + PAD + 2;
        return new VeinLabel(v, pt.x(), pt.y(), scale, opacity, w, name, count, distText,
            WorldToScreen.project(v.x(), v.y(), v.z()));
    }

    private void drawLabel(GuiGraphicsExtractor g, Font font, VeinLabel l) {
        int colour = l.vein().ore().color;
        int rgb = colour & 0xFFFFFF;
        Draw.setOpacity(l.opacity());

        // A thin stem from the label down to the middle of the vein, ending in a dot.
        if (l.centre() != null && l.centre().y() > l.y() + 2) {
            Draw.setUiScale(1f);
            int cx = Math.round(l.x()), top = Math.round(l.y()), bottom = Math.round(l.centre().y());
            Draw.fill(g, cx, top, cx + 1, bottom - 1, 0x99000000 | rgb);
            Draw.dot(g, cx - 1, bottom - 2, 3, colour);
        }

        g.pose().pushMatrix();
        g.pose().translate(l.x(), l.y());
        g.pose().scale(l.scale(), l.scale());
        Draw.setUiScale(l.scale());
        int w = l.w(), x = -w / 2, y = -LABEL_H;

        Draw.shadow(g, x, y, w, LABEL_H, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, LABEL_H, 5, 0x80000000 | rgb);          // coloured rim
        Draw.round(g, x + 1, y + 1, w - 2, LABEL_H - 2, 4, 0xF0121218); // panel

        // The ore itself, on a tile tinted its colour.
        int ix = x + PAD, iy = y + (LABEL_H - ICON) / 2;
        Draw.round(g, ix, iy, ICON, ICON, 3, 0x38000000 | rgb);
        g.pose().pushMatrix();
        g.pose().translate(ix + 1, iy + 1);
        g.pose().scale(10f / 16f, 10f / 16f);
        g.item(icon(l.vein().ore()), 0, 0);
        g.pose().popMatrix();

        int tx = ix + ICON + GAP, ty = y + 4;
        Draw.str(g, font, l.name(), tx, ty, readable(colour), Draw.Face.BOLD);
        tx += Draw.widthBold(font, l.name()) + GAP;
        if (l.count() != null) {
            int cw = Draw.width(font, l.count()) + 6;
            Draw.round(g, tx, y + 3, cw, LABEL_H - 6, 3, 0x30000000 | rgb);
            Draw.str(g, font, l.count(), tx + 3, ty, Palette.TEXT_HI);
            tx += cw + GAP;
        }
        Draw.fill(g, tx, y + 4, tx + 1, y + LABEL_H - 4, 0x30FFFFFF);
        tx += 1 + GAP;
        Draw.str(g, font, l.dist(), tx, ty, Palette.TEXT_MID);
        g.pose().popMatrix();
    }

    /**
     * The ore colour, lifted until it reads on the dark panel: spawner purple, lapis blue and coal
     * grey were too dark for their names to be read, above all on far labels that fade.
     */
    private static int readable(int argb) {
        int r = argb >> 16 & 0xFF, g = argb >> 8 & 0xFF, b = argb & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        double lift = Math.max(0, 0.72 - lum) / 0.72 * 0.6; // how far towards white, darker colours more
        r += (int) ((255 - r) * lift);
        g += (int) ((255 - g) * lift);
        b += (int) ((255 - b) * lift);
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    private static final java.util.EnumMap<OreMemory.Ore, net.minecraft.world.item.ItemStack> ICONS =
        new java.util.EnumMap<>(OreMemory.Ore.class);

    private static net.minecraft.world.item.ItemStack icon(OreMemory.Ore ore) {
        return ICONS.computeIfAbsent(ore, o -> new net.minecraft.world.item.ItemStack(switch (o) {
            case DIAMOND -> net.minecraft.world.item.Items.DIAMOND;
            case EMERALD -> net.minecraft.world.item.Items.EMERALD;
            case GOLD -> net.minecraft.world.item.Items.RAW_GOLD;
            case IRON -> net.minecraft.world.item.Items.RAW_IRON;
            case DEBRIS -> net.minecraft.world.item.Items.ANCIENT_DEBRIS;
            case COAL -> net.minecraft.world.item.Items.COAL;
            case COPPER -> net.minecraft.world.item.Items.RAW_COPPER;
            case REDSTONE -> net.minecraft.world.item.Items.REDSTONE;
            case LAPIS -> net.minecraft.world.item.Items.LAPIS_LAZULI;
            case QUARTZ -> net.minecraft.world.item.Items.QUARTZ;
            case CONTAINER -> net.minecraft.world.item.Items.CHEST;
            case SPAWNER -> net.minecraft.world.item.Items.SPAWNER;
            case AMETHYST -> net.minecraft.world.item.Items.AMETHYST_SHARD;
            case SUSPICIOUS -> net.minecraft.world.item.Items.SUSPICIOUS_SAND;
        }));
    }

    @Override
    protected void onSettingChanged() { if (isEnabled()) applyBrightness(); }

    private void applyBrightness() {
        if (fullbright.get() && !gammaClaimed) { GammaOverride.claim(16.0); gammaClaimed = true; }
        else if (!fullbright.get() && gammaClaimed) releaseBrightness();
    }

    private void releaseBrightness() {
        if (!gammaClaimed) return;
        GammaOverride.release();
        gammaClaimed = false;
    }

    private void reload() {
        // Under StreamProof the chunk meshes stay normal (the overlay shows the ores), so there is
        // nothing to rebuild; rebuilding anyway blanked the world on stream for a moment.
        if (dev.inky.client.module.modules.misc.StreamProof.active()) return;
        if (mc != null && mc.levelExtractor != null) mc.levelExtractor.allChanged();
    }

    public void onEvent(RenderWorldEvent event) {
        boolean streaming = dev.inky.client.module.modules.misc.StreamProof.active();
        if ((!outline.get() && !streaming) || mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastScan > 1000) {
            outlineCache.clear();
            FakeFilter filter = exposedOnly() ? new FakeFilter(mc.level::getBlockState) : null;
            for (BlockPos p : BlockScanner.scan(outlineRange.asInt(), b -> colourFor(b) != null)) {
                if (!exposedOnly() || realOnFakeServer(p, mc.level.getBlockState(p).getBlock(), filter)) outlineCache.add(p);
            }
            lastScan = now;
            buildVeins();
            veinEdges = null;
        }
        if (outlineCache.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        if (veinEdges == null) veinEdges = buildEdges();
        // Fade with distance: full strength up close, down to a third at the edge of the range,
        // so a cave full of ore stays readable and the near veins stand out.
        Vec3 eye = mc.player.getEyePosition();
        double near = 12, far = Math.max(near + 1, outlineRange.asDouble());
        for (Map.Entry<ColorSetting, double[]> e : veinEdges.entrySet()) {
            float[] c = RenderUtil.rgba(e.getKey().argb(), 1f);
            double[] v = e.getValue();
            RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
                for (int i = 0; i < v.length; i += 6) {
                    double mx = (v[i] + v[i + 3]) / 2, my = (v[i + 1] + v[i + 4]) / 2, mz = (v[i + 2] + v[i + 5]) / 2;
                    double d = Math.sqrt(eye.distanceToSqr(mx, my, mz));
                    float fade = (float) (d <= near ? 1 : Math.max(0.33, 1 - (d - near) / (far - near) * 0.67));
                    RenderUtil.segment(pose, buf,
                        (float) (v[i] - cam.x), (float) (v[i + 1] - cam.y), (float) (v[i + 2] - cam.z),
                        (float) (v[i + 3] - cam.x), (float) (v[i + 4] - cam.y), (float) (v[i + 5] - cam.z),
                        c[0], c[1], c[2], c[3] * fade);
                }
            });
        }
    }

    /** What the outline has: blocks found and edges per colour; for tests. */
    public String debugOutlines() {
        StringBuilder sb = new StringBuilder("blocks " + outlineCache.size() + ", exposedOnly " + exposedOnly() + ", verdict " + verdict);
        if (veinEdges != null) veinEdges.forEach((c, v) -> sb.append("; ").append(c.getName()).append(' ').append(v.length / 6).append(" edges"));
        return sb.toString();
    }

    /** Outline edges per colour, in world coordinates, six numbers an edge; rebuilt with each scan. */
    private Map<ColorSetting, double[]> veinEdges;

    /**
     * The outer edges of each group of touching blocks of one colour. Every block used to be boxed
     * on its own, so a vein of eight showed as eight cubes of criss-crossing lines. An edge is drawn
     * where the surface of the group turns a corner: of the four blocks around it, one or three are
     * in the group, or two that only touch diagonally. Flat faces and the inside draw nothing.
     */
    private Map<ColorSetting, double[]> buildEdges() {
        Map<ColorSetting, LongOpenHashSet> sets = new LinkedHashMap<>();
        for (BlockPos p : outlineCache) {
            ColorSetting c = colourFor(mc.level.getBlockState(p).getBlock());
            if (c != null) sets.computeIfAbsent(c, k -> new LongOpenHashSet()).add(p.asLong());
        }
        Map<ColorSetting, double[]> out = new LinkedHashMap<>();
        for (Map.Entry<ColorSetting, LongOpenHashSet> e : sets.entrySet()) {
            LongOpenHashSet set = e.getValue();
            it.unimi.dsi.fastutil.doubles.DoubleArrayList lines = new it.unimi.dsi.fastutil.doubles.DoubleArrayList();
            var it = set.iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                int bx = BlockPos.getX(key), by = BlockPos.getY(key), bz = BlockPos.getZ(key);
                for (int axis = 0; axis < 3; axis++) {
                    for (int du = 0; du <= 1; du++) {
                        for (int dv = 0; dv <= 1; dv++) {
                            // The four blocks around this edge: offsets (i, j) in the two other axes.
                            boolean[] filled = new boolean[4];
                            int count = 0, first = -1;
                            for (int q = 0; q < 4; q++) {
                                int i = q >> 1, j = q & 1;
                                int ou = du - 1 + i, ov = dv - 1 + j; // relative to this block
                                int x = bx, y = by, z = bz;
                                switch (axis) {
                                    case 0 -> { y += ou; z += ov; }
                                    case 1 -> { x += ou; z += ov; }
                                    default -> { x += ou; y += ov; }
                                }
                                filled[q] = set.contains(BlockPos.asLong(x, y, z));
                                if (filled[q]) { count++; if (first < 0) first = q; }
                            }
                            // Each edge once: only from the first of its blocks in the group.
                            int self = ((1 - du) << 1) | (1 - dv);
                            if (first != self) continue;
                            boolean diagonal = count == 2 && filled[0] == filled[3];
                            if (count != 1 && count != 3 && !diagonal) continue;
                            double x1 = bx, y1 = by, z1 = bz;
                            switch (axis) {
                                case 0 -> { y1 += du; z1 += dv; }
                                case 1 -> { x1 += du; z1 += dv; }
                                default -> { x1 += du; y1 += dv; }
                            }
                            lines.add(x1); lines.add(y1); lines.add(z1);
                            lines.add(x1 + (axis == 0 ? 1 : 0)); lines.add(y1 + (axis == 1 ? 1 : 0)); lines.add(z1 + (axis == 2 ? 1 : 0));
                        }
                    }
                }
            }
            out.put(e.getKey(), lines.toDoubleArray());
        }
        return out;
    }

    private boolean isExposed(BlockPos pos) {
        for (Direction d : Direction.values()) {
            var s = mc.level.getBlockState(pos.relative(d));
            if (s.isAir() || !s.getFluidState().isEmpty()) return true;
        }
        return false;
    }

    /** True when the chunk mesh should keep this block instead of replacing it with air. */
    public boolean shouldRender(Block block) {
        return ALWAYS_VISIBLE.contains(block) || colourFor(block) != null;
    }

    /** Exposed Only is on, or the server was caught faking or hiding ores. */
    public boolean exposedOnly() {
        return exposedOnly.get() || (antiXray.getValue() == AntiXray.AUTO && (verdict == Verdict.FAKE_ORES || verdict == Verdict.HIDDEN_ORES));
    }

    /** The colour setting for a revealed block, or null when the block should be hidden. */
    private ColorSetting colourFor(Block b) {
        if (diamonds.get() && (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE)) return diamondColor;
        if (emeralds.get() && (b == Blocks.EMERALD_ORE || b == Blocks.DEEPSLATE_EMERALD_ORE)) return emeraldColor;
        if (gold.get() && (b == Blocks.GOLD_ORE || b == Blocks.DEEPSLATE_GOLD_ORE || b == Blocks.NETHER_GOLD_ORE)) return goldColor;
        if (iron.get() && (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE)) return ironColor;
        if (ancient.get() && b == Blocks.ANCIENT_DEBRIS) return ancientColor;
        if (common.get()) {
            if (b == Blocks.COAL_ORE || b == Blocks.DEEPSLATE_COAL_ORE) return coalColor;
            if (b == Blocks.COPPER_ORE || b == Blocks.DEEPSLATE_COPPER_ORE) return copperColor;
            if (b == Blocks.REDSTONE_ORE || b == Blocks.DEEPSLATE_REDSTONE_ORE) return redstoneColor;
            if (b == Blocks.LAPIS_ORE || b == Blocks.DEEPSLATE_LAPIS_ORE) return lapisColor;
            if (b == Blocks.NETHER_QUARTZ_ORE) return quartzColor;
        }
        if (chests.get() && (b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.ENDER_CHEST || b == Blocks.BARREL)) return containerColor;
        if (spawners.get() && (b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT)) return spawnerColor;
        if (amethyst.get() && (b == Blocks.BUDDING_AMETHYST || b == Blocks.AMETHYST_CLUSTER)) return amethystColor;
        if (suspicious.get() && (b == Blocks.SUSPICIOUS_SAND || b == Blocks.SUSPICIOUS_GRAVEL)) return suspiciousColor;
        if (lava.get() && b == Blocks.LAVA) return lavaColor;
        if (glowstone.get() && b == Blocks.GLOWSTONE) return glowstoneColor;
        return null;
    }
}
