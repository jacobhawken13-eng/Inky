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
import dev.inky.client.module.modules.render.BaseScoring.Candidate;
import dev.inky.client.module.modules.render.BaseScoring.Clue;
import dev.inky.client.module.modules.render.BaseScoring.Structure;
import dev.inky.client.ui.WorldTags;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RenderUtil;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.boat.ChestBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Finds places players live from everything the client can observe, scores them and shows the
 * likely ones in the world, on the World Map and as waypoints.
 *
 * <p>Clues come from five places, each with its own switch:
 * <ul>
 *   <li><b>Placed blocks</b> in every chunk you load: storage, workstations, beds, signs, redstone,
 *       placed lights, valuable blocks. Structure blocks (a village bell, a spawner, a trial vault)
 *       mark the place as generated instead.</li>
 *   <li><b>Sounds and events</b> from out of view: pistons, doors, chests opening, anvils, brewing,
 *       dispensers, mob deaths in a farm, a beacon's hum, blocks being broken.</li>
 *   <li><b>Entities</b>: item frames, armour stands, paintings, tamed or named or leashed animals,
 *       minecarts and boats, end crystals, villager trading halls, golems, packed animal pens.</li>
 *   <li><b>Terrain</b>: cut trees (a log stump with nothing above) and flattened ground.</li>
 *   <li><b>Hidden light</b> from LightLeak, stash and base finds from StashFinder, and things done
 *       near you by someone hidden, from Reveal, when those modules are on.</li>
 * </ul>
 * {@link BaseScoring} groups the clues into places and scores each. Clues are only ever read
 * from what the server already sent; nothing is requested.
 */
public class BaseFinder extends Module {

    public static BaseFinder INSTANCE;

    public final BooleanSetting useBlocks = register(new BooleanSetting("Placed Blocks",
        "Storage, workstations, beds, signs, redstone and lights in the chunks you load", true));
    public final BooleanSetting useSounds = register(new BooleanSetting("Sounds",
        "Pistons, doors, chests, anvils, mob farms and more, heard from out of view", true));
    public final BooleanSetting useEntities = register(new BooleanSetting("Entities",
        "Item frames, armour stands, tamed or named animals, minecarts, trading halls", true));
    public final BooleanSetting useTerrain = register(new BooleanSetting("Terrain",
        "Cut trees and flattened ground", true));
    public final BooleanSetting useOthers = register(new BooleanSetting("Other Modules",
        "Use LightLeak's hidden light, StashFinder's finds and Reveal's unseen activity when they are on", true));
    public final NumberSetting<Integer> minConfidence = register(new NumberSetting<>("Min Confidence",
        "Only show places at least this sure (0 to 100)", 50, 5, 100));
    public final BooleanSetting showStructures = register(new BooleanSetting("Show Structures",
        "Also show villages, dungeons and other generated places, dimmed", false));
    public final BooleanSetting highlight = register(new BooleanSetting("Highlight", "Outline each place in the world", true));
    public final BooleanSetting labels = register(new BooleanSetting("Labels", "One label per place with its reasons", true));
    public final NumberSetting<Integer> maxLabels = register(new NumberSetting<>("Max Labels",
        "Most labels at once; the rest become dots", 6, 1, 20));
    public final BooleanSetting addWaypoints = register(new BooleanSetting("Add Waypoints",
        "Add places this sure as waypoints, which also puts them on the World Map", true));
    public final NumberSetting<Integer> waypointConfidence = register(new NumberSetting<>("Waypoint Confidence",
        "How sure a place must be to become a waypoint", 75, 30, 100));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Say when a new likely base is found", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Outline colour", 0xFFFF6B6B));

    private static final int CHUNKS_PER_TICK = 2;
    /** Sounds and events are remembered this long. */
    private static final long EVENT_LIFE_MS = 15 * 60_000L;
    private static final double EVENT_RANGE = 96;

    /** Per chunk: the clues its blocks and terrain gave. */
    private final Long2ObjectOpenHashMap<List<Clue>> chunkClues = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet scanned = new LongOpenHashSet();
    private record Heard(Clue clue, long time) {}
    private final Deque<Heard> heard = new ArrayDeque<>();
    private List<Clue> entityClues = List.of();
    private List<Candidate> candidates = List.of();
    private final Set<Long> announced = new java.util.HashSet<>();
    private final Set<Long> waypointed = new java.util.HashSet<>();
    private String areaKey = "";
    private int ticks;

    private static Map<Block, BaseScoring.BlockMeaning> table;

    public BaseFinder() {
        super("BaseFinder", "Scores places players live from blocks, sounds, entities and terrain", Category.RENDER);
        INSTANCE = this;
        maxLabels.visibleWhen(labels::get);
        waypointConfidence.visibleWhen(addWaypoints::get);
        color.visibleWhen(highlight::get);
        useBlocks.onChanged(this::rescan);
        useTerrain.onChanged(this::rescan);
    }

    @Override protected void onEnable() { rescan(); }
    @Override protected void onDisable() { candidates = List.of(); }

    @Override
    public void onWorldChanged() {
        chunkClues.clear();
        scanned.clear();
        heard.clear();
        entityClues = List.of();
        candidates = List.of();
        areaKey = "";
    }

    private void rescan() {
        chunkClues.clear();
        scanned.clear();
    }

    /** Places found, best first, in this dimension; includes the ones below Min Confidence. */
    public List<Candidate> candidates() {
        return candidates;
    }

    /** The places the settings let through: what is drawn, on the map too. */
    public List<Candidate> shown() {
        List<Candidate> out = new ArrayList<>();
        for (Candidate c : candidates) {
            boolean structure = c.structure() != Structure.NONE;
            if (structure ? showStructures.get() : c.confidence() >= minConfidence.asInt()) out.add(c);
        }
        return out;
    }

    // -- Ticking -------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        String key = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        if (!key.equals(areaKey)) {
            onWorldChanged();
            areaKey = key;
        }
        ticks++;
        if (useBlocks.get() || useTerrain.get()) scanChunks();
        if (ticks % 100 == 0) {
            scanned.removeIf(k -> mc.level.getChunkSource().getChunk((int) (k >> 32), (int) k, ChunkStatus.FULL, false) == null);
            // Chunks close by are looked at again now and then: bases change while you watch.
            int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
            scanned.removeIf(k -> Math.abs((int) (k >> 32) - pcx) <= 2 && Math.abs((int) k - pcz) <= 2);
        }
        if (ticks % 40 == 0) {
            entityClues = useEntities.get() ? scanEntities() : List.of();
            long now = System.currentTimeMillis();
            while (!heard.isEmpty() && now - heard.peekFirst().time() > EVENT_LIFE_MS) heard.pollFirst();
            recompute();
        }
    }

    /** For the self-test: look at every loaded chunk and judge at once. */
    public void debugScanNow() {
        if (mc.player == null || mc.level == null) return;
        areaKey = WaypointManager.worldKey() + "|" + WaypointManager.dimension();
        rescan();
        for (int i = 0; i < 400; i++) scanChunks();
        entityClues = useEntities.get() ? scanEntities() : List.of();
        recompute();
    }

    private void scanChunks() {
        int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
        int radius = mc.options.renderDistance().get() + 1;
        int budget = CHUNKS_PER_TICK;
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    long k = chunkKey(pcx + dx, pcz + dz);
                    if (scanned.contains(k)) continue;
                    LevelChunk chunk = mc.level.getChunkSource().getChunk(pcx + dx, pcz + dz, ChunkStatus.FULL, false);
                    if (chunk == null || chunk.isEmpty()) continue;
                    scanned.add(k);
                    List<Clue> clues = new ArrayList<>();
                    if (useBlocks.get()) scanBlocks(chunk, clues);
                    if (useTerrain.get()) scanTerrain(chunk, clues);
                    if (clues.isEmpty()) chunkClues.remove(k); else chunkClues.put(k, clues);
                    if (--budget == 0) return;
                }
            }
        }
    }

    private static Map<Block, BaseScoring.BlockMeaning> table() {
        if (table == null) {
            Map<Block, BaseScoring.BlockMeaning> t = new IdentityHashMap<>();
            for (Block b : BuiltInRegistries.BLOCK) {
                BaseScoring.BlockMeaning m = BaseScoring.block(BuiltInRegistries.BLOCK.getKey(b).toString());
                if (m != null) t.put(b, m);
            }
            table = t;
        }
        return table;
    }

    /** Every clue block in the chunk; a few of one kind per chunk is plenty, so each kind is capped. */
    private void scanBlocks(LevelChunk chunk, List<Clue> out) {
        Map<Block, BaseScoring.BlockMeaning> t = table();
        Map<String, Integer> perKind = new HashMap<>();
        boolean overworld = mc.level.dimension() == Level.OVERWORLD;
        LevelChunkSection[] sections = chunk.getSections();
        int cx = chunk.getPos().x(), cz = chunk.getPos().z();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(st -> t.containsKey(st.getBlock()))) continue;
            int secY = chunk.getMinY() + si * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState st = section.getBlockState(x, y, z);
                BaseScoring.BlockMeaning m = t.get(st.getBlock());
                if (m == null) continue;
                // Glowstone and obsidian are everywhere in the Nether; end rods in the End.
                if (!overworld && (m.kind().equals("placed lights") || m.kind().equals("obsidian"))) continue;
                int bx = (cx << 4) + x, by = secY + y, bz = (cz << 4) + z;
                if (m.structure() != Structure.NONE) {
                    if (perKind.merge(m.kind(), 1, Integer::sum) <= 4) out.add(Clue.marker(bx, by, bz, m.structure()));
                    continue;
                }
                String kind = m.kind();
                double weight = m.weight();
                // A lit furnace means someone is smelting right now.
                if (kind.equals("furnaces") && st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT)) {
                    kind = "lit furnaces";
                    weight = 3;
                }
                if (perKind.merge(kind, 1, Integer::sum) > 24) continue;
                out.add(Clue.of(bx, by, bz, BaseScoring.Category.BLOCKS, kind, weight));
            }
        }
    }

    /** Cut trees (a log on the ground with nothing above it) and ground levelled flat. */
    private void scanTerrain(LevelChunk chunk, List<Clue> out) {
        if (mc.level.dimension() != Level.OVERWORLD) return;
        int cx = chunk.getPos().x() << 4, cz = chunk.getPos().z() << 4;
        Map<Integer, Integer> heights = new HashMap<>();
        int stumps = 0, water = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            heights.merge(top, 1, Integer::sum);
            p.set(cx + x, top, cz + z);
            BlockState surface = chunk.getBlockState(p);
            if (!surface.getFluidState().isEmpty()) water++;
            if (stumps < 6 && isStump(chunk, p, surface)) {
                stumps++;
                out.add(Clue.of(p.getX(), p.getY(), p.getZ(), BaseScoring.Category.TERRAIN, "cut trees", 0.6));
            }
        }
        // Nearly every column at one height, on land: levelled by hand (or a superflat world, see recompute).
        int mode = 0, modeY = 0;
        for (var e : heights.entrySet()) if (e.getValue() > mode) { mode = e.getValue(); modeY = e.getKey(); }
        if (mode >= 240 && water < 32) {
            out.add(Clue.of(cx + 8, modeY, cz + 8, BaseScoring.Category.TERRAIN, "flattened ground", 2));
        }
    }

    private boolean isStump(LevelChunk chunk, BlockPos.MutableBlockPos top, BlockState surface) {
        if (!surface.is(net.minecraft.tags.BlockTags.LOGS)) return false;
        BlockState below = chunk.getBlockState(top.below());
        if (!below.is(net.minecraft.tags.BlockTags.DIRT)) return false;
        // A real tree keeps its leaves; a stump left by a player has none near its top.
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 1; dy <= 4; dy++) {
            BlockState s = mc.level.getBlockState(top.offset(dx, dy, dz));
            if (s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(net.minecraft.tags.BlockTags.LOGS)) return false;
        }
        return true;
    }

    private List<Clue> scanEntities() {
        List<Clue> out = new ArrayList<>();
        double r = (mc.options.renderDistance().get() + 1) * 16.0;
        AABB area = mc.player.getBoundingBox().inflate(r, 384, r);
        List<Villager> villagers = new ArrayList<>();
        Map<String, List<Entity>> animals = new HashMap<>();
        List<IronGolem> golems = new ArrayList<>();
        for (Entity e : mc.level.getEntities((Entity) null, area, e -> !(e instanceof Player))) {
            BlockPos b = e.blockPosition();
            String kind = null;
            double w = 0;
            if (e instanceof ItemFrame frame) {
                boolean full = !frame.getItem().isEmpty();
                kind = full ? "item frames with items" : "item frames";
                w = full ? 2 : 1;
            } else if (e instanceof ArmorStand stand) {
                boolean dressed = stand.hasItemInSlot(EquipmentSlot.CHEST) || stand.hasItemInSlot(EquipmentSlot.HEAD);
                kind = dressed ? "armour stands with armour" : "armour stands";
                w = dressed ? 3 : 2;
            } else if (e instanceof Painting) {
                kind = "paintings"; w = 1.5;
            } else if (e instanceof EndCrystal && mc.level.dimension() != Level.END) {
                kind = "end crystals"; w = 3;
            } else if (e instanceof MinecartChest) {
                kind = "chest minecarts"; w = 0.3; // mineshafts have these
            } else if (e instanceof AbstractMinecart) {
                kind = "minecarts"; w = 1.5;
            } else if (e instanceof ChestBoat) {
                kind = "boats"; w = 1.5;
            } else if (e instanceof AbstractBoat) {
                kind = "boats"; w = 0.8;
            } else if (e instanceof SnowGolem) {
                kind = "snow golems"; w = 2;
            } else if (e instanceof Villager v) {
                villagers.add(v);
            } else if (e instanceof IronGolem g) {
                golems.add(g);
            }
            if (e instanceof TamableAnimal t && t.isTame() || e instanceof AbstractHorse h && h.isTamed()) {
                kind = "tamed animals"; w = 3;
            } else if (e.hasCustomName() && !(e instanceof ArmorStand) && kind == null) {
                kind = "named mobs"; w = 2.5;
            } else if (e instanceof Leashable l && l.isLeashed() && kind == null) {
                kind = "leashed animals"; w = 2;
            }
            if (e instanceof Animal a && kind == null) {
                animals.computeIfAbsent(a.getType().getDescriptionId(), k -> new ArrayList<>()).add(a);
            }
            if (kind != null) out.add(Clue.of(b.getX(), b.getY(), b.getZ(), BaseScoring.Category.ENTITIES, kind, w));
        }
        // Crowds: many villagers packed close is a trading hall; many animals of one kind a pen;
        // several iron golems in one spot a farm. Wild ones spread out.
        crowd(villagers, 6, 6, "villager trading hall", 5, out);
        for (List<Entity> list : animals.values()) crowd(list, 10, 6, "packed animal pen", 3, out);
        crowd(golems, 3, 4, "iron farm", 4, out);
        return out;
    }

    private static void crowd(List<? extends Entity> list, int need, double radius, String kind, double weight, List<Clue> out) {
        if (list.size() < need) return;
        Set<Entity> used = new java.util.HashSet<>();
        for (Entity e : list) {
            if (used.contains(e)) continue;
            List<Entity> near = new ArrayList<>();
            for (Entity o : list) if (!used.contains(o) && o.distanceTo(e) <= radius) near.add(o);
            if (near.size() < need) continue;
            used.addAll(near);
            BlockPos b = e.blockPosition();
            out.add(Clue.of(b.getX(), b.getY(), b.getZ(), BaseScoring.Category.ENTITIES, kind, weight));
        }
    }

    // -- Sounds and level events (ClientPacketListenerMixin) -------------------------------------

    public void onSound(String id, double x, double y, double z) {
        if (!isEnabled() || !useSounds.get() || mc.player == null) return;
        BaseScoring.Meaning m = BaseScoring.sound(id);
        if (m != null) hear(m, BlockPos.containing(x, y, z));
    }

    public void onLevelEvent(int type, BlockPos pos) {
        if (!isEnabled() || !useSounds.get() || mc.player == null || pos == null) return;
        BaseScoring.Meaning m = BaseScoring.levelEvent(type);
        if (m != null) hear(m, pos);
    }

    private void hear(BaseScoring.Meaning m, BlockPos pos) {
        // Your own doing is no clue: what you click right next to you.
        if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) < 36) return;
        if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) > EVENT_RANGE * EVENT_RANGE) return;
        heard.addLast(new Heard(Clue.of(pos.getX(), pos.getY(), pos.getZ(), BaseScoring.Category.SOUNDS, m.kind(), m.weight()),
            System.currentTimeMillis()));
        while (heard.size() > 3000) heard.pollFirst();
    }

    // -- Judging -------------------------------------------------------------------------------

    private void recompute() {
        List<Clue> all = new ArrayList<>();
        int flat = 0;
        for (List<Clue> list : chunkClues.values()) {
            for (Clue c : list) if (c.kind().equals("flattened ground")) flat++;
            all.addAll(list);
        }
        // Flat almost everywhere is a superflat world or a desert, not levelling: drop it then.
        if (flat > 12 && flat * 3 > chunkClues.size()) all.removeIf(c -> c.kind().equals("flattened ground"));
        all.addAll(entityClues);
        for (Heard h : heard) all.add(h.clue());
        if (useOthers.get()) addOthers(all);
        candidates = BaseScoring.candidates(all);
        report();
    }

    /** What the other finders already know, as clues. */
    private void addOthers(List<Clue> all) {
        LightLeak leak = LightLeak.INSTANCE;
        if (leak != null && leak.isEnabled()) {
            for (LeakAnalysis.Finding f : leak.findings()) {
                if (f.natural() || f.score() < 45) continue;
                all.add(Clue.of(f.ax(), f.ay(), f.az(), BaseScoring.Category.LIGHT, f.reason(), f.score() / 15.0));
            }
        }
        StashFinder stash = StashFinder.INSTANCE;
        if (stash != null && stash.isEnabled()) {
            for (StashFinder.Find f : stash.current()) {
                BlockPos c = f.centre();
                all.add(Clue.of(c.getX(), c.getY(), c.getZ(), BaseScoring.Category.BLOCKS,
                    f.kind() == StashFinder.Kind.STASH ? "StashFinder stash" : "StashFinder base", 6));
            }
        }
        DigRadar radar = DigRadar.INSTANCE;
        if (radar != null && radar.isEnabled()) {
            for (DigSites.Site s : radar.sites()) {
                double w = s.kind() == DigSites.Kind.BASE ? 8 : s.kind() == DigSites.Kind.BUILDING ? 3 : 1.5;
                String kind = s.kind() == DigSites.Kind.BASE ? "underground base being worked on"
                    : s.kind() == DigSites.Kind.BUILDING ? "building underground" : "digging underground";
                all.add(Clue.of(s.cx(), s.minY(), s.cz(), BaseScoring.Category.ACTIVITY, kind, w));
                s.notable().forEach((k, v) -> {
                    for (int i = 0; i < Math.min(v, 6); i++) all.add(Clue.of(s.cx(), s.minY(), s.cz(), BaseScoring.Category.BLOCKS, k + " placed deep", 2));
                });
            }
        }
        Reveal reveal = Reveal.INSTANCE;
        if (reveal != null && reveal.isEnabled()) {
            for (Reveal.Ghost g : reveal.recentGhosts()) {
                all.add(Clue.of(g.pos().getX(), g.pos().getY(), g.pos().getZ(), BaseScoring.Category.SOUNDS, "unseen activity", 2));
            }
        }
    }

    private void report() {
        for (Candidate c : candidates) {
            if (c.structure() != Structure.NONE) continue;
            long key = BlockPos.asLong(c.ax() >> 5, 0, c.az() >> 5);
            if (c.confidence() >= Math.max(60, minConfidence.asInt()) && announced.add(key)) {
                int dist = (int) Math.round(Math.sqrt(mc.player.blockPosition().distSqr(new BlockPos(c.ax(), c.ay(), c.az()))));
                InkyClient.LOG.info("BaseFinder: {}% at {} {} {} ({} m): {}", c.confidence(), c.ax(), c.ay(), c.az(), dist, c.summary());
                if (notify.get()) {
                    InkyClient.NOTIFICATIONS.push("Likely base (" + c.confidence() + "%) at " + c.ax() + ", " + c.az()
                        + ", " + dist + " m: " + c.summary(), true);
                }
            }
            if (addWaypoints.get() && c.confidence() >= waypointConfidence.asInt() && waypointed.add(key) && !nearWaypoint(c)) {
                WaypointManager.INSTANCE.add(nextName(), c.ax(), c.ay() + 1, c.az(), false);
            }
        }
    }

    private static boolean nearWaypoint(Candidate c) {
        for (WaypointManager.Waypoint w : WaypointManager.INSTANCE.inDimension()) {
            long dx = w.x() - c.ax(), dz = w.z() - c.az();
            if (dx * dx + dz * dz <= 32 * 32) return true;
        }
        return false;
    }

    private static String nextName() {
        int n = 1;
        while (WaypointManager.INSTANCE.find("Base? " + n) != null) n++;
        return "Base? " + n;
    }

    // -- Drawing -------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (!highlight.get() || mc.player == null) return;
        List<Candidate> list = shown();
        if (list.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> sure = new ArrayList<>(), dim = new ArrayList<>();
        for (Candidate c : list) {
            AABB box = new AABB(c.minX(), c.minY(), c.minZ(), c.maxX() + 1, c.maxY() + 1, c.maxZ() + 1)
                .inflate(0.5).move(-cam.x, -cam.y, -cam.z);
            (c.structure() == Structure.NONE ? sure : dim).add(box);
        }
        float[] col = RenderUtil.rgba(color.argb(), 1f);
        if (!sure.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), sure, col[0], col[1], col[2], col[3]);
        if (!dim.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), dim, col[0], col[1], col[2], col[3] * 0.3f);
    }

    /** One label per place, de-overlapped; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !labels.get() || mc.player == null) return;
        List<WorldTags.Tag> tags = new ArrayList<>();
        DigRadar radar = DigRadar.INSTANCE;
        boolean radarLabels = radar != null && radar.isEnabled() && radar.labels.get();
        for (Candidate c : shown()) {
            // DigRadar already labels a place it saw being dug: one label per place.
            if (radarLabels && radar.sites().stream().anyMatch(s -> s.cx() >= c.minX() - 8 && s.cx() <= c.maxX() + 8
                && s.cz() >= c.minZ() - 8 && s.cz() <= c.maxZ() + 8)) continue;
            tags.add(tag(c));
        }
        WorldTags.draw(g, tags, maxLabels.asInt());
    }

    private WorldTags.Tag tag(Candidate c) {
        boolean structure = c.structure() != Structure.NONE;
        String title = structure ? "Probably " + c.structure().label : c.confidence() >= 75 ? "Likely base" : "Possible base";
        int chip = structure ? Palette.TEXT_MID : c.confidence() >= 75 ? Palette.accent : Palette.WARN;
        String detail = c.summary() + "  ·  " + c.categories().size() + (c.categories().size() == 1 ? " kind of clue" : " kinds of clues");
        Vec3 anchor = new Vec3((c.minX() + c.maxX() + 1) / 2.0, c.maxY() + 2.0, (c.minZ() + c.maxZ() + 1) / 2.0);
        return new WorldTags.Tag(anchor, c.confidence() + "%", chip, title, detail, structure ? Palette.TEXT_LO : color.argb(), c.score());
    }

    /** One line per shown place, for the .bases command. */
    public List<String> describe() {
        List<String> out = new ArrayList<>();
        for (Candidate c : shown()) {
            int dist = mc.player == null ? 0 : (int) Math.round(Math.sqrt(mc.player.blockPosition().distSqr(new BlockPos(c.ax(), c.ay(), c.az()))));
            out.add(String.format(Locale.ROOT, "%d%% %s at %d %d %d (%d m): %s", c.confidence(),
                c.structure() != Structure.NONE ? "probably " + c.structure().label : "base", c.ax(), c.ay(), c.az(), dist, c.summary()));
        }
        return out;
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    @Override
    public String getInfo() {
        long n = shown().stream().filter(c -> c.structure() == Structure.NONE).count();
        return n == 0 ? null : Long.toString(n);
    }
}
