package dev.inky.client.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Saved locations, kept separately for each server (by address) or singleplayer world (by its save
 * folder), and tagged with their dimension. A name is unique within a dimension, so a Nether
 * "home" and an Overworld "home" are two waypoints. A waypoint can be hidden without deleting it.
 * Persisted to inky-waypoints.json.
 */
public final class WaypointManager {

    public static final WaypointManager INSTANCE = new WaypointManager();

    public record Waypoint(String name, int x, int y, int z, String dimension, int color, boolean death, boolean hidden) {
        Waypoint withHidden(boolean value) {
            return new Waypoint(name, x, y, z, dimension, color, death, value);
        }
    }

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-waypoints.json");
    private static final int[] COLORS = {
        0xFF7C5CFF, 0xFF33E6FF, 0xFF2BE05A, 0xFFFFD700, 0xFFFF9F43, 0xFFC080FF, 0xFF5CC8FF
    };
    public static final int DEATH_COLOR = 0xFFFF5C5C;

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<String, List<Waypoint>> byWorld = new LinkedHashMap<>();
    private boolean loaded;

    private WaypointManager() {}

    /** The singleplayer server {@link #singleKey} belongs to. */
    private static java.lang.ref.WeakReference<Object> singleFor = new java.lang.ref.WeakReference<>(null);
    private static String singleKey;

    /**
     * Identifies the current server or singleplayer world. Also names the world's folder of maps
     * and remembered ores, and keys remembered portals.
     *
     * <p>A singleplayer world is known by its save folder, which is unique. It used to be known by
     * its display name, so two worlds both called "New World" shared one set of waypoints, one map
     * and one ore memory. What was saved under the old name is carried over the first time
     * ({@link #carryOver}).
     */
    public static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        ServerData server = mc.getCurrentServer();
        if (server != null && server.ip != null) return "server:" + server.ip.toLowerCase(Locale.ROOT);
        var single = mc.getSingleplayerServer();
        if (single == null) return "unknown";
        if (singleFor.get() != single) {
            Path folder = single.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
            singleKey = "world:" + folder.getFileName();
            singleFor = new java.lang.ref.WeakReference<>(single);
            INSTANCE.carryOver(folder, "world:" + single.getWorldData().getLevelName(), singleKey);
        }
        return singleKey;
    }

    /**
     * Moves what was saved under a world's old, name-based key to its folder-based one: its
     * waypoints, its map and ore memory folder, and its remembered portals. Skipped when a world
     * with a folder of that very name exists, since the old data is then that world's (and the key
     * is unchanged for it), and when the new key already has data.
     */
    private void carryOver(Path folder, String oldKey, String newKey) {
        if (oldKey.equals(newKey)) return;
        String name = oldKey.substring("world:".length());
        try {
            Path saves = folder.getParent();
            if (saves != null && Files.isDirectory(saves.resolve(name))) return;
        } catch (java.nio.file.InvalidPathException ignored) {
            // A name that cannot be a folder cannot belong to another world's folder either.
        }

        ensureLoaded();
        if (!byWorld.containsKey(newKey) && byWorld.containsKey(oldKey)) {
            byWorld.put(newKey, byWorld.remove(oldKey));
            save();
            InkyClient.LOG.info("Waypoints of {} moved to {}", oldKey, newKey);
        }

        Path maps = FabricLoader.getInstance().getConfigDir().resolve("inky-map");
        Path from = maps.resolve(safeFolder(oldKey)), to = maps.resolve(safeFolder(newKey));
        if (Files.isDirectory(from) && !Files.exists(to)) {
            try {
                Files.move(from, to);
                InkyClient.LOG.info("Map and ore memory of {} moved to {}", oldKey, newKey);
            } catch (java.io.IOException e) {
                InkyClient.LOG.warn("Could not move the map of {} to {}", oldKey, newKey, e);
            }
        }

        var portals = dev.inky.client.module.modules.render.PortalPreview.INSTANCE;
        if (portals != null) portals.renameWorld(oldKey, newKey);
    }

    /** The folder name MapStore and OreMemory use for a world key. */
    private static String safeFolder(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    /** The current dimension id, such as minecraft:overworld. */
    public static String dimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? "" : mc.level.dimension().identifier().toString();
    }

    /** Waypoints of the current world, all dimensions, hidden ones included. */
    public List<Waypoint> current() {
        ensureLoaded();
        return Collections.unmodifiableList(new ArrayList<>(byWorld.getOrDefault(worldKey(), List.of())));
    }

    /** Waypoints of the current world in the dimension you are in, hidden ones included. */
    public List<Waypoint> inDimension() {
        String dim = dimension();
        List<Waypoint> out = new ArrayList<>();
        for (Waypoint w : current()) if (w.dimension().equals(dim)) out.add(w);
        return out;
    }

    /** Waypoints to draw: the current dimension, without hidden ones. */
    public List<Waypoint> visibleInDimension() {
        List<Waypoint> out = inDimension();
        out.removeIf(Waypoint::hidden);
        return out;
    }

    /**
     * The waypoint with this name (ignoring case) in the current world, or null. The one in the
     * dimension you are in comes first, as the same name can be used once in each dimension.
     */
    public Waypoint find(String name) {
        String dim = dimension();
        Waypoint elsewhere = null;
        for (Waypoint w : current()) {
            if (!w.name().equalsIgnoreCase(name)) continue;
            if (w.dimension().equals(dim)) return w;
            if (elsewhere == null) elsewhere = w;
        }
        return elsewhere;
    }

    /**
     * Adds or replaces (by name, ignoring case) a waypoint in the current world and dimension.
     * Only a waypoint of that name in this dimension is replaced: dying in the Nether used to
     * delete your Overworld "Death" waypoint, and a Nether "home" your Overworld one.
     */
    public Waypoint add(String name, int x, int y, int z, boolean death) {
        ensureLoaded();
        List<Waypoint> list = byWorld.computeIfAbsent(worldKey(), k -> new ArrayList<>());
        String dim = dimension();
        list.removeIf(w -> w.name().equalsIgnoreCase(name) && w.dimension().equals(dim));
        int color = death ? DEATH_COLOR : COLORS[Math.floorMod(list.size(), COLORS.length)];
        Waypoint wp = new Waypoint(name, x, y, z, dim, color, death, false);
        list.add(wp);
        save();
        return wp;
    }

    /**
     * Adds or replaces (by name, ignoring case, in that dimension) a waypoint in another dimension
     * of the current world, such as where a compass seen in the Overworld points in the Nether.
     */
    public Waypoint add(String name, int x, int y, int z, String dimension) {
        ensureLoaded();
        List<Waypoint> list = byWorld.computeIfAbsent(worldKey(), k -> new ArrayList<>());
        list.removeIf(w -> w.name().equalsIgnoreCase(name) && w.dimension().equals(dimension));
        Waypoint wp = new Waypoint(name, x, y, z, dimension, COLORS[Math.floorMod(list.size(), COLORS.length)], false, false);
        list.add(wp);
        save();
        return wp;
    }

    /** Adds a numbered waypoint at the player's feet. Returns null when not in a world. */
    public Waypoint addHere() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        List<Waypoint> list = current();
        int n = 1;
        while (true) {
            String candidate = "Waypoint " + n;
            if (list.stream().noneMatch(w -> w.name().equalsIgnoreCase(candidate))) break;
            n++;
        }
        var pos = mc.player.blockPosition();
        return add("Waypoint " + n, pos.getX(), pos.getY(), pos.getZ(), false);
    }

    /** Shows or hides one waypoint. Returns false when no waypoint has that name. */
    public boolean setHidden(String name, boolean hidden) {
        ensureLoaded();
        List<Waypoint> list = byWorld.get(worldKey());
        Waypoint target = find(name); // the one in this dimension first
        int i = list == null || target == null ? -1 : list.indexOf(target);
        if (i < 0) return false;
        if (target.hidden() != hidden) {
            list.set(i, target.withHidden(hidden));
            save();
        }
        return true;
    }

    /** Shows or hides every waypoint of the current world. */
    public void setAllHidden(boolean hidden) {
        ensureLoaded();
        List<Waypoint> list = byWorld.get(worldKey());
        if (list == null) return;
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).hidden() == hidden) continue;
            list.set(i, list.get(i).withHidden(hidden));
            changed = true;
        }
        if (changed) save();
    }

    /** Removes the waypoint {@link #find} gives for this name: the one in this dimension first. */
    public boolean remove(String name) {
        ensureLoaded();
        List<Waypoint> list = byWorld.get(worldKey());
        Waypoint target = find(name);
        if (list == null || target == null || !list.remove(target)) return false;
        save();
        return true;
    }

    /** Removes every waypoint of the current world. Returns how many were removed. */
    public int clear() {
        ensureLoaded();
        List<Waypoint> list = byWorld.remove(worldKey());
        if (list == null) return 0;
        save();
        return list.size();
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) return;
        try {
            JsonObject root = gson.fromJson(Files.readString(FILE), JsonObject.class);
            if (root == null) return;
            RuntimeException skipped = null;
            for (Map.Entry<String, JsonElement> world : root.entrySet()) {
                List<Waypoint> list = new ArrayList<>();
                if (!world.getValue().isJsonArray()) continue;
                for (JsonElement e : world.getValue().getAsJsonArray()) {
                    // One malformed waypoint loses only itself, not the whole file.
                    Waypoint w = parse(e);
                    if (w != null) list.add(w);
                    else skipped = new IllegalArgumentException("malformed waypoint in " + world.getKey() + ": " + e);
                }
                byWorld.put(world.getKey(), list);
            }
            if (skipped != null) SafeFiles.keepBroken(FILE, skipped); // the file as it was, before a save drops those
        } catch (Exception e) {
            // Could not be read as a whole: keep it before the next waypoint is saved over it, and
            // take back every waypoint up to the damage (a file cut off by a crash mid-save is fine
            // up to the cut).
            SafeFiles.keepBroken(FILE, e);
            byWorld.clear();
            int recovered = recoverUpToDamage();
            if (recovered > 0) {
                InkyClient.LOG.info("Recovered {} waypoints from the damaged file", recovered);
                InkyClient.NOTIFICATIONS.push("Recovered " + recovered + " waypoints from the damaged file", true);
            }
        }
    }

    /** Reads waypoints one by one until the file stops making sense. Returns how many it got. */
    private int recoverUpToDamage() {
        int count = 0;
        try (var reader = new com.google.gson.stream.JsonReader(new java.io.StringReader(Files.readString(FILE)))) {
            reader.setStrictness(com.google.gson.Strictness.LENIENT);
            reader.beginObject();
            while (reader.hasNext()) {
                String world = reader.nextName();
                List<Waypoint> list = byWorld.computeIfAbsent(world, k -> new ArrayList<>());
                reader.beginArray();
                while (reader.hasNext()) {
                    JsonElement e = com.google.gson.JsonParser.parseReader(reader);
                    Waypoint w = parse(e);
                    if (w != null) { list.add(w); count++; }
                }
                reader.endArray();
            }
        } catch (Exception damage) {
            // Reached the damage: everything before it is in.
        }
        return count;
    }

    /** One waypoint from the file, or null when the entry is malformed. */
    private static Waypoint parse(JsonElement e) {
        try {
            JsonObject o = e.getAsJsonObject();
            return new Waypoint(
                o.get("name").getAsString(),
                o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(),
                o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld",
                o.has("color") ? o.get("color").getAsInt() : COLORS[0],
                o.has("death") && o.get("death").getAsBoolean(),
                o.has("hidden") && o.get("hidden").getAsBoolean());
        } catch (RuntimeException bad) {
            return null;
        }
    }

    private void save() {
        JsonObject root = new JsonObject();
        for (Map.Entry<String, List<Waypoint>> world : byWorld.entrySet()) {
            JsonArray arr = new JsonArray();
            for (Waypoint w : world.getValue()) {
                JsonObject o = new JsonObject();
                o.addProperty("name", w.name());
                o.addProperty("x", w.x());
                o.addProperty("y", w.y());
                o.addProperty("z", w.z());
                o.addProperty("dimension", w.dimension());
                o.addProperty("color", w.color());
                o.addProperty("death", w.death());
                o.addProperty("hidden", w.hidden());
                arr.add(o);
            }
            root.add(world.getKey(), arr);
        }
        try {
            SafeFiles.writeString(FILE, gson.toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save waypoints", e);
        }
    }
}
