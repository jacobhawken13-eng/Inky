package dev.inky.client.module.modules.misc;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How to get items yourself in survival: how hard (1 easy to 10 near impossible), roughly how many
 * one player gathers in an hour by hand, what to do, and which blocks or creatures to look for so
 * the auction looker can outline them in the world. The hourly numbers are rough rates for a
 * player with ordinary gear and no farm, there to rank items against each other.
 */
public final class ObtainGuide {

    /** {@code blocks} and {@code entities} are id paths ("diamond_ore", "enderman"). */
    public record Guide(String item, int difficulty, int perHour, String how, List<String> blocks, List<String> entities) {
        public boolean findable() { return !blocks.isEmpty() || !entities.isEmpty(); }
    }

    private static final Map<String, Guide> GUIDES = new HashMap<>();

    private static void add(String item, int difficulty, int perHour, String how, List<String> blocks, List<String> entities) {
        GUIDES.put(item, new Guide(item, difficulty, perHour, how, blocks, entities));
    }

    private static List<String> b(String... ids) { return List.of(ids); }
    private static final List<String> NONE = List.of();

    static {
        // Ores and minerals.
        add("diamond", 4, 20, "Strip-mine at Y -58 with Fortune", b("diamond_ore", "deepslate_diamond_ore"), NONE);
        add("diamond_ore", 5, 12, "Mine with Silk Touch at Y -58", b("diamond_ore", "deepslate_diamond_ore"), NONE);
        add("deepslate_diamond_ore", 5, 12, "Mine with Silk Touch at Y -58", b("deepslate_diamond_ore"), NONE);
        add("ancient_debris", 6, 8, "Nether, Y 8 to 22: blast tunnels with beds or TNT", b("ancient_debris"), NONE);
        add("netherite_scrap", 6, 8, "Smelt ancient debris (Nether, Y 8 to 22)", b("ancient_debris"), NONE);
        add("netherite_ingot", 7, 2, "4 scrap and 4 gold ingots; scrap from ancient debris", b("ancient_debris"), NONE);
        add("emerald", 4, 40, "Trade with villagers, or mine emerald ore in mountains", b("emerald_ore", "deepslate_emerald_ore"), b("villager"));
        add("emerald_block", 5, 4, "9 emeralds: villager trades or mountain emerald ore", b("emerald_ore", "deepslate_emerald_ore"), b("villager"));
        add("raw_gold", 3, 64, "Mine gold ore, most in badlands and around Y -16", b("gold_ore", "deepslate_gold_ore"), NONE);
        add("gold_ingot", 3, 64, "Smelt gold ore, or kill zombified piglins", b("gold_ore", "deepslate_gold_ore", "nether_gold_ore"), b("zombified_piglin"));
        add("gold_block", 3, 7, "9 gold ingots", b("gold_ore", "deepslate_gold_ore", "nether_gold_ore"), NONE);
        add("gold_nugget", 1, 400, "Mine nether gold ore", b("nether_gold_ore"), b("zombified_piglin"));
        add("raw_iron", 2, 128, "Mine iron ore around Y 16 and in mountains", b("iron_ore", "deepslate_iron_ore"), NONE);
        add("iron_ingot", 2, 128, "Smelt iron ore, or kill iron golems", b("iron_ore", "deepslate_iron_ore"), b("iron_golem"));
        add("iron_block", 2, 14, "9 iron ingots", b("iron_ore", "deepslate_iron_ore"), NONE);
        add("coal", 1, 200, "Mine coal ore near the surface", b("coal_ore", "deepslate_coal_ore"), NONE);
        add("coal_block", 1, 22, "9 coal", b("coal_ore", "deepslate_coal_ore"), NONE);
        add("lapis_lazuli", 2, 150, "Mine lapis ore around Y 0", b("lapis_ore", "deepslate_lapis_ore"), NONE);
        add("lapis_block", 2, 16, "9 lapis", b("lapis_ore", "deepslate_lapis_ore"), NONE);
        add("redstone", 2, 250, "Mine redstone ore below Y 0", b("redstone_ore", "deepslate_redstone_ore"), NONE);
        add("redstone_block", 2, 27, "9 redstone", b("redstone_ore", "deepslate_redstone_ore"), NONE);
        add("raw_copper", 1, 300, "Mine copper ore, most in dripstone caves", b("copper_ore", "deepslate_copper_ore"), NONE);
        add("copper_ingot", 1, 300, "Smelt copper ore", b("copper_ore", "deepslate_copper_ore"), NONE);
        add("copper_block", 1, 33, "9 copper ingots", b("copper_ore", "deepslate_copper_ore"), NONE);
        add("quartz", 1, 400, "Mine nether quartz ore", b("nether_quartz_ore"), NONE);
        add("amethyst_shard", 2, 200, "Break amethyst clusters in geodes", b("amethyst_cluster"), NONE);
        add("obsidian", 2, 60, "Diamond pickaxe on obsidian; pour water on still lava", b("obsidian"), NONE);
        add("crying_obsidian", 3, 30, "Ruined portals, or barter with piglins", b("crying_obsidian"), b("piglin"));
        add("glowstone_dust", 2, 200, "Break glowstone on Nether ceilings", b("glowstone"), NONE);
        add("glowstone", 2, 50, "Silk Touch glowstone in the Nether", b("glowstone"), NONE);
        add("flint", 1, 300, "Dig gravel", b("gravel"), NONE);
        add("clay_ball", 1, 200, "Dig clay in rivers and lush caves", b("clay"), NONE);
        // Mobs.
        add("blaze_rod", 4, 60, "Kill blazes at a Nether fortress spawner", b("spawner"), b("blaze"));
        add("blaze_powder", 4, 120, "2 per blaze rod", b("spawner"), b("blaze"));
        add("breeze_rod", 5, 30, "Kill breezes in trial chambers", b("trial_spawner"), b("breeze"));
        add("ender_pearl", 3, 40, "Kill endermen (warped forests, the End)", NONE, b("enderman"));
        add("ender_eye", 4, 30, "Ender pearl and blaze powder", NONE, b("enderman", "blaze"));
        add("ghast_tear", 5, 10, "Kill ghasts over the Nether wastes", NONE, b("ghast"));
        add("shulker_shell", 6, 20, "Kill shulkers in End cities", b("purpur_block"), b("shulker"));
        add("shulker_box", 6, 10, "2 shulker shells and a chest", b("purpur_block"), b("shulker"));
        add("elytra", 7, 1, "Item frame on the ship of an End city", NONE, b("item_frame"));
        add("slime_ball", 3, 60, "Kill slimes in swamps and slime chunks", NONE, b("slime"));
        add("slime_block", 3, 7, "9 slime balls", NONE, b("slime"));
        add("magma_cream", 3, 40, "Kill magma cubes in basalt deltas", NONE, b("magma_cube"));
        add("gunpowder", 2, 60, "Kill creepers", NONE, b("creeper"));
        add("tnt", 2, 12, "5 gunpowder and 4 sand", b("sand"), b("creeper"));
        add("bone", 1, 80, "Kill skeletons", NONE, b("skeleton"));
        add("bone_block", 1, 9, "9 bone meal", NONE, b("skeleton"));
        add("string", 1, 100, "Kill spiders or shear cobwebs", b("cobweb"), b("spider", "cave_spider"));
        add("cobweb", 2, 100, "Shear cobwebs in mineshafts", b("cobweb"), NONE);
        add("spider_eye", 1, 40, "Kill spiders", NONE, b("spider", "cave_spider"));
        add("rotten_flesh", 1, 100, "Kill zombies", NONE, b("zombie", "husk", "drowned"));
        add("phantom_membrane", 3, 20, "Kill phantoms after three nights without sleep", NONE, b("phantom"));
        add("rabbit_foot", 3, 5, "Kill rabbits", NONE, b("rabbit"));
        add("ink_sac", 1, 40, "Kill squid", NONE, b("squid"));
        add("glow_ink_sac", 2, 30, "Kill glow squid in dark water", NONE, b("glow_squid"));
        add("prismarine_shard", 4, 60, "Kill guardians at an ocean monument", b("prismarine"), b("guardian"));
        add("prismarine_crystals", 4, 40, "Kill guardians at an ocean monument", b("sea_lantern"), b("guardian"));
        add("sea_lantern", 4, 15, "Silk Touch sea lanterns in ocean monuments", b("sea_lantern"), NONE);
        add("sponge", 6, 20, "Wet sponge rooms in ocean monuments; dry in a furnace", b("wet_sponge"), b("elder_guardian"));
        add("wet_sponge", 6, 20, "Sponge rooms in ocean monuments", b("wet_sponge"), b("elder_guardian"));
        add("nautilus_shell", 4, 5, "Kill drowned holding one, or fish", NONE, b("drowned"));
        add("trident", 7, 1, "Kill drowned holding a trident", NONE, b("drowned"));
        add("totem_of_undying", 6, 6, "Kill evokers in woodland mansions and raids", NONE, b("evoker"));
        add("wither_skeleton_skull", 6, 3, "Kill wither skeletons with Looting in fortresses", NONE, b("wither_skeleton"));
        add("turtle_scute", 4, 5, "Turtles grow up and drop them", NONE, b("turtle"));
        add("armadillo_scute", 3, 20, "Brush armadillos in savannas", NONE, b("armadillo"));
        add("goat_horn", 4, 3, "Goats ramming solid blocks in mountains", NONE, b("goat"));
        add("leather", 1, 40, "Kill cows", NONE, b("cow", "mooshroom", "horse", "llama"));
        add("beef", 1, 60, "Kill cows", NONE, b("cow"));
        add("porkchop", 1, 60, "Kill pigs", NONE, b("pig"));
        add("chicken", 1, 60, "Kill chickens", NONE, b("chicken"));
        add("mutton", 1, 60, "Kill sheep", NONE, b("sheep"));
        add("feather", 1, 60, "Kill chickens", NONE, b("chicken"));
        add("egg", 1, 60, "Chickens lay them", NONE, b("chicken"));
        add("honeycomb", 2, 30, "Shear full bee nests (light a campfire under them)", b("bee_nest", "beehive"), b("bee"));
        add("honey_bottle", 2, 30, "Glass bottle on full bee nests", b("bee_nest", "beehive"), b("bee"));
        add("experience_bottle", 4, 30, "Buy from cleric villagers", NONE, b("villager"));
        add("enchanted_book", 4, 10, "Librarian villager trades, or fishing", b("lectern"), b("villager"));
        add("name_tag", 5, 3, "Fishing, or chests in dungeons and mineshafts", b("spawner"), NONE);
        add("saddle", 4, 4, "Fishing, or chests in dungeons and fortresses", b("spawner"), NONE);
        add("echo_shard", 6, 10, "Chests in ancient cities (deep dark)", b("sculk_shrieker"), NONE);
        add("spawner", 6, 2, "Dungeons, mineshafts (cave spiders), fortresses (blazes); mine with Silk Touch where the server allows it", b("spawner"), NONE);
        add("trial_key", 4, 10, "Beat trial spawners in trial chambers", b("trial_spawner"), NONE);
        add("golden_apple", 3, 20, "8 gold ingots and an apple", b("gold_ore", "deepslate_gold_ore"), NONE);
        add("enchanted_golden_apple", 8, 1, "Chests in ruined portals, dungeons and ancient cities", b("crying_obsidian"), NONE);
        // Plants and farmable blocks.
        add("wheat", 1, 300, "Harvest wheat farms in villages, or plant seeds", b("wheat"), NONE);
        add("carrot", 1, 300, "Harvest carrot farms in villages", b("carrots"), NONE);
        add("potato", 1, 300, "Harvest potato farms in villages", b("potatoes"), NONE);
        add("sugar_cane", 1, 400, "Break sugar cane by rivers (leave the bottom)", b("sugar_cane"), NONE);
        add("pumpkin", 1, 120, "Pumpkin patches in grass and snow", b("pumpkin"), NONE);
        add("melon_slice", 1, 400, "Melons in jungles", b("melon"), NONE);
        add("melon", 1, 60, "Silk Touch melons in jungles", b("melon"), NONE);
        add("cactus", 1, 200, "Cactus in deserts and badlands", b("cactus"), NONE);
        add("bamboo", 1, 500, "Bamboo jungles", b("bamboo"), NONE);
        add("kelp", 1, 400, "Kelp forests in oceans", b("kelp", "kelp_plant"), NONE);
        add("cocoa_beans", 2, 150, "Cocoa pods on jungle trees", b("cocoa"), NONE);
        add("nether_wart", 2, 300, "Nether fortresses' soul sand gardens", b("nether_wart"), NONE);
        add("sweet_berries", 1, 200, "Berry bushes in taiga", b("sweet_berry_bush"), NONE);
        add("glow_berries", 2, 150, "Cave vines in lush caves", b("cave_vines", "cave_vines_plant"), NONE);
        add("chorus_fruit", 2, 200, "Chorus plants on the End islands", b("chorus_plant", "chorus_flower"), NONE);
        add("brown_mushroom", 1, 150, "Dark forests, swamps and the Nether", b("brown_mushroom"), NONE);
        add("red_mushroom", 1, 150, "Dark forests, swamps and the Nether", b("red_mushroom"), NONE);
        add("moss_block", 1, 300, "Lush caves", b("moss_block"), NONE);
        add("sand", 1, 600, "Deserts and beaches", b("sand"), NONE);
        add("red_sand", 1, 600, "Badlands", b("red_sand"), NONE);
        add("snowball", 1, 500, "Shovel snow", b("snow_block", "snow"), NONE);
        add("packed_ice", 2, 200, "Silk Touch in ice spikes and frozen oceans", b("packed_ice"), NONE);
        add("blue_ice", 3, 120, "Silk Touch in icebergs", b("blue_ice"), NONE);
        add("end_stone", 1, 400, "The End islands", b("end_stone"), NONE);
        add("sculk_catalyst", 5, 5, "Silk Touch in the deep dark", b("sculk_catalyst"), NONE);
        add("sculk_sensor", 5, 20, "Silk Touch in the deep dark", b("sculk_sensor"), NONE);
    }

    private ObtainGuide() {}

    /** The guide for an item id ("minecraft:diamond" or "diamond"), or null. */
    public static Guide of(String itemId) {
        String id = itemId.startsWith("minecraft:") ? itemId.substring(10) : itemId;
        Guide g = GUIDES.get(id);
        if (g != null) return g;
        if (id.endsWith("_log") || id.endsWith("_stem")) return new Guide(id, 1, 300, "Chop trees", List.of(id), NONE);
        if (id.endsWith("_wool")) return new Guide(id, 1, 100, "Shear sheep (dye white wool)", NONE, List.of("sheep"));
        if (id.endsWith("_leaves")) return new Guide(id, 1, 400, "Shear leaves", List.of(id), NONE);
        if (id.startsWith("music_disc_")) return new Guide(id, 6, 2, "A skeleton's arrow killing a creeper, or chests in ancient cities and trial chambers", NONE, List.of("creeper"));
        if (id.endsWith("_head") || id.endsWith("_skull")) return new Guide(id, 7, 1, "A charged creeper's blast kills the mob", NONE, List.of("creeper"));
        return null;
    }
}
