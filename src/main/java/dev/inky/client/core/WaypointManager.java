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
 * Saved locations, kept separately for each server (by address) or singleplayer world (by name),
 * and tagged with their dimension. A waypoint can be hidden without deleting it. Persisted to
 * inky-waypoints.json.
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

    /** Identifies the current server or singleplayer world. */
    public static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        ServerData server = mc.getCurrentServer();
        if (server != null && server.ip != null) return "server:" + server.ip.toLowerCase(Locale.ROOT);
        var single = mc.getSingleplayerServer();
        if (single != null) return "world:" + single.getWorldData().getLevelName();
        return "unknown";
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

    /** The waypoint with this name (ignoring case) in the current world, or null. */
    public Waypoint find(String name) {
        for (Waypoint w : current()) if (w.name().equalsIgnoreCase(name)) return w;
        return null;
    }

    /** Adds or replaces (by name, ignoring case) a waypoint in the current world and dimension. */
    public Waypoint add(String name, int x, int y, int z, boolean death) {
        ensureLoaded();
        List<Waypoint> list = byWorld.computeIfAbsent(worldKey(), k -> new ArrayList<>());
        list.removeIf(w -> w.name().equalsIgnoreCase(name));
        int color = death ? DEATH_COLOR : COLORS[Math.floorMod(list.size(), COLORS.length)];
        Waypoint wp = new Waypoint(name, x, y, z, dimension(), color, death, false);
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
        if (list == null) return false;
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).name().equalsIgnoreCase(name)) continue;
            if (list.get(i).hidden() != hidden) {
                list.set(i, list.get(i).withHidden(hidden));
                save();
            }
            return true;
        }
        return false;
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

    public boolean remove(String name) {
        ensureLoaded();
        List<Waypoint> list = byWorld.get(worldKey());
        if (list == null || !list.removeIf(w -> w.name().equalsIgnoreCase(name))) return false;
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
            for (Map.Entry<String, JsonElement> world : root.entrySet()) {
                List<Waypoint> list = new ArrayList<>();
                for (JsonElement e : world.getValue().getAsJsonArray()) {
                    JsonObject o = e.getAsJsonObject();
                    list.add(new Waypoint(
                        o.get("name").getAsString(),
                        o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(),
                        o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld",
                        o.has("color") ? o.get("color").getAsInt() : COLORS[0],
                        o.has("death") && o.get("death").getAsBoolean(),
                        o.has("hidden") && o.get("hidden").getAsBoolean()));
                }
                byWorld.put(world.getKey(), list);
            }
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to load waypoints", e);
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
            Files.writeString(FILE, gson.toJson(root));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save waypoints", e);
        }
    }
}
