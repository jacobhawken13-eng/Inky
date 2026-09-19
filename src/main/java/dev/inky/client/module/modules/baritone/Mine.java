package dev.inky.client.module.modules.baritone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mines the blocks you switch on until it has collected the amount you set. Deepslate variants
 * are included with each ore. Any other block can be added with {@code .b mine add <block>}.
 */
public class Mine extends BaritoneTask {

    private record Ore(BooleanSetting setting, String[] blocks) {}

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-baritone.json");

    private final List<Ore> ores = new ArrayList<>();
    private final Set<String> custom = new LinkedHashSet<>();
    private boolean customLoaded;

    public final NumberSetting<Integer> amount = register(new NumberSetting<>("Amount",
        "How many to collect before stopping; 0 keeps mining until you stop it", 64, 0, 2304));
    public final BooleanSetting diamond  = ore("Diamond", true, "diamond_ore", "deepslate_diamond_ore");
    public final BooleanSetting debris   = ore("Ancient Debris", false, "ancient_debris");
    public final BooleanSetting iron     = ore("Iron", false, "iron_ore", "deepslate_iron_ore");
    public final BooleanSetting gold     = ore("Gold", false, "gold_ore", "deepslate_gold_ore");
    public final BooleanSetting emerald  = ore("Emerald", false, "emerald_ore", "deepslate_emerald_ore");
    public final BooleanSetting redstone = ore("Redstone", false, "redstone_ore", "deepslate_redstone_ore");
    public final BooleanSetting lapis    = ore("Lapis", false, "lapis_ore", "deepslate_lapis_ore");
    public final BooleanSetting coal     = ore("Coal", false, "coal_ore", "deepslate_coal_ore");
    public final BooleanSetting copper   = ore("Copper", false, "copper_ore", "deepslate_copper_ore");
    public final BooleanSetting quartz   = ore("Nether Quartz", false, "nether_quartz_ore");
    public final BooleanSetting netherGold = ore("Nether Gold", false, "nether_gold_ore");
    public final BooleanSetting obsidian = ore("Obsidian", false, "obsidian");
    public final BooleanSetting logs     = ore("Logs", false, "oak_log", "spruce_log", "birch_log", "jungle_log",
        "acacia_log", "dark_oak_log", "mangrove_log", "cherry_log", "pale_oak_log");
    public final BooleanSetting legit = register(new BooleanSetting("Legit Mine",
        "Only mine ores it can actually see, tunnelling at one height like a player would", false));
    public final NumberSetting<Integer> legitY = register(new NumberSetting<>("Legit Y Level",
        "Height to tunnel at in Legit Mine; -58 is best for diamonds, 15 for iron, -58 or 15 for debris in the Nether", -58, -64, 320));

    public Mine() {
        super("Mine", "Mines the blocks you pick until it has the amount you asked for");
        legitY.visibleWhen(legit::get);
    }

    private BooleanSetting ore(String name, boolean on, String... blocks) {
        BooleanSetting setting = register(new BooleanSetting(name, "Mine " + name.toLowerCase(Locale.ROOT)
            + (blocks.length > 1 && blocks[1].startsWith("deepslate") ? " (and the deepslate kind)" : ""), on));
        ores.add(new Ore(setting, blocks));
        return setting;
    }

    @Override
    protected String command() {
        List<String> names = new ArrayList<>();
        for (Ore ore : ores) if (ore.setting().get()) names.addAll(List.of(ore.blocks()));
        loadCustom();
        names.addAll(custom);
        if (names.isEmpty()) {
            note("Mine: switch on at least one block to mine");
            return null;
        }
        BaritoneBridge.set("legitMine", legit.get());
        if (legit.get()) BaritoneBridge.set("legitMineYLevel", legitY.asInt());
        return "mine " + (amount.asInt() > 0 ? amount.asInt() + " " : "") + String.join(" ", names);
    }

    @Override
    protected String processGetter() {
        return "getMineProcess";
    }

    @Override
    public String getInfo() {
        return amount.asInt() > 0 ? String.valueOf(amount.asInt()) : "All";
    }

    // -- Custom blocks (the .b mine command) ------------------------------------------------

    private static String blockId(String raw) {
        Identifier id = Identifier.tryParse(raw.contains(":") ? raw : "minecraft:" + raw.toLowerCase(Locale.ROOT));
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id) || BuiltInRegistries.BLOCK.getValue(id) == Blocks.AIR) return null;
        return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
    }

    public String addCustom(String raw) {
        loadCustom();
        String id = blockId(raw);
        if (id == null) return "&cNo block named &f" + raw;
        custom.add(id);
        saveCustom();
        return "&aMine will also collect &f" + id;
    }

    public String removeCustom(String raw) {
        loadCustom();
        String id = blockId(raw);
        if (id == null || !custom.remove(id)) return "&7Not in the mine list: &f" + raw;
        saveCustom();
        return "&aRemoved &f" + id;
    }

    public String listCustom() {
        loadCustom();
        return custom.isEmpty() ? "&7No extra blocks. Add one with &f.b mine add <block>" : "&bExtra blocks to mine: &f" + String.join("&7, &f", custom);
    }

    public String clearCustom() {
        loadCustom();
        int n = custom.size();
        custom.clear();
        saveCustom();
        return "&aCleared &f" + n + " &aextra blocks";
    }

    private void loadCustom() {
        if (customLoaded) return;
        customLoaded = true;
        if (!Files.exists(FILE)) return;
        try {
            JsonObject root = new Gson().fromJson(Files.readString(FILE), JsonObject.class);
            if (root == null || !root.has("mine")) return;
            for (var e : root.getAsJsonArray("mine")) {
                String id = blockId(e.getAsString());
                if (id != null) custom.add(id);
            }
        } catch (Exception e) {
            dev.inky.client.core.SafeFiles.keepBroken(FILE, e); // before the next save replaces it
        }
    }

    private void saveCustom() {
        JsonObject root = new JsonObject();
        JsonArray list = new JsonArray();
        custom.forEach(list::add);
        root.add("mine", list);
        try {
            dev.inky.client.core.SafeFiles.writeString(FILE, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save Baritone mine blocks", e);
        }
    }
}
