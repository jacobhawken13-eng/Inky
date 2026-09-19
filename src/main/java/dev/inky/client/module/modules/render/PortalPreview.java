package dev.inky.client.module.modules.render;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.WorldToScreen;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shows where a nether portal leads before you step in.
 *
 * <p>The server's rule ({@code NetherPortalBlock.getPortalDestination} and
 * {@code PortalForcer.findClosestPortalPosition}): your position is scaled down by 8 going to the
 * Nether and up by 8 coming back, keeping your height. It then takes the closest existing portal
 * block within a square around that spot, 16 blocks going to the Nether and 128 going to the
 * Overworld (lowest first on a tie), and only builds a new portal if there is none.
 *
 * <p>A client cannot see the other dimension, so this remembers every portal you have loaded, per
 * server and dimension, and predicts from those. The most useful line is the return check: it
 * runs the rule again from where you would arrive, and says whether coming back lands you at this
 * same portal. When it does not, your portals are mislinked, which is the usual reason a Nether
 * trip ends up somewhere unexpected.
 */
public class PortalPreview extends Module {

    public static PortalPreview INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Scan Range",
        "How far around you portals are remembered, in blocks", 64, 16, 128));
    public final BooleanSetting returnCheck = register(new BooleanSetting("Return Check",
        "Say whether coming back through the other side lands you at this same portal", true));

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-portals.json");
    private static final int MAX_PER_DIMENSION = 50_000;

    /** "worldKey|dimension" to known portal block positions. */
    private final Map<String, LongOpenHashSet> known = new HashMap<>();
    private boolean loaded, dirty;
    private int scanTimer, saveTimer;

    public PortalPreview() {
        super("PortalPreview", "Shows where a nether portal leads, and whether it links back", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        save();
    }

    @Override
    public void onWorldChanged() {
        save();
    }

    // -- Remembering portals --------------------------------------------------------------

    private static String keyFor(String dimension) {
        return WaypointManager.worldKey() + "|" + dimension;
    }

    /** Portal blocks remembered in a dimension of the current world; empty when none. Do not modify. */
    public LongOpenHashSet portalsIn(String dimension) {
        load();
        LongOpenHashSet set = known.get(keyFor(dimension));
        return set == null ? new LongOpenHashSet() : set;
    }

    public int knownCount(String dimension) {
        LongOpenHashSet set = known.get(keyFor(dimension));
        return set == null ? 0 : set.size();
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        load();
        if (++scanTimer >= 40) {
            scanTimer = 0;
            scan(p);
        }
        if (dirty && ++saveTimer >= 200) {
            saveTimer = 0;
            save();
        }
    }

    private void scan(LocalPlayer p) {
        LongOpenHashSet set = known.computeIfAbsent(keyFor(WaypointManager.dimension()), k -> new LongOpenHashSet());
        int r = range.asInt();
        BlockPos center = p.blockPosition();

        // Forget portals that were broken, where their blocks are loaded.
        LongIterator it = set.iterator();
        while (it.hasNext()) {
            BlockPos pos = BlockPos.of(it.nextLong());
            if (Math.abs(pos.getX() - center.getX()) > r || Math.abs(pos.getZ() - center.getZ()) > r
                || Math.abs(pos.getY() - center.getY()) > r) continue;
            if (!mc.level.hasChunkAt(pos)) continue;
            if (!mc.level.getBlockState(pos).is(Blocks.NETHER_PORTAL)) {
                it.remove();
                dirty = true;
            }
        }
        for (BlockPos pos : BlockScanner.scan(r, b -> b == Blocks.NETHER_PORTAL)) {
            if (set.size() < MAX_PER_DIMENSION && set.add(pos.asLong())) dirty = true;
        }
    }

    // -- Predicting -----------------------------------------------------------------------

    /** Where a trip through this portal goes, and what comes back. */
    public record Prediction(boolean toNether, BlockPos exit, BlockPos linked, BlockPos returnPortal, boolean returnIsThis,
                             boolean otherSideKnown) {}

    /** Predicts a trip from this portal, entering at {@code entryPos}; null outside the Overworld and Nether. */
    public Prediction predict(BlockPos portalBlock, Vec3 entryPos) {
        if (mc.level == null) return null;
        boolean toNether;
        if (mc.level.dimension() == Level.OVERWORLD) toNether = true;
        else if (mc.level.dimension() == Level.NETHER) toNether = false;
        else return null;

        double scale = toNether ? 1.0 / 8.0 : 8.0;
        BlockPos exit = BlockPos.containing(entryPos.x * scale, entryPos.y, entryPos.z * scale);
        String otherDimension = toNether ? "minecraft:the_nether" : "minecraft:overworld";
        LongOpenHashSet other = known.get(keyFor(otherDimension));
        BlockPos linked = closestPortal(other, exit, toNether ? 16 : 128);

        // Coming back: the rule again, from where you would arrive, in the opposite direction.
        BlockPos arrival = linked != null ? linked : exit;
        double backScale = toNether ? 8.0 : 1.0 / 8.0;
        BlockPos backExit = BlockPos.containing((arrival.getX() + 0.5) * backScale, arrival.getY(), (arrival.getZ() + 0.5) * backScale);
        BlockPos back = closestPortal(known.get(keyFor(WaypointManager.dimension())), backExit, toNether ? 128 : 16);
        boolean returnIsThis = back != null && connectedPortal(portalBlock).contains(back);
        return new Prediction(toNether, exit, linked, back, returnIsThis, other != null && !other.isEmpty());
    }

    private static BlockPos closestPortal(LongOpenHashSet set, BlockPos target, int radius) {
        if (set == null || set.isEmpty()) return null;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        LongIterator it = set.iterator();
        while (it.hasNext()) {
            BlockPos pos = BlockPos.of(it.nextLong());
            if (Math.abs(pos.getX() - target.getX()) > radius || Math.abs(pos.getZ() - target.getZ()) > radius) continue;
            double d = pos.distSqr(target);
            if (d < bestDistance || (d == bestDistance && pos.getY() < best.getY())) {
                best = pos;
                bestDistance = d;
            }
        }
        return best;
    }

    /** The portal blocks joined to this one; a portal is at most 21 by 21. */
    private Set<BlockPos> connectedPortal(BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        if (mc.level == null || !mc.level.getBlockState(start).is(Blocks.NETHER_PORTAL)) return seen;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && seen.size() < 441) {
            BlockPos pos = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos next = pos.relative(d);
                if (!seen.contains(next) && mc.level.getBlockState(next).is(Blocks.NETHER_PORTAL)) {
                    seen.add(next);
                    queue.add(next);
                }
            }
        }
        return seen;
    }

    /** The portal you are standing in or looking at, if any. */
    public BlockPos focusPortal() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        BlockPos feet = p.blockPosition();
        if (mc.level.getBlockState(feet).is(Blocks.NETHER_PORTAL)) return feet.immutable();
        if (mc.level.getBlockState(feet.above()).is(Blocks.NETHER_PORTAL)) return feet.above();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
            && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.NETHER_PORTAL)) return hit.getBlockPos().immutable();
        return null;
    }

    // -- Label ----------------------------------------------------------------------------

    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || mc.player == null || mc.level == null || !WorldToScreen.begin()) return;
        BlockPos portal = focusPortal();
        if (portal == null) return;
        Set<BlockPos> blocks = connectedPortal(portal);
        if (blocks.isEmpty()) return;

        double cx = 0, cz = 0;
        int top = Integer.MIN_VALUE;
        for (BlockPos b : blocks) { cx += b.getX() + 0.5; cz += b.getZ() + 0.5; top = Math.max(top, b.getY()); }
        cx /= blocks.size();
        cz /= blocks.size();

        LocalPlayer p = mc.player;
        boolean inside = blocks.contains(p.blockPosition()) || blocks.contains(p.blockPosition().above());
        Vec3 entry = inside ? p.position() : new Vec3(cx, portal.getY(), cz);
        Prediction pr = predict(portal, entry);
        if (pr == null) return;

        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        lines.add((pr.toNether() ? "To the Nether: " : "To the Overworld: ") + coords(pr.exit()));
        colors.add(Palette.TEXT_HI);
        if (pr.linked() != null) {
            lines.add("Links to your portal at " + coords(pr.linked()));
            colors.add(Palette.SUCCESS);
        } else if (!pr.otherSideKnown()) {
            lines.add("No portals remembered on the other side yet");
            colors.add(Palette.TEXT_MID);
        } else {
            lines.add("No known portal within " + (pr.toNether() ? 16 : 128) + ": a new one gets built there");
            colors.add(Palette.WARN);
        }
        if (returnCheck.get()) {
            if (pr.returnIsThis()) {
                lines.add("Coming back lands you here");
                colors.add(Palette.SUCCESS);
            } else if (pr.returnPortal() != null) {
                lines.add("Coming back lands at " + coords(pr.returnPortal()) + ", not here");
                colors.add(Palette.DANGER);
            } else {
                lines.add("Coming back builds a new portal");
                colors.add(Palette.WARN);
            }
        }

        WorldToScreen.Point point = WorldToScreen.project(cx, top + 1.4, cz);
        if (point == null) return;
        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        Draw.setUiScale(1f);
        try {
            int lineH = 11, pad = 5, width = 0;
            for (String line : lines) width = Math.max(width, Draw.width(font, line));
            width += pad * 2;
            int height = lines.size() * lineH + pad * 2 - 3;
            int x = Math.round(point.x() - width / 2f), y = Math.round(point.y() - height);
            Draw.round(g, x, y, width, height, 4, 0xE6101016);
            for (int i = 0; i < lines.size(); i++) {
                Draw.str(g, font, lines.get(i), x + pad, y + pad + i * lineH, colors.get(i));
            }
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    private static String coords(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    // -- Storage --------------------------------------------------------------------------

    private void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) return;
        try {
            JsonObject root = new Gson().fromJson(Files.readString(FILE), JsonObject.class);
            if (root == null) return;
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                LongOpenHashSet set = new LongOpenHashSet();
                for (JsonElement v : e.getValue().getAsJsonArray()) set.add(v.getAsLong());
                known.put(e.getKey(), set);
            }
        } catch (Exception e) {
            dev.inky.client.core.SafeFiles.keepBroken(FILE, e); // before the next save replaces it
        }
    }

    /** Moves the portals remembered under a world's old key to its new one (see WaypointManager.worldKey). */
    public void renameWorld(String from, String to) {
        load();
        for (String key : new java.util.ArrayList<>(known.keySet())) {
            if (!key.startsWith(from + "|")) continue;
            String renamed = to + key.substring(from.length());
            if (known.containsKey(renamed)) continue;
            known.put(renamed, known.remove(key));
            dirty = true;
        }
        save();
    }

    private void save() {
        if (!dirty) return;
        dirty = false;
        JsonObject root = new JsonObject();
        known.forEach((key, set) -> {
            JsonArray list = new JsonArray();
            LongIterator it = set.iterator();
            while (it.hasNext()) list.add(it.nextLong());
            root.add(key, list);
        });
        try {
            dev.inky.client.core.SafeFiles.writeString(FILE, new GsonBuilder().create().toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save remembered portals", e);
        }
    }

    @Override
    public String getInfo() {
        return null;
    }
}
