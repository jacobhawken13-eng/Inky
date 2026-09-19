package dev.inky.client.module.modules.render;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.BlockScanner;
import dev.inky.client.util.RenderUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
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
 * Finds blocks you choose and boxes them through walls. Presets cover the usual targets; any other
 * block can be added with {@code .search add <block> [colour]} and is saved to inky-search.json.
 */
public class Search extends Module {

    public static Search INSTANCE;

    public final NumberSetting<Integer> range = register(new NumberSetting<>("Range", "Scan radius in blocks", 64, 8, 256));
    public final BooleanSetting fill    = register(new BooleanSetting("Fill", "Tint the inside of each box", false));
    public final BooleanSetting tracers = register(new BooleanSetting("Tracers", "Draw a line to each found block", false));

    public final BooleanSetting debris   = register(rescan(new BooleanSetting("Ancient Debris", "Ancient debris", true)));
    public final BooleanSetting spawners = register(rescan(new BooleanSetting("Spawners", "Spawners, trial spawners and vaults", true)));
    public final BooleanSetting portals  = register(rescan(new BooleanSetting("Portals", "Nether and End portals, frames and gateways", true)));
    public final BooleanSetting beds     = register(rescan(new BooleanSetting("Beds", "Any bed", false)));
    public final BooleanSetting shulkers = register(rescan(new BooleanSetting("Shulker Boxes", "Placed shulker boxes", false)));

    public final ColorSetting debrisColor   = colour("Debris Colour", 0xFFB5651D, debris);
    public final ColorSetting spawnerColor  = colour("Spawner Colour", 0xFFC75CFF, spawners);
    public final ColorSetting portalColor   = colour("Portal Colour", 0xFF9B59FF, portals);
    public final ColorSetting bedColor      = colour("Bed Colour", 0xFFFF5C7A, beds);
    public final ColorSetting shulkerColor  = colour("Shulker Colour", 0xFFE0A0FF, shulkers);

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-search.json");
    private static final int DEFAULT_CUSTOM_COLOR = 0xFF33E6FF;
    private static final int MAX_BOXES = 4096;
    private static final long SCAN_INTERVAL_MS = 1000;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<Block, Integer> custom = new LinkedHashMap<>();
    private boolean customLoaded;

    private record Found(BlockPos pos, int argb) {}

    private List<Found> found = List.of();
    private long lastScan;

    public Search() {
        super("Search", "Find any blocks you choose and see them through walls", Category.RENDER);
        INSTANCE = this;
    }

    private BooleanSetting rescan(BooleanSetting s) {
        s.onChanged(() -> lastScan = 0);
        return s;
    }

    private ColorSetting colour(String name, int argb, BooleanSetting group) {
        ColorSetting c = register(new ColorSetting(name, "Box colour", argb));
        c.visibleWhen(group::get);
        return c;
    }

    @Override public void onWorldChanged() { found = List.of(); lastScan = 0; }
    @Override protected void onEnable() { lastScan = 0; }

    /** Box colour for a block, or null when it is not searched for. Custom entries win. */
    private Integer colourFor(Block b) {
        Integer c = custom.get(b);
        if (c != null) return c;
        if (debris.get() && b == Blocks.ANCIENT_DEBRIS) return debrisColor.argb();
        if (spawners.get() && (b == Blocks.SPAWNER || b == Blocks.TRIAL_SPAWNER || b == Blocks.VAULT)) return spawnerColor.argb();
        if (portals.get() && (b == Blocks.NETHER_PORTAL || b == Blocks.END_PORTAL || b == Blocks.END_PORTAL_FRAME
                || b == Blocks.END_GATEWAY)) return portalColor.argb();
        if (beds.get() && b instanceof BedBlock) return bedColor.argb();
        if (shulkers.get() && b instanceof ShulkerBoxBlock) return shulkerColor.argb();
        return null;
    }

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        loadCustom();

        long now = System.currentTimeMillis();
        if (now - lastScan > SCAN_INTERVAL_MS) {
            lastScan = now;
            List<Found> next = new ArrayList<>();
            for (BlockPos p : BlockScanner.scan(range.asInt(), b -> colourFor(b) != null)) {
                Integer c = colourFor(mc.level.getBlockState(p).getBlock());
                if (c != null) next.add(new Found(p, c));
                if (next.size() >= MAX_BOXES) break;
            }
            found = next;
        }
        if (found.isEmpty()) return;

        Vec3 cam = ModuleManager.cameraPos();
        List<Found> snapshot = found;
        if (fill.get()) {
            RenderUtil.submitFilled(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
                for (Found f : snapshot) {
                    float[] c = RenderUtil.rgba(f.argb(), 0.18f);
                    RenderUtil.faces(pose, buf, new AABB(f.pos()).move(-cam.x, -cam.y, -cam.z), c[0], c[1], c[2], c[3]);
                }
            });
        }
        Vec3 feet = mc.player.getPosition(event.getTickDelta()).subtract(cam);
        boolean lines = tracers.get();
        RenderUtil.submitLines(event.getCollector(), event.getPoseStack(), true, (pose, buf) -> {
            for (Found f : snapshot) {
                float[] c = RenderUtil.rgba(f.argb(), 1f);
                RenderUtil.edges(pose, buf, new AABB(f.pos()).move(-cam.x, -cam.y, -cam.z), c[0], c[1], c[2], c[3]);
                if (lines) {
                    RenderUtil.segment(pose, buf, (float) feet.x, (float) feet.y, (float) feet.z,
                        (float) (f.pos().getX() + 0.5 - cam.x), (float) (f.pos().getY() + 0.5 - cam.y),
                        (float) (f.pos().getZ() + 0.5 - cam.z), c[0], c[1], c[2], c[3] * 0.7f);
                }
            }
        });
    }

    // -- Custom block list (used by the .search command) -------------------------------------

    private static Block parseBlock(String raw) {
        Identifier id = Identifier.tryParse(raw.contains(":") ? raw : "minecraft:" + raw.toLowerCase(Locale.ROOT));
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        return BuiltInRegistries.BLOCK.getValue(id);
    }

    private static String idOf(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).toString();
    }

    /** Colours given to blocks added from the search bar, in turn, so each stands apart. */
    private static final int[] PICK_COLOURS = {
        0xFF33E6FF, 0xFFFF6B6B, 0xFF5CE68C, 0xFFFFC857, 0xFFC08BFF, 0xFFFF9F43, 0xFF6BA8FF, 0xFFFF6BD8
    };

    /** The blocks added by hand, with their colours, in the order they were added. */
    public Map<Block, Integer> customBlocks() {
        loadCustom();
        return java.util.Collections.unmodifiableMap(custom);
    }

    /** Adds a block from the search bar with the next colour in turn; false when already there. */
    public boolean addCustom(Block block) {
        loadCustom();
        if (block == null || block == Blocks.AIR || custom.containsKey(block)) return false;
        custom.put(block, PICK_COLOURS[custom.size() % PICK_COLOURS.length]);
        saveCustom();
        lastScan = 0;
        return true;
    }

    public void removeCustom(Block block) {
        loadCustom();
        if (custom.remove(block) == null) return;
        saveCustom();
        lastScan = 0;
    }

    /** Adds a block. Returns a chat message with colour codes. */
    public String addCustom(String raw, Integer color) {
        loadCustom();
        Block b = parseBlock(raw);
        if (b == null || b == Blocks.AIR) return "&cNo block named &f" + raw;
        custom.put(b, color != null ? color : DEFAULT_CUSTOM_COLOR);
        saveCustom();
        lastScan = 0;
        return "&aSearching for &f" + idOf(b) + (isEnabled() ? "" : " &7(enable Search to see it)");
    }

    public String removeCustom(String raw) {
        loadCustom();
        Block b = parseBlock(raw);
        if (b == null || custom.remove(b) == null) return "&7Not in the search list: &f" + raw;
        saveCustom();
        lastScan = 0;
        return "&aStopped searching for &f" + idOf(b);
    }

    public String listCustom() {
        loadCustom();
        if (custom.isEmpty()) return "&7No custom blocks. Add one with &f.search add <block> [colour]";
        StringBuilder sb = new StringBuilder("&bSearch blocks: &f");
        boolean first = true;
        for (Block b : custom.keySet()) {
            if (!first) sb.append("&7, &f");
            sb.append(idOf(b));
            first = false;
        }
        return sb.toString();
    }

    public String clearCustom() {
        loadCustom();
        int n = custom.size();
        custom.clear();
        saveCustom();
        lastScan = 0;
        return "&aCleared &f" + n + " &acustom search blocks";
    }

    private void loadCustom() {
        if (customLoaded) return;
        customLoaded = true;
        if (!Files.exists(FILE)) return;
        try {
            JsonObject root = gson.fromJson(Files.readString(FILE), JsonObject.class);
            if (root == null) return;
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                Block b = parseBlock(e.getKey());
                if (b != null) custom.put(b, e.getValue().getAsInt());
            }
        } catch (Exception e) {
            dev.inky.client.core.SafeFiles.keepBroken(FILE, e); // before the next save replaces it
        }
    }

    private void saveCustom() {
        JsonObject root = new JsonObject();
        custom.forEach((b, c) -> root.addProperty(idOf(b), c));
        try {
            dev.inky.client.core.SafeFiles.writeString(FILE, gson.toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save search blocks", e);
        }
    }
}
