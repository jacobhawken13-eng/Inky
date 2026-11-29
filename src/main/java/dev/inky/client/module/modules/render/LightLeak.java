package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.WorldTags;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds lit rooms and lava behind walls, and through a server's anti-xray.
 *
 * <p>A chunk packet carries the server's light arrays alongside its blocks, and the client stores
 * them as they arrive without ever working them out again ({@code ClientPacketListener.applyLightData}).
 * Those arrays are computed from the server's real world, while anti-xray only rewrites the blocks
 * in the same packet. So the light still describes what is really there.
 *
 * <p>Two things cannot happen in a world that matches its light, so either shows something hidden:
 * <ul>
 *   <li><b>Lit solid block.</b> A block that stops light completely and gives off none should sit
 *       at light 0: light never enters it. Stone that glows is not stone.</li>
 *   <li><b>Light with no source.</b> Light falls by at least one per block as it spreads, so no
 *       spot can be brighter than all six of its neighbours unless it is itself a source.</li>
 * </ul>
 * But anti-xray hides natural light too (amethyst geodes, glow lichen, lava lakes), and one lit
 * cave is hundreds of such spots. So every spot goes to {@link LeakAnalysis}: nearby spots become
 * one finding, the light levels name the source, and the finding is scored by how likely it is
 * that a player built it. Only findings above Min Score are shown, one outline and one label each.
 * A server that recomputes light after hiding blocks would leave nothing to find.
 */
public class LightLeak extends Module {

    public static LightLeak INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range",
        "Search radius in blocks, limited by render distance", 64, 16, 192));
    public final NumberSetting<Integer> minLight = register(new NumberSetting<>("Min Light",
        "Ignore anything dimmer than this; higher finds only strong sources", 4, 1, 15));
    public final BooleanSetting sealed = register(new BooleanSetting("Lit Solid Blocks",
        "Use solid blocks that carry light, which anti-xray leaves behind", true));
    public final BooleanSetting sources = register(new BooleanSetting("Hidden Sources",
        "Use bright spots with no source you can see: torches, lanterns, lava", true));
    public final NumberSetting<Integer> minScore = register(new NumberSetting<>("Min Score",
        "Only show findings at least this likely to be built by a player (0 to 100)", 40, 0, 100));
    public final BooleanSetting natural = register(new BooleanSetting("Show Natural",
        "Also show lava lakes, geodes and glow lichen, dimmed", false));
    public final BooleanSetting labels = register(new BooleanSetting("Labels", "One label per finding, saying what it probably is", true));
    public final NumberSetting<Integer> maxLabels = register(new NumberSetting<>("Max Labels",
        "Most labels at once; the rest become dots", 8, 1, 30));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Pop up a notification for each new likely build", true));
    public final NumberSetting<Integer> interval = register(new NumberSetting<>("Scan Interval",
        "Ticks between scans", 40, 10, 200));
    public final ColorSetting color = register(new ColorSetting("Colour", "Outline colour", 0xFFFFD166));

    /** At most this many spots go into one analysis; a huge lit cave behind anti-xray is plenty by then. */
    private static final int MAX_SPOTS = 40_000;

    private List<LeakAnalysis.Finding> findings = List.of();
    private final Set<Long> announced = new HashSet<>();
    private int ticks;
    private long lastNotice;

    public LightLeak() {
        super("LightLeak", "Finds lit rooms and lava behind walls from the light the server sends", Category.RENDER);
        INSTANCE = this;
        labels.visibleWhen(() -> sealed.get() || sources.get());
        maxLabels.visibleWhen(labels::get);
    }

    @Override protected void onEnable() { findings = List.of(); announced.clear(); ticks = 0; }
    @Override protected void onDisable() { findings = List.of(); }
    @Override public void onWorldChanged() { findings = List.of(); announced.clear(); }

    /** Every finding of the last scan, best first, whatever its score. */
    public List<LeakAnalysis.Finding> findings() {
        return findings;
    }

    /** The findings the settings let through: what is drawn. */
    public List<LeakAnalysis.Finding> shown() {
        List<LeakAnalysis.Finding> out = new ArrayList<>();
        for (LeakAnalysis.Finding f : findings) {
            if (f.score() >= minScore.asInt() || (natural.get() && f.natural())) out.add(f);
        }
        return out;
    }

    /** For the self-test: scan at once instead of waiting for the interval. */
    public void debugScanNow() {
        if (mc.player != null && mc.level != null) scan();
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (++ticks < interval.asInt()) return;
        ticks = 0;
        scan();
    }

    private void scan() {
        List<LeakAnalysis.Spot> spots = new ArrayList<>();
        LayerLightEventListener engine = mc.level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        BlockPos centre = mc.player.blockPosition();
        int r = range.asInt();
        long rSq = (long) r * r;
        int chunkR = Math.min(mc.options.getEffectiveRenderDistance(), (r >> 4) + 1);
        int pcx = centre.getX() >> 4, pcz = centre.getZ() >> 4;
        int min = minLight.asInt();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        scan:
        for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
            for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int si = 0; si < sections.length; si++) {
                    int sectionY = chunk.getMinY() + si * 16;
                    if (sectionY + 15 < centre.getY() - r || sectionY > centre.getY() + r) continue;
                    var data = engine.getDataLayerData(SectionPos.of(cx, sectionY >> 4, cz));
                    if (data == null || data.isEmpty()) continue;
                    LevelChunkSection section = sections[si];
                    if (section == null) continue;
                    for (int x = 0; x < 16; x++) {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                int light = data.get(x, y, z);
                                if (light < min) continue;
                                pos.set((cx << 4) + x, sectionY + y, (cz << 4) + z);
                                if (pos.distSqr(centre) > rSq) continue;
                                BlockState state = section.getBlockState(x, y, z);
                                if (state.getLightEmission() >= light) continue; // a source you can see
                                boolean solid = state.getLightDampening() >= 15;
                                boolean peak = sources.get() && isPeak(engine, pos, light);
                                if (!peak && !(solid && sealed.get())) continue;
                                spots.add(new LeakAnalysis.Spot(pos.getX(), pos.getY(), pos.getZ(), light, peak, solid));
                                if (spots.size() >= MAX_SPOTS) break scan;
                            }
                        }
                    }
                }
            }
        }
        findings = LeakAnalysis.analyse(spots, dimension());
        announce();
    }

    private LeakAnalysis.Dimension dimension() {
        var key = mc.level.dimension();
        if (key == Level.NETHER) return LeakAnalysis.Dimension.NETHER;
        if (key == Level.END) return LeakAnalysis.Dimension.END;
        return LeakAnalysis.Dimension.OVERWORLD;
    }

    private void announce() {
        if (!notify.get()) return;
        for (LeakAnalysis.Finding f : findings) {
            if (f.score() < Math.max(60, minScore.asInt())) continue;
            long key = BlockPos.asLong(f.ax() >> 3, f.ay() >> 3, f.az() >> 3);
            if (!announced.add(key)) continue;
            if (System.currentTimeMillis() - lastNotice < 8000) continue;
            lastNotice = System.currentTimeMillis();
            InkyClient.NOTIFICATIONS.push("LightLeak: " + f.reason() + " at " + f.ax() + ", " + f.ay() + ", " + f.az()
                + " (" + f.score() + "% likely built)", true);
        }
    }

    /**
     * True when this spot is brighter than all six neighbours, which only a source can be.
     * Neighbours whose light is not known (chunk not loaded, or a non-solid block in a section the
     * server sent no light for) leave the spot alone: missing light would read as darkness.
     */
    private boolean isPeak(LayerLightEventListener engine, BlockPos pos, int light) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            n.setWithOffset(pos, d);
            if (!mc.level.hasChunkAt(n)) return false;
            if (engine.getDataLayerData(SectionPos.of(n)) == null && mc.level.getBlockState(n).getLightDampening() < 15) return false;
            if (engine.getLightValue(n) >= light) return false;
        }
        return true;
    }

    public void onEvent(RenderWorldEvent event) {
        if (findings.isEmpty() || mc.player == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> likely = new ArrayList<>(), dim = new ArrayList<>();
        for (LeakAnalysis.Finding f : shown()) {
            AABB box = new AABB(f.minX(), f.minY(), f.minZ(), f.maxX() + 1, f.maxY() + 1, f.maxZ() + 1)
                .inflate(0.05).move(-cam.x, -cam.y, -cam.z);
            (f.score() >= minScore.asInt() ? likely : dim).add(box);
        }
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        if (!likely.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), likely, c[0], c[1], c[2], c[3]);
        if (!dim.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), dim, c[0], c[1], c[2], c[3] * 0.3f);
    }

    /** One label per finding, de-overlapped; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !labels.get() || findings.isEmpty() || mc.player == null) return;
        List<WorldTags.Tag> tags = new ArrayList<>();
        for (LeakAnalysis.Finding f : shown()) {
            boolean likely = f.score() >= minScore.asInt();
            int chipColor = f.score() >= 75 ? Palette.accent : f.score() >= 50 ? Palette.WARN : Palette.TEXT_MID;
            Vec3 anchor = new Vec3((f.minX() + f.maxX() + 1) / 2.0, f.maxY() + 1.2, (f.minZ() + f.maxZ() + 1) / 2.0);
            String detail = "light " + f.maxLight() + "  ·  " + f.spots() + (f.spots() == 1 ? " spot" : " spots")
                + "  ·  " + f.ax() + " " + f.ay() + " " + f.az();
            tags.add(new WorldTags.Tag(anchor, f.score() + "%", chipColor, f.reason(), detail,
                likely ? color.argb() : Palette.TEXT_LO, f.score()));
        }
        WorldTags.draw(g, tags, maxLabels.asInt());
    }

    @Override
    public String getInfo() {
        int n = shown().size();
        return n == 0 ? null : Integer.toString(n);
    }
}
