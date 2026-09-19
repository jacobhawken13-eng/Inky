package dev.inky.client.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import dev.inky.client.module.Module;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class Config {

    private static final Path CONFIG_DIR  = FabricLoader.getInstance().getConfigDir();
    private static final Path CONFIG_FILE = CONFIG_DIR.resolve("inky-client.json");

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /**
     * Set whenever something changes, cleared when the file is written.
     *
     * <p>The GUI used to call {@code save()} directly from slider and colour-picker drag
     * handlers, which serialised every module and did a synchronous disk write on the render
     * thread for every mouse-move event. Callers now mark the config dirty and the tick loop
     * flushes at most once per second.
     */
    private volatile boolean dirty;
    private long lastWrite;

    /** Minimum gap between automatic writes. */
    private static final long WRITE_INTERVAL_MS = 1000L;

    public void markDirty() { dirty = true; }

    /** Called once per client tick; writes only when something actually changed. */
    public void flushIfDirty() {
        if (!dirty) return;
        long now = System.currentTimeMillis();
        if (now - lastWrite < WRITE_INTERVAL_MS) return;
        lastWrite = now;
        dirty = false;
        writeTo(CONFIG_FILE);
    }

    /** Immediate write, for shutdown and explicit user actions. */
    public void save() {
        dirty = false;
        lastWrite = System.currentTimeMillis();
        writeTo(CONFIG_FILE);
    }

    public void load() { readFrom(CONFIG_FILE); }

    // -- Named profiles ---------------------------------------------------------

    private Path profilePath(String name) {
        String clean = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (clean.isEmpty()) clean = "unnamed";
        return CONFIG_DIR.resolve("inky-client-" + clean + ".json");
    }

    public boolean saveProfile(String name) {
        writeTo(profilePath(name));
        return true;
    }

    public boolean loadProfile(String name) {
        Path p = profilePath(name);
        if (!Files.exists(p)) return false;
        readFrom(p);
        save();
        return true;
    }

    public List<String> listProfiles() {
        List<String> names = new ArrayList<>();
        try (var stream = Files.list(CONFIG_DIR)) {
            stream.map(p -> p.getFileName().toString())
                  .filter(f -> f.startsWith("inky-client-") && f.endsWith(".json"))
                  .forEach(f -> names.add(f.substring("inky-client-".length(), f.length() - ".json".length())));
        } catch (IOException ignored) {}
        return names;
    }

    // -- Serialisation ----------------------------------------------------------

    private void writeTo(Path file) {
        JsonObject root = new JsonObject();
        for (Module module : InkyClient.MODULE_MANAGER.getModules()) {
            JsonObject modObj = new JsonObject();
            modObj.addProperty("enabled", module.isEnabled());
            modObj.addProperty("key", module.getKey());
            modObj.addProperty("hold", module.isHoldMode());
            for (Setting<?> setting : module.getSettings()) {
                if (setting instanceof BooleanSetting bs) {
                    modObj.addProperty(bs.getName(), bs.getValue());
                } else if (setting instanceof NumberSetting<?> ns) {
                    modObj.addProperty(ns.getName(), ns.getValue().doubleValue());
                } else if (setting instanceof ColorSetting cs) {
                    modObj.addProperty(cs.getName(), cs.getValue());
                } else if (setting instanceof EnumSetting<?> es) {
                    modObj.addProperty(es.getName(), es.getValue().name());
                }
            }
            root.add(module.getName(), modObj);
        }

        try {
            SafeFiles.writeString(file, gson.toJson(root));
        } catch (IOException e) {
            InkyClient.LOG.error("Failed to save config", e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void readFrom(Path file) {
        if (!Files.exists(file)) return;

        try {
            JsonObject root = gson.fromJson(Files.readString(file), JsonObject.class);
            if (root == null) return;
            for (Module module : InkyClient.MODULE_MANAGER.getModules()) {
                JsonObject modObj = root.getAsJsonObject(module.getName());
                if (modObj == null) continue;

                if (modObj.has("hold")) module.setHoldMode(modObj.get("hold").getAsBoolean());
                if (modObj.has("key"))  module.setKey(modObj.get("key").getAsInt());

                // Settings are restored BEFORE the enabled state, so onEnable runs against the
                // values the user saved rather than the defaults.
                for (Setting<?> setting : module.getSettings()) {
                    if (!modObj.has(setting.getName())) continue;
                    try {
                        if (setting instanceof BooleanSetting bs) {
                            bs.setValue(modObj.get(bs.getName()).getAsBoolean());
                        } else if (setting instanceof NumberSetting ns) {
                            ns.setValueRaw(modObj.get(ns.getName()).getAsDouble());
                        } else if (setting instanceof ColorSetting cs) {
                            cs.setValue(modObj.get(cs.getName()).getAsInt());
                        } else if (setting instanceof EnumSetting es) {
                            es.setValueByName(modObj.get(es.getName()).getAsString());
                        }
                    } catch (RuntimeException malformed) {
                        InkyClient.LOG.warn("Ignoring malformed value for {}.{}",
                                module.getName(), setting.getName());
                    }
                }

                // Apply the state in both directions. Only calling enable() meant a profile
                // could turn modules on but never off, so loading profile B left everything
                // profile A had enabled still running.
                boolean enabled = modObj.has("enabled") && modObj.get("enabled").getAsBoolean();
                try {
                    module.setEnabled(enabled && !module.isHoldMode()); // hold modules are momentary
                } catch (RuntimeException failed) {
                    // One module failing to switch on no longer stops every module after it loading.
                    InkyClient.LOG.error("Could not switch {} {} from the config", module.getName(), enabled ? "on" : "off", failed);
                }
            }
        } catch (Exception e) {
            // Kept before the next save (at most a second away) writes the defaults over it.
            SafeFiles.keepBroken(file, e);
        }
    }
}
