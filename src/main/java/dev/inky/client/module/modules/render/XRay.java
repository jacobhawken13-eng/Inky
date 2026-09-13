package dev.inky.client.module.modules.render;

import dev.inky.client.core.GammaOverride;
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
    }

    @Override public void onWorldChanged() { outlineCache.clear(); lastScan = 0; }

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
                if (!exposedOnly.get() || isExposed(p)) outlineCache.add(p);
            }
            lastScan = now;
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
            if (mc.level.getBlockState(pos.relative(d)).isAir()) return true;
        }
        return false;
    }

    /** True when the chunk mesh should keep this block instead of replacing it with air. */
    public boolean shouldRender(Block block) {
        return ALWAYS_VISIBLE.contains(block) || colourFor(block) != null;
    }

    public boolean exposedOnly() { return exposedOnly.get(); }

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
