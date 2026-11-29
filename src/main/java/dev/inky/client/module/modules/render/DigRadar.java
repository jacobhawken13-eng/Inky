package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.WaypointManager;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Sees people mining and building underground through a server's fake rock.
 *
 * <p>Donut SMP sends every deep chunk as plain filler and the real blocks only within a chunk of
 * you ({@code .probe}). But when anyone changes a block, the server sends that change, as it really
 * is, to everyone with the chunk loaded ({@code ChunkHolder.broadcastChanges}): a ten-minute
 * {@code .probe watch} there caught 7,557 such changes below Y 32, up to 280 m away, while the
 * rock around them stayed fake. The game applies each one, so the real tunnels are carved out of
 * the filler in your own copy of the world; this module finds and shows them.
 *
 * <p>Each change below Below Y is noted: dug out, or placed and what. Changes group into sites
 * ({@link DigSites}). A site where chests, furnaces, signs, beds or spawners were placed is an
 * underground base; mostly placing is building; the rest is digging. Sites are outlined with their
 * tunnels, labelled, listed by {@code .digs}, and handed to BaseFinder, which puts them on the
 * World Map and makes waypoints.
 *
 * <p>Only what changes while you are in range shows: a quiet base with nobody working in it stays
 * hidden.
 */
public class DigRadar extends Module {

    public static DigRadar INSTANCE;

    public final NumberSetting<Integer> belowY = register(new NumberSetting<>("Below Y",
        "Only changes deeper than this count; Donut hides everything below about Y 32", 32, -64, 320));
    public final NumberSetting<Integer> minChanges = register(new NumberSetting<>("Min Changes",
        "Changes a place needs before it is shown (a chest or sign shows it at once)", 20, 1, 500));
    public final NumberSetting<Integer> remember = register(new NumberSetting<>("Remember",
        "Minutes a quiet place stays on the radar", 60, 5, 600));
    public final BooleanSetting tunnels = register(new BooleanSetting("Tunnels", "Outline the dug-out blocks", true));
    public final BooleanSetting labels = register(new BooleanSetting("Labels", "One label per place", true));
    public final NumberSetting<Integer> maxLabels = register(new NumberSetting<>("Max Labels",
        "Most labels at once; the rest become dots", 6, 1, 20));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Say when an underground base is spotted", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Outline colour", 0xFF39D6FF));

    private final DigSites sites = new DigSites();
    private List<DigSites.Site> current = List.of();
    private final Set<Long> announced = new HashSet<>();
    private String areaKey = "";
    private int ticks;

    public DigRadar() {
        super("DigRadar", "Sees people mining and building underground through fake rock", Category.RENDER);
        INSTANCE = this;
        maxLabels.visibleWhen(labels::get);
    }

    @Override protected void onDisable() { current = List.of(); }

    @Override
    public void onWorldChanged() {
        sites.clear();
        current = List.of();
        areaKey = "";
    }

    /** Places shown now, best first. */
    public List<DigSites.Site> sites() {
        return current;
    }

    // -- Hooks (ClientPacketListenerMixin, game thread, before the change is applied) ------------------

    public void onBlock(BlockPos pos, BlockState now) {
        if (!isEnabled() || mc.player == null || mc.level == null || pos.getY() >= belowY.asInt()) return;
        BlockState before = mc.level.getBlockState(pos);
        if (before == now) return;
        // Your own digging and building is no news.
        if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) < 64) return;
        // Water, lava and fire move by themselves.
        if (!now.getFluidState().isEmpty() || !before.getFluidState().isEmpty() && now.isAir()) return;
        Block b = now.getBlock();
        if (b == Blocks.FIRE || b == Blocks.SOUL_FIRE || b == Blocks.MOVING_PISTON) return;
        long t = System.currentTimeMillis();
        if (now.isAir()) {
            if (!before.isAir()) sites.add(pos.getX(), pos.getY(), pos.getZ(), null, null, t);
            return;
        }
        String path = BuiltInRegistries.BLOCK.getKey(b).getPath();
        sites.add(pos.getX(), pos.getY(), pos.getZ(), path, meaning(path), t);
    }

    /** A block entity's data for a deep spot: a sign written, a spawner set. */
    public void onBlockEntity(BlockPos pos, String type) {
        if (!isEnabled() || mc.player == null || pos.getY() >= belowY.asInt()) return;
        if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) < 64) return;
        String path = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
        BaseScoring.BlockMeaning m = meaning(path.equals("sign") || path.equals("hanging_sign") ? "oak_sign" : path);
        if (m != null) sites.blockEntity(pos.getX(), pos.getY(), pos.getZ(), m.kind(), m.weight(), System.currentTimeMillis());
    }

    /**
     * What a placed block says. A spawner placed by hand is a farm, so a base, though a spawner
     * found in rock marks a dungeon; same for a few blocks villages also have.
     */
    static BaseScoring.BlockMeaning meaning(String path) {
        if (path.equals("spawner")) return new BaseScoring.BlockMeaning("spawners", 5, BaseScoring.Structure.NONE);
        return BaseScoring.block(path);
    }

    // -- Ticking -------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (!key.equals(areaKey)) {
            sites.clear();
            areaKey = key;
        }
        if (++ticks % 20 != 0) return;
        sites.forget(System.currentTimeMillis(), remember.asInt() * 60_000L);
        current = sites.sites(minChanges.asInt());
        for (DigSites.Site s : current) {
            if (s.kind() != DigSites.Kind.BASE) continue;
            long k = BlockPos.asLong(s.cx() >> 4, 0, s.cz() >> 4);
            if (!announced.add(k)) continue;
            int dist = (int) Math.round(Math.hypot(s.cx() - mc.player.getX(), s.cz() - mc.player.getZ()));
            InkyClient.LOG.info("DigRadar: base at {} {} {} ({} m): {} dug, {}", s.cx(), s.minY(), s.cz(), dist, s.dug(), s.notableText());
            if (notify.get()) {
                InkyClient.NOTIFICATIONS.push("Underground base at " + s.cx() + ", " + s.minY() + ", " + s.cz() + " (" + dist + " m): "
                    + s.notableText(), true);
            }
        }
    }

    /** For the self-test. */
    public void debugRefresh() {
        current = sites.sites(minChanges.asInt());
    }

    // -- Drawing -------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (current.isEmpty() || mc.player == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        double far = (mc.options.renderDistance().get() + 1) * 16.0;
        List<AABB> boxes = new ArrayList<>(), air = new ArrayList<>();
        int budget = 6000;
        for (DigSites.Site s : current) {
            if (Math.hypot(s.cx() - cam.x, s.cz() - cam.z) > far) continue;
            boxes.add(new AABB(s.minX(), s.minY(), s.minZ(), s.maxX() + 1, s.maxY() + 1, s.maxZ() + 1).inflate(0.3).move(-cam.x, -cam.y, -cam.z));
            if (!tunnels.get()) continue;
            for (long[] p : sites.air(s)) {
                if (budget-- <= 0) break;
                air.add(new AABB(p[0], p[1], p[2], p[0] + 1, p[1] + 1, p[2] + 1).deflate(0.1).move(-cam.x, -cam.y, -cam.z));
            }
        }
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        if (!boxes.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
        if (!air.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), air, c[0], c[1], c[2], c[3] * 0.35f);
    }

    /** One label per place; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !labels.get() || current.isEmpty() || mc.player == null) return;
        List<WorldTags.Tag> tags = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (DigSites.Site s : current) {
            Vec3 anchor = new Vec3(s.cx() + 0.5, s.maxY() + 1.5, s.cz() + 0.5);
            int chip = s.kind() == DigSites.Kind.BASE ? Palette.accent : s.kind() == DigSites.Kind.BUILDING ? Palette.WARN : Palette.TEXT_MID;
            String what = s.notableText().isEmpty() ? s.dug() + " dug" + (s.placed() > 0 ? ", " + s.placed() + " placed" : "")
                : s.notableText() + " · " + s.dug() + " dug";
            String detail = what + "  ·  Y " + s.minY() + ".." + s.maxY() + "  ·  " + ago(now - s.last());
            tags.add(new WorldTags.Tag(anchor, s.score() + "%", chip, s.kind().label, detail, color.argb(), s.score()));
        }
        WorldTags.draw(g, tags, maxLabels.asInt());
    }

    /** One line per place, for .digs. */
    public List<String> describe() {
        List<String> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (DigSites.Site s : current) {
            int dist = mc.player == null ? 0 : (int) Math.round(Math.hypot(s.cx() - mc.player.getX(), s.cz() - mc.player.getZ()));
            out.add(String.format(Locale.ROOT, "%s at %d %d %d (%d m): %d dug, %d placed%s, last %s", s.kind().label,
                s.cx(), s.minY(), s.cz(), dist, s.dug(), s.placed(), s.notableText().isEmpty() ? "" : " (" + s.notableText() + ")", ago(now - s.last())));
        }
        return out;
    }

    static String ago(long ms) {
        long s = ms / 1000;
        return s < 60 ? s + "s ago" : s < 3600 ? (s / 60) + "m ago" : (s / 3600) + "h ago";
    }

    @Override
    public String getInfo() {
        return current.isEmpty() ? null : Integer.toString(current.size());
    }
}
