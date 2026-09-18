package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.GammaOverride;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.map.OreMemory;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.ui.core.Draw;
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
    public final BooleanSetting exposedOnly = register(mesh(new BooleanSetting("Exposed Only", "Only blocks touching air", false)));

    public enum AntiXray { AUTO, OFF }

    public final EnumSetting<AntiXray> antiXray = register(new EnumSetting<>("Anti-XRay Check",
        "Auto: spot servers that fake or hide ores (Paper anti-xray) and then only show ores touching air, the real ones",
        AntiXray.AUTO));
    public final BooleanSetting oreMemory = register(new BooleanSetting("Ore Memory",
        "Remember valuable blocks in every chunk you load, even after you leave, and show them on the World Map", true));
    public final BooleanSetting veinLabels = register(new BooleanSetting("Vein Labels",
        "One label per vein of valuable ore: what it is, how many, how far", true));

    public final BooleanSetting fullbright = register(new BooleanSetting("Fullbright", "Max brightness while active", true));
    public final BooleanSetting outline    = register(new BooleanSetting("Outline", "Box each block in its colour", true));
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
        OreMemory.INSTANCE.save();
    }

    // -- Chunk scan: ore memory and the anti-xray check -----------------------------------

    /** What the server's anti-xray is doing, as far as we can tell. */
    public enum Verdict { UNKNOWN, NONE, FAKE_ORES, HIDDEN_ORES }

    private static final int VERDICT_CHUNKS = 12;
    private static final int CHUNKS_PER_TICK = 2;

    private final LongOpenHashSet scannedChunks = new LongOpenHashSet();
    private String verdictKey = "";
    private Verdict verdict = Verdict.UNKNOWN;
    private int sampleChunks, hiddenRare, hiddenAny, exposedAny;
    private int scanTicks;

    public Verdict verdict() { return verdict; }

    /** Starts the anti-xray check over; used by the server test. */
    public void debugResetVerdict() {
        setVerdict(Verdict.UNKNOWN, false);
        sampleChunks = hiddenRare = hiddenAny = exposedAny = 0;
        scannedChunks.clear();
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (!key.equals(verdictKey)) {
            // Each world and dimension gets its own verdict; the Nether has its own anti-xray settings.
            verdictKey = key;
            setVerdict(Verdict.UNKNOWN, false);
            sampleChunks = hiddenRare = hiddenAny = exposedAny = 0;
            scannedChunks.clear();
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
        }
        if (scanTicks % 1200 == 0) OreMemory.INSTANCE.save();
    }

    /** Looks through one loaded chunk. Returns false when it is not loaded. */
    private boolean scanChunk(int cx, int cz) {
        LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
        if (chunk == null || chunk.isEmpty()) return false;

        Long2ByteOpenHashMap found = new Long2ByteOpenHashMap();
        int rare = 0, hidden = 0, exposed = 0;
        LevelChunkSection[] sections = chunk.getSections();
        int bottomY = chunk.getMinY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(s -> OreMemory.of(s.getBlock()) != null)) continue;
            int secY = bottomY + si * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        OreMemory.Ore ore = OreMemory.of(section.getBlockState(x, y, z).getBlock());
                        if (ore == null) continue;
                        pos.set((cx << 4) + x, secY + y, (cz << 4) + z);
                        boolean open = isExposed(pos);
                        boolean ground = ore != OreMemory.Ore.CONTAINER && ore != OreMemory.Ore.SPAWNER
                            && ore != OreMemory.Ore.SUSPICIOUS && ore != OreMemory.Ore.AMETHYST;
                        if (ground) {
                            if (open) exposed++;
                            else {
                                hidden++;
                                if (ore == OreMemory.Ore.DIAMOND || ore == OreMemory.Ore.DEBRIS) rare++;
                            }
                        }
                        // Fake ores are never touching air, so on such a server only the exposed ones count.
                        if (OreMemory.remembered(ore) && (!exposedOnly() || open || !ground)) found.put(pos.asLong(), (byte) ore.ordinal());
                    }
                }
            }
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
            if (ore != null && ore.valuable()) byPos.put(p.asLong(), ore);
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
        Vec3 eye = mc.player.getEyePosition();
        List<Vein> sorted = new ArrayList<>(veins);
        sorted.sort(java.util.Comparator.comparingDouble(v -> eye.distanceToSqr(v.x(), v.y(), v.z())));
        Font font = mc.font;
        Draw.setUiScale(1f);
        int shown = 0;
        for (Vein v : sorted) {
            if (shown >= 12) break;
            WorldToScreen.Point pt = WorldToScreen.project(v.x(), v.y() + 0.9, v.z());
            if (pt == null) continue;
            double dist = Math.sqrt(eye.distanceToSqr(v.x(), v.y(), v.z()));
            String text = v.ore().label + (v.count() > 1 ? " ×" + v.count() : "") + "  " + Math.round(dist) + "m";
            int w = Draw.width(font, text) + 8;
            int x = Math.round(pt.x() - w / 2f), y = Math.round(pt.y() - 12);
            Draw.round(g, x, y, w, 12, 3, 0xD0101016);
            Draw.fill(g, x, y + 11, x + w, y + 12, v.ore().color);
            Draw.str(g, font, text, x + 4, y + 2, v.ore().color);
            shown++;
        }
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
        if (mc != null && mc.levelExtractor != null) mc.levelExtractor.allChanged();
    }

    public void onEvent(RenderWorldEvent event) {
        boolean streaming = dev.inky.client.module.modules.misc.StreamProof.active();
        if ((!outline.get() && !streaming) || mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastScan > 1000) {
            outlineCache.clear();
            for (BlockPos p : BlockScanner.scan(outlineRange.asInt(), b -> colourFor(b) != null)) {
                if (!exposedOnly() || isExposed(p)) outlineCache.add(p);
            }
            lastScan = now;
            buildVeins();
        }
        if (outlineCache.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        Map<ColorSetting, List<AABB>> groups = new LinkedHashMap<>();
        for (BlockPos p : outlineCache) {
            ColorSetting c = colourFor(mc.level.getBlockState(p).getBlock());
            if (c == null) continue;
            groups.computeIfAbsent(c, k -> new ArrayList<>()).add(new AABB(p).move(-cam.x, -cam.y, -cam.z));
        }
        for (Map.Entry<ColorSetting, List<AABB>> e : groups.entrySet()) {
            float[] c = RenderUtil.rgba(e.getKey().argb(), 1f);
            RenderUtil.boxes(event.getCollector(), event.getPoseStack(), e.getValue(), c[0], c[1], c[2], c[3]);
        }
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
