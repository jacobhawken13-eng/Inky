package dev.inky.client.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;
import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Tracks friendly player names so combat and visual modules can avoid or specially mark them.
 * Names are stored lowercase and persisted to inky-friends.json.
 */
public class FriendManager {

    public static FriendManager INSTANCE;

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-friends.json");
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private final Set<String> friends = new LinkedHashSet<>();

    public FriendManager() {
        INSTANCE = this;
    }

    public boolean isFriend(Entity entity) {
        return entity instanceof Player p && isFriend(p.getName().getString());
    }

    public boolean isFriend(String name) {
        return friends.contains(name.toLowerCase(Locale.ROOT));
    }

    public boolean add(String name) {
        boolean changed = friends.add(name.toLowerCase(Locale.ROOT));
        if (changed) save();
        return changed;
    }

    public boolean remove(String name) {
        boolean changed = friends.remove(name.toLowerCase(Locale.ROOT));
        if (changed) save();
        return changed;
    }

    public Set<String> all() { return Collections.unmodifiableSet(friends); }

    public void load() {
        if (!Files.exists(FILE)) return;
        try {
            JsonArray arr = gson.fromJson(Files.readString(FILE), JsonArray.class);
            if (arr == null) return;
            friends.clear();
            arr.forEach(e -> friends.add(e.getAsString().toLowerCase(Locale.ROOT)));
        } catch (Exception e) {
            dev.inky.client.core.SafeFiles.keepBroken(FILE, e); // before the next save replaces it
        }
    }

    public void save() {
        JsonArray arr = new JsonArray();
        friends.forEach(f -> arr.add(new JsonPrimitive(f)));
        try {
            dev.inky.client.core.SafeFiles.writeString(FILE, gson.toJson(arr));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save friends", e);
        }
    }
}
