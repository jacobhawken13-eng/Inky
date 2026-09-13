package dev.inky.client.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Persists ClickGUI window placement to inky-gui.json so panels keep their position and open
 * state between sessions.
 */
public class GuiLayout {

    public static GuiLayout INSTANCE;

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("inky-gui.json");
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    // key -> {x, y, open(1/0)}
    private Map<String, int[]> positions = new HashMap<>();

    public GuiLayout() {
        INSTANCE = this;
    }

    public int[] get(String key) { return positions.get(key); }

    public void set(String key, int x, int y, boolean open) {
        positions.put(key, new int[]{ x, y, open ? 1 : 0 });
        save();
    }

    public void load() {
        if (!Files.exists(FILE)) return;
        try {
            Map<String, int[]> loaded = gson.fromJson(
                Files.readString(FILE), new TypeToken<HashMap<String, int[]>>() {}.getType());
            if (loaded != null) positions = loaded;
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to load GUI layout", e);
        }
    }

    public void save() {
        try {
            Files.writeString(FILE, gson.toJson(positions));
        } catch (Exception e) {
            InkyClient.LOG.error("Failed to save GUI layout", e);
        }
    }
}
