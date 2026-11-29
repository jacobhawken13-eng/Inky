package dev.inky.client.module.modules.render;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * BaseFinder's judgement, with no game classes so it is unit tested: what each sound and level
 * event means, how clues group into places, and how sure each place is.
 *
 * <p>Every clue has a kind ("chests", "piston sounds"), a weight and a category. A place's score
 * adds up its clues with diminishing returns per kind (forty chests are not forty times one), then
 * grows with the number of different categories: placed blocks, sounds, entities and terrain that
 * all point at one spot are much stronger than any one of them. Generated structures (villages,
 * mineshafts, trial chambers...) come with chests, beds and lights of their own, so a place with a
 * structure's marker blocks is marked as such and discounted.
 */
public final class BaseScoring {

    public enum Category {
        BLOCKS("placed blocks"), SOUNDS("sounds"), ENTITIES("entities"), TERRAIN("terrain"), LIGHT("hidden light"),
        ACTIVITY("live digging");
        public final String label;
        Category(String label) { this.label = label; }
    }

    /** Structures the world generates with player-like blocks in them. */
    public enum Structure {
        NONE(""), VILLAGE("a village"), DUNGEON("a dungeon"), MINESHAFT("a mineshaft"), TRIAL("a trial chamber"),
        ANCIENT_CITY("an ancient city"), MONUMENT("an ocean monument"), RUINED_PORTAL("a ruined portal"),
        STRONGHOLD("a stronghold"), END_CITY("an end city"), OUTPOST("a pillager outpost"), BASTION("a bastion"),
        FORTRESS("a nether fortress"), SHIPWRECK("a shipwreck"), TEMPLE("a temple"), MANSION("a woodland mansion"),
        IGLOO("an igloo"), RUINS("trail ruins");
        public final String label;
        Structure(String label) { this.label = label; }
    }

    /** One thing that hints at a base. {@code structure} is set when the clue is a structure's marker instead. */
    public record Clue(int x, int y, int z, Category category, String kind, double weight, Structure structure) {
        public static Clue of(int x, int y, int z, Category c, String kind, double weight) {
            return new Clue(x, y, z, c, kind, weight, Structure.NONE);
        }
        public static Clue marker(int x, int y, int z, Structure s) {
            return new Clue(x, y, z, Category.BLOCKS, s.label, 0, s);
        }
    }

    /** A place that may be a base. */
    public record Candidate(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int ax, int ay, int az,
                            double score, int confidence, Structure structure, List<String> reasons,
                            Set<Category> categories, int clues) {
        public String summary() {
            return String.join(", ", reasons);
        }
    }

    /** Clues closer than this across (in cells of this size, neighbours included) are one place. */
    static final int CELL = 16;

    private BaseScoring() {}

    // -- Grouping and scoring -------------------------------------------------------------------

    public static List<Candidate> candidates(List<Clue> clues) {
        record Cell(int x, int z) {}
        Map<Cell, Integer> index = new HashMap<>();
        List<List<Clue>> cells = new ArrayList<>();
        for (Clue c : clues) {
            Cell k = new Cell(Math.floorDiv(c.x(), CELL), Math.floorDiv(c.z(), CELL));
            Integer i = index.get(k);
            if (i == null) { i = cells.size(); index.put(k, i); cells.add(new ArrayList<>()); }
            cells.get(i).add(c);
        }
        int[] parent = new int[cells.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        for (Map.Entry<Cell, Integer> e : index.entrySet()) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                Integer j = index.get(new Cell(e.getKey().x() + dx, e.getKey().z() + dz));
                if (j != null) union(parent, e.getValue(), j);
            }
        }
        Map<Integer, List<Clue>> groups = new HashMap<>();
        for (int i = 0; i < cells.size(); i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).addAll(cells.get(i));
        List<Candidate> out = new ArrayList<>();
        for (List<Clue> g : groups.values()) {
            Candidate c = judge(g);
            if (c != null) out.add(c);
        }
        out.sort(Comparator.comparingDouble(Candidate::score).reversed());
        return out;
    }

    static Candidate judge(List<Clue> g) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, Double> weights = new HashMap<>();
        Map<String, Category> cats = new HashMap<>();
        Map<Structure, Integer> structures = new HashMap<>();
        double total = 0, sx = 0, sz = 0;
        for (Clue c : g) {
            if (c.structure() != Structure.NONE) {
                structures.merge(c.structure(), 1, Integer::sum);
                continue;
            }
            counts.merge(c.kind(), 1, Integer::sum);
            weights.merge(c.kind(), c.weight(), Math::max);
            cats.put(c.kind(), c.category());
            total += c.weight();
            sx += c.x() * c.weight();
            sz += c.z() * c.weight();
        }
        if (counts.isEmpty() || total <= 0) return null;

        // Each kind: the first three count in full, the rest less and less.
        Map<String, Double> parts = new HashMap<>();
        double score = 0;
        Set<Category> seen = EnumSet.noneOf(Category.class);
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            int n = e.getValue();
            double eff = n <= 3 ? n : 3 + 2 * Math.log(n - 2);
            double part = weights.get(e.getKey()) * eff;
            parts.put(e.getKey(), part);
            score += part;
            seen.add(cats.get(e.getKey()));
        }
        score *= 1 + 0.3 * (seen.size() - 1);

        Structure structure = Structure.NONE;
        int best = 0;
        for (Map.Entry<Structure, Integer> e : structures.entrySet()) {
            if (e.getValue() > best) { best = e.getValue(); structure = e.getKey(); }
        }
        if (structure != Structure.NONE) score *= 0.3;

        // Where: the weighted middle across, and the height most of the weight sits at.
        int mx = (int) Math.round(sx / total), mz = (int) Math.round(sz / total);
        List<Clue> real = g.stream().filter(c -> c.structure() == Structure.NONE).sorted(Comparator.comparingInt(Clue::y)).toList();
        double half = total / 2, run = 0;
        int my = real.get(0).y();
        for (Clue c : real) {
            run += c.weight();
            if (run >= half) { my = c.y(); break; }
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Clue c : real) {
            // A lone clue far off (a chest in a cave below) does not stretch the box.
            if (Math.abs(c.y() - my) > 16 || Math.hypot(c.x() - mx, c.z() - mz) > 40) continue;
            minX = Math.min(minX, c.x()); minY = Math.min(minY, c.y()); minZ = Math.min(minZ, c.z());
            maxX = Math.max(maxX, c.x()); maxY = Math.max(maxY, c.y()); maxZ = Math.max(maxZ, c.z());
        }
        if (minX == Integer.MAX_VALUE) { minX = maxX = mx; minY = maxY = my; minZ = maxZ = mz; }

        List<String> reasons = new ArrayList<>();
        counts.keySet().stream().sorted(Comparator.comparingDouble((String k) -> -parts.get(k))).limit(3)
            .forEach(k -> reasons.add(counts.get(k) > 1 ? k + " ×" + counts.get(k) : k));
        int confidence = confidence(score);
        return new Candidate(minX, minY, minZ, maxX, maxY, maxZ, mx, my, mz, score, confidence, structure,
            reasons, seen, real.size());
    }

    /** Score to a 0..100 confidence: 10 is about half sure, 30 nearly certain. */
    public static int confidence(double score) {
        return (int) Math.round(100 * (1 - Math.exp(-score / 14.0)));
    }

    // -- What sounds and events mean -------------------------------------------------------------

    /** A sound's meaning for base finding: its kind and weight, or null when it says nothing. */
    public record Meaning(String kind, double weight) {}

    public static Meaning sound(String id) {
        if (id == null) return null;
        String s = id.toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring(10);
        if (s.startsWith("block.beacon.")) return new Meaning("beacon hum", 6);
        if (s.startsWith("block.piston.")) return new Meaning("piston sounds", 2.5);
        if (s.startsWith("block.chest.") || s.startsWith("block.barrel.") || s.startsWith("block.ender_chest.")
            || s.startsWith("block.shulker_box.")) return new Meaning("containers opened", 3);
        if (s.contains("door.") || s.contains("trapdoor.") || s.contains("fence_gate.")) return new Meaning("doors used", 2);
        if (s.startsWith("block.respawn_anchor.")) return new Meaning("respawn anchor", 3);
        if (s.startsWith("block.note_block.")) return new Meaning("note blocks", 1.5);
        if (s.startsWith("block.lever.") || s.contains("button.click") || s.contains("pressure_plate.click")) return new Meaning("switches", 1.5);
        if (s.endsWith(".place") && s.startsWith("block.")) return new Meaning("blocks placed", 1.5);
        if (s.startsWith("block.bell.")) return new Meaning("bell rung", 0.5);
        if (s.startsWith("entity.villager.") || s.startsWith("entity.wandering_trader.")) return new Meaning("villagers heard", 0.5);
        if (s.startsWith("entity.iron_golem.")) return new Meaning("iron golems heard", 0.5);
        if (s.matches("entity\\.(zombie|skeleton|creeper|spider|enderman|witch|blaze|zombified_piglin|drowned|husk|stray|slime|magma_cube|guardian)\\.(hurt|death)"))
            return new Meaning("mob deaths", 0.4);
        if (s.matches("entity\\.(cow|sheep|chicken|pig|rabbit|goat|bee)\\.(ambient|hurt|death)")) return new Meaning("farm animals heard", 0.25);
        if (s.startsWith("entity.item_frame.")) return new Meaning("item frames used", 2);
        if (s.startsWith("entity.minecart.") || s.startsWith("block.rail")) return new Meaning("minecarts heard", 1);
        return null;
    }

    /** What a block says: a clue (kind and weight), a structure's marker, or null for nothing. */
    public record BlockMeaning(String kind, double weight, Structure structure) {}

    /**
     * Classifies a block by its id path ("ender_chest", "red_bed"), as found in a chunk. Weights
     * are higher for what only players make (a beacon, an enchanting table, shulker boxes) and low
     * for what villages and other structures also have (glass, torches, crafting tables).
     */
    public static BlockMeaning block(String path) {
        String p = path.startsWith("minecraft:") ? path.substring(10) : path;
        // Structure markers first.
        switch (p) {
            case "bell": return marker(Structure.VILLAGE);
            case "spawner": return marker(Structure.DUNGEON);
            case "trial_spawner", "vault": return marker(Structure.TRIAL);
            case "sculk_shrieker", "reinforced_deepslate": return marker(Structure.ANCIENT_CITY);
            case "prismarine_bricks", "dark_prismarine": return marker(Structure.MONUMENT);
            case "purpur_block", "purpur_pillar": return marker(Structure.END_CITY);
            case "end_portal_frame": return marker(Structure.STRONGHOLD);
            case "cobweb": return marker(Structure.MINESHAFT);
            case "gilded_blackstone": return marker(Structure.BASTION);
            case "nether_brick_fence": return marker(Structure.FORTRESS);
            case "crying_obsidian": return marker(Structure.RUINED_PORTAL);
            case "suspicious_sand", "suspicious_gravel": return marker(Structure.RUINS);
            default: break;
        }
        // Only players make these.
        switch (p) {
            case "beacon": return clue("beacon", 6);
            case "netherite_block", "diamond_block": return clue("valuable blocks", 5);
            case "conduit", "lodestone", "respawn_anchor": return clue(p.replace('_', ' '), 4);
            case "enchanting_table": return clue("enchanting table", 4);
            case "emerald_block", "crafter": return clue(p.replace('_', ' '), 3);
            case "ender_chest": return clue("ender chests", 3);
            case "jukebox": return clue("jukebox", 3);
            case "observer", "comparator": return clue("redstone parts", 3);
            case "hopper": return clue("hoppers", 2.5);
            case "iron_block": return clue("iron blocks", 2.5);
            case "brewing_stand": return clue("brewing stand", 2.5);
            case "repeater", "piston", "sticky_piston", "dropper", "daylight_detector", "target", "note_block": return clue("redstone parts", 2);
            case "redstone_lamp": return clue("redstone lamps", 2);
            case "dispenser": return clue("dispensers", 1.5);
            case "gold_block", "lapis_block", "redstone_block": return clue("ore blocks", 2);
            case "pearlescent_froglight", "verdant_froglight", "ochre_froglight": return clue("placed lights", 2);
            case "sea_lantern", "glowstone", "jack_o_lantern", "end_rod": return clue("placed lights", 1);
            case "lantern", "soul_lantern", "soul_torch", "soul_wall_torch": return clue("placed lights", 0.6);
            case "torch", "wall_torch", "redstone_torch", "redstone_wall_torch": return clue("torches", 0.3);
            case "campfire", "soul_campfire": return clue("campfire", 1);
            case "chest", "barrel": return clue("chests", 1);
            case "trapped_chest": return clue("chests", 1.5);
            case "crafting_table": return clue("crafting table", 1);
            case "furnace", "smoker", "blast_furnace": return clue("furnaces", 1);
            case "smithing_table", "grindstone", "stonecutter", "loom", "cartography_table", "fletching_table", "lectern":
                return clue("workstations", 1);
            case "composter", "cauldron", "water_cauldron", "lava_cauldron": return clue("workstations", 0.5);
            case "iron_door", "iron_trapdoor": return clue("iron doors", 1);
            case "iron_bars": return clue("iron bars", 0.3);
            case "obsidian": return clue("obsidian", 0.4);
            case "quartz_block", "smooth_quartz", "quartz_bricks", "quartz_pillar": return clue("quartz blocks", 0.5);
            case "hay_block": return clue("hay bales", 0.3);
            case "glass", "glass_pane": return clue("glass", 0.1);
            case "item_frame", "glow_item_frame": return null;
            default: break;
        }
        if (p.endsWith("shulker_box")) return clue("shulker boxes", 4);
        if (p.endsWith("_bed")) return clue("beds", 2);
        if (p.endsWith("_sign") || p.endsWith("_hanging_sign")) return clue("signs", 2.5);
        if (p.endsWith("_banner")) return clue("banners", 2);
        if (p.endsWith("anvil")) return clue("anvils", 3);
        if (p.endsWith("_glazed_terracotta")) return clue("glazed terracotta", 0.5);
        if (p.endsWith("_concrete")) return clue("concrete", 0.5);
        if (p.endsWith("_concrete_powder")) return clue("concrete", 0.3);
        if (p.endsWith("_stained_glass") || p.endsWith("_stained_glass_pane")) return clue("stained glass", 0.3);
        if (p.endsWith("_carpet")) return clue("carpets", 0.2);
        if (p.endsWith("_candle") || p.equals("candle")) return clue("candles", 1);
        return null;
    }

    private static BlockMeaning clue(String kind, double weight) {
        return new BlockMeaning(kind, weight, Structure.NONE);
    }

    private static BlockMeaning marker(Structure s) {
        return new BlockMeaning(s.label, 0, s);
    }

    /** A level event's meaning (LevelEvent ids), or null. */
    public static Meaning levelEvent(int type) {
        return switch (type) {
            case 1000, 1001, 1002 -> new Meaning("dispensers firing", 2);
            case 1010 -> new Meaning("jukebox", 3);
            case 1029, 1030, 1031 -> new Meaning("anvil used", 3);
            case 1035 -> new Meaning("brewing", 3);
            case 1042, 1043, 1044, 1049 -> new Meaning("workstations used", 2.5);
            case 1500 -> new Meaning("composter filled", 1);
            case 1502 -> new Meaning("redstone clock", 2);
            case 1505 -> new Meaning("bone meal used", 1);
            case 2001 -> new Meaning("blocks broken", 0.6);
            default -> null;
        };
    }

    // -- Union find -----------------------------------------------------------------------------

    private static int find(int[] p, int i) {
        while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }
}
