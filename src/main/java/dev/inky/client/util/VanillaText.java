package dev.inky.client.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Text as a client without mods would read it.
 *
 * <p>A server can find out which mods you have by putting a mod's translation key (or keybind
 * name) on a sign or an item and reading back what your game turned it into: a client without
 * the mod sends the key itself, a client with it sends the translation. Here every key that only
 * a mod translates, and every keybind a mod adds, is read the way the game without mods reads it.
 * Keys from vanilla and from server resource packs are left alone: an unmodded client knows those too.
 */
public final class VanillaText {

    /** A key nothing translates, so the fallback given with it is what shows. */
    private static final String MISSING = "inky.vanilla-text.missing";

    private static Set<String> vanillaKeys, modKeys;

    private VanillaText() {}

    /** {@code text} as a string, the way a client without mods resolves it. */
    public static String string(Component text) {
        return vanilla(text).getString();
    }

    /** A copy of {@code text} with every mod-only key and keybind replaced by what vanilla shows. */
    public static Component vanilla(Component text) {
        MutableComponent out = MutableComponent.create(contents(text.getContents())).setStyle(text.getStyle());
        for (Component sibling : text.getSiblings()) out.append(vanilla(sibling));
        return out;
    }

    private static ComponentContents contents(ComponentContents contents) {
        if (contents instanceof KeybindContents keybind) {
            // Vanilla shows the bound key only for its own keybinds; any other name it translates.
            if (vanillaKeys().contains(keybind.getName())) return contents;
            return contents(new TranslatableContents(keybind.getName(), null, TranslatableContents.NO_ARGS));
        }
        if (!(contents instanceof TranslatableContents t)) return contents;
        Object[] args = t.getArgs().clone();
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Component arg) args[i] = vanilla(arg);
        }
        if (!modOnly(t.getKey())) return new TranslatableContents(t.getKey(), t.getFallback(), args);
        // Without the mod: the fallback if there is one, else the key itself, filled in with the arguments.
        return new TranslatableContents(MISSING, t.getFallback() != null ? t.getFallback() : t.getKey(), args);
    }

    /** True for a key a mod translates and vanilla does not. */
    public static boolean modOnly(String key) {
        return modKeys().contains(key) && !vanillaKeys().contains(key);
    }

    private static synchronized Set<String> vanillaKeys() {
        if (vanillaKeys == null) {
            Set<String> keys = new HashSet<>();
            FabricLoader.getInstance().getModContainer("minecraft").flatMap(mc -> mc.findPath("assets/minecraft/lang/en_us.json"))
                .ifPresent(path -> readKeys(path, keys));
            vanillaKeys = keys;
        }
        return vanillaKeys;
    }

    private static synchronized Set<String> modKeys() {
        if (modKeys == null) {
            Set<String> keys = new HashSet<>();
            for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                if (mod.getMetadata().getId().equals("minecraft")) continue;
                for (Path root : mod.getRootPaths()) readModLang(root.resolve("assets"), keys);
            }
            modKeys = keys;
        }
        return modKeys;
    }

    /** Every key in {@code assets/<namespace>/lang/*.json} under this mod's root. */
    private static void readModLang(Path assets, Set<String> keys) {
        if (!Files.isDirectory(assets)) return;
        try (Stream<Path> namespaces = Files.list(assets)) {
            for (Path ns : namespaces.toList()) {
                Path lang = ns.resolve("lang");
                if (!Files.isDirectory(lang)) continue;
                try (Stream<Path> files = Files.list(lang)) {
                    for (Path file : files.toList()) {
                        if (file.getFileName().toString().endsWith(".json")) readKeys(file, keys);
                    }
                }
            }
        } catch (Exception e) {
            InkyClient.LOG.debug("VanillaText: could not list {}", assets, e);
        }
    }

    private static void readKeys(Path file, Set<String> keys) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            keys.addAll(json.keySet());
        } catch (Exception e) {
            InkyClient.LOG.debug("VanillaText: could not read {}", file, e);
        }
    }
}
