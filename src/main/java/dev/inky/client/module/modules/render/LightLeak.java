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
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds light the blocks you can see cannot explain: lit rooms, tunnels and lava behind walls,
 * and through a server's anti-xray.
 *
 * <p>A chunk packet carries the server's light arrays alongside its blocks, and the client stores
 * them as they arrive without ever working them out again ({@code ClientPacketListener.applyLightData}).
 * Those arrays are computed from the server's real world, while anti-xray only rewrites the blocks
 * in the same packet. So the light still describes what is really there.
 *
 * <p>Two things cannot happen in a world that matches its light, so either proves something is
 * hidden:
 * <ul>
 *   <li><b>Lit solid block.</b> A block that stops light completely and gives off none should sit
 *       at light 0: light never enters it ({@code BlockLightEngine.propagateIncrease} takes its
 *       full opacity off). Stone that glows is not stone.</li>
 *   <li><b>Light with no source.</b> Light falls by at least one per block as it spreads, so no
 *       spot can be brighter than all six of its neighbours unless it is itself a source. A bright
 *       spot in plain air is a torch, lantern, lava or a portal you were not shown.</li>
 * </ul>
 * Both tests only ever fire on light that has no explanation, so a find is real. A server that
 * recomputes light after hiding blocks would leave nothing to find; that is the one thing this
 * cannot tell you in advance.
 */
public class LightLeak extends Module {

    public static LightLeak INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range",
        "Search radius in blocks, limited by render distance", 64, 16, 192));
    public final NumberSetting<Integer> minLight = register(new NumberSetting<>("Min Light",
        "Ignore anything dimmer than this; higher finds only strong sources", 4, 1, 15));
    public final BooleanSetting sealed = register(new BooleanSetting("Lit Solid Blocks",
        "Mark solid blocks that carry light, which anti-xray leaves behind", true));
    public final BooleanSetting sources = register(new BooleanSetting("Hidden Sources",
        "Mark bright spots with no source you can see: torches, lanterns, lava", true));
    public final BooleanSetting labels = register(new BooleanSetting("Labels", "Name each find and how bright it is", true));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Pop up a notification for each new find", true));
    public final NumberSetting<Integer> interval = register(new NumberSetting<>("Scan Interval",
        "Ticks between scans", 40, 10, 200));
    public final ColorSetting color = register(new ColorSetting("Colour", "Marker colour", 0xFFFFD166));

    /** Finds closer together than this are one thing. */
    private static final int CLUSTER = 4;
    private static final int LABEL_H = 14, PAD = 5, GAP = 5;

    /** A spot whose light nothing visible explains. */
    public record Leak(BlockPos pos, int light, boolean solid) {}

    private final List<Leak> leaks = new ArrayList<>();
    private int ticks;
    private long lastNotice;

    public LightLeak() {
        super("LightLeak", "Finds lit rooms and lava behind walls from the light the server sends", Category.RENDER);
        INSTANCE = this;
        labels.visibleWhen(() -> sealed.get() || sources.get());
    }

    @Override protected void onEnable() { leaks.clear(); ticks = 0; }
    @Override protected void onDisable() { leaks.clear(); }
    @Override public void onWorldChanged() { leaks.clear(); }

    /** Finds now marked, for tests. */
    public List<Leak> leaks() {
        return List.copyOf(leaks);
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
        int before = leaks.size();
        List<Leak> found = new ArrayList<>();
        var lightEngine = mc.level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        BlockPos centre = mc.player.blockPosition();
        int r = range.asInt();
        long rSq = (long) r * r;
        int chunkR = Math.min(mc.options.getEffectiveRenderDistance(), (r >> 4) + 1);
        int pcx = centre.getX() >> 4, pcz = centre.getZ() >> 4;
        int min = minLight.asInt();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
            for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
                LevelChunk chunk = mc.level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                for (int si = 0; si < sections.length; si++) {
                    int sectionY = chunk.getMinY() + si * 16;
                    if (sectionY + 15 < centre.getY() - r || sectionY > centre.getY() + r) continue;
                    var data = lightEngine.getDataLayerData(SectionPos.of(cx, sectionY >> 4, cz));
                    if (data == null || data.isEmpty()) continue;
                    LevelChunkSection section = sections[si];
                    for (int x = 0; x < 16; x++) {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                int light = data.get(x, y, z);
                                if (light < min) continue;
                                pos.set((cx << 4) + x, sectionY + y, (cz << 4) + z);
                                if (pos.distSqr(centre) > rSq) continue;
                                BlockState state = section == null ? null : section.getBlockState(x, y, z);
                                if (state == null) continue;
                                if (sealed.get() && state.getLightDampening() >= 15 && state.getLightEmission() == 0) {
                                    found.add(new Leak(pos.immutable(), light, true));
                                } else if (sources.get() && state.getLightEmission() < light && isPeak(pos, light)) {
                                    found.add(new Leak(pos.immutable(), light, false));
                                }
                            }
                        }
                    }
                }
            }
        }
        cluster(found);
        if (notify.get() && leaks.size() > before && System.currentTimeMillis() - lastNotice > 8000) {
            lastNotice = System.currentTimeMillis();
            Leak best = leaks.stream().max(Comparator.comparingInt(Leak::light)).orElse(null);
            if (best != null) {
                InkyClient.NOTIFICATIONS.push("LightLeak: light nothing visible explains at "
                    + best.pos().getX() + ", " + best.pos().getY() + ", " + best.pos().getZ() + " (level " + best.light() + ")", true);
            }
        }
    }

    /**
     * True when this spot is brighter than all six neighbours, which only a source can be. Spots
     * whose neighbours are not loaded are left alone: their missing light would read as darkness.
     */
    private boolean isPeak(BlockPos pos, int light) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            n.setWithOffset(pos, d);
            if (!mc.level.hasChunkAt(n)) return false;
            if (mc.level.getBrightness(LightLayer.BLOCK, n) >= light) return false;
        }
        return true;
    }

    /** Keeps the brightest find of each group, so one lit room is one marker. */
    private void cluster(List<Leak> found) {
        found.sort(Comparator.comparingInt(Leak::light).reversed());
        List<Leak> kept = new ArrayList<>();
        for (Leak leak : found) {
            boolean near = false;
            for (Leak other : kept) {
                if (other.pos().distSqr(leak.pos()) <= (long) CLUSTER * CLUSTER) { near = true; break; }
            }
            if (!near) kept.add(leak);
        }
        leaks.clear();
        leaks.addAll(kept);
    }

    public void onEvent(RenderWorldEvent event) {
        if (leaks.isEmpty() || mc.player == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        List<AABB> boxes = new ArrayList<>(leaks.size());
        for (Leak leak : leaks) {
            boxes.add(new AABB(leak.pos()).inflate(0.03).move(-cam.x, -cam.y, -cam.z));
        }
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }

    /** A tag over each find; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !labels.get() || leaks.isEmpty() || mc.player == null || !WorldToScreen.begin()) return;
        Vec3 cam = WorldToScreen.cameraPos();
        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            for (Leak leak : leaks) {
                Vec3 centre = Vec3.atCenterOf(leak.pos());
                WorldToScreen.Point pt = WorldToScreen.project(centre.x, centre.y + 0.6, centre.z);
                if (pt == null) continue;
                double dist = Math.sqrt(cam.distanceToSqr(centre));
                String what = leak.solid() ? "lit block" : "hidden light";
                String text = what + " " + leak.light() + "  " + Math.round(dist) + "m";
                float scale = 1f - 0.25f * (float) Math.max(0, Math.min(1, (dist - 16) / 80));
                int w = PAD * 2 + Draw.width(font, text);
                g.pose().pushMatrix();
                g.pose().translate(pt.x(), pt.y());
                g.pose().scale(scale, scale);
                Draw.setUiScale(scale);
                int x = -w / 2, y = -LABEL_H;
                Draw.shadow(g, x, y, w, LABEL_H, 5, 4, 0x70000000);
                Draw.round(g, x, y, w, LABEL_H, 5, (color.argb() & 0xFFFFFF) | 0xA0000000);
                Draw.round(g, x + 1, y + 1, w - 2, LABEL_H - 2, 4, 0xF0121218);
                Draw.str(g, font, text, x + PAD, y + 3, leak.solid() ? Palette.WARN : Palette.TEXT_HI);
                g.pose().popMatrix();
            }
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    @Override
    public String getInfo() {
        return leaks.isEmpty() ? null : Integer.toString(leaks.size());
    }
}
