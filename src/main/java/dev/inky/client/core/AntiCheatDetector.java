package dev.inky.client.core;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Recognises server-side anti-cheat plugins from what the client can see.
 *
 * <p>Two signals are used:
 * <ul>
 *   <li><b>Commands.</b> The server sends every command you may run. Anti-cheats register their
 *       own (for example {@code /grim}, {@code /vulcan}), and namespaced entries such as
 *       {@code grimac:grim} name the plugin even when the short name is hidden.</li>
 *   <li><b>Chat alerts.</b> Staff-style alerts such as "Grim > player failed Simulation" name the
 *       anti-cheat and use words like failed, flagged or VL.</li>
 * </ul>
 * Neither can prove a server has no anti-cheat: staff-only commands are never sent to normal
 * players and alerts only reach players allowed to see them.
 */
public final class AntiCheatDetector {

    /** One known anti-cheat: its display name and the command or plugin names it registers. */
    public record Known(String name, Set<String> ids) {}

    public static final List<Known> KNOWN = List.of(
        new Known("Grim", Set.of("grim", "grimac")),
        new Known("Vulcan", Set.of("vulcan")),
        new Known("Matrix", Set.of("matrix")),
        new Known("NoCheatPlus", Set.of("ncp", "nocheatplus")),
        new Known("Spartan", Set.of("spartan")),
        new Known("AAC", Set.of("aac", "advancedanticheat")),
        new Known("Intave", Set.of("intave")),
        new Known("Polar", Set.of("polar")),
        new Known("Karhu", Set.of("karhu")),
        new Known("Verus", Set.of("verus")),
        new Known("Themis", Set.of("themis")),
        new Known("Negativity", Set.of("negativity")),
        new Known("GodsEye", Set.of("godseye")),
        new Known("Horizon", Set.of("horizon")),
        new Known("Kauri", Set.of("kauri")),
        new Known("Vortex", Set.of("vortex")),
        new Known("Wraith", Set.of("wraith")),
        new Known("Hawk", Set.of("hawk", "hawkac")),
        new Known("Sparky", Set.of("sparky")),
        new Known("FoxAddition", Set.of("foxaddition")),
        new Known("LightAntiCheat", Set.of("lightanticheat", "lac")),
        new Known("SoaromaAC", Set.of("soaromaac", "soaroma")),
        new Known("Reflex", Set.of("reflex")),
        new Known("Artemis", Set.of("artemis")),
        new Known("Iris", Set.of("iris")),
        new Known("Anticheat", Set.of("anticheat", "anticheatreloaded", "acr"))
    );

    /** Every recognised id, for the {@code .plugins} command. */
    public static final Set<String> ALL_IDS = KNOWN.stream()
        .flatMap(k -> k.ids().stream())
        .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Words anti-cheat alerts use when reporting a player. */
    private static final Pattern ALERT_WORDS = Pattern.compile(
        "\\b(failed|flagged|flag|suspected|detected|violation|violations|vl|x\\d+)\\b", Pattern.CASE_INSENSITIVE);

    private AntiCheatDetector() {}

    /** The anti-cheat that owns this command id, or null. */
    public static Known byId(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        for (Known k : KNOWN) if (k.ids().contains(lower)) return k;
        return null;
    }

    /** The first known anti-cheat found among the commands the server sent, or null. */
    public static Known scanCommands(ClientPacketListener connection) {
        if (connection == null) return null;
        for (CommandNode<?> node : connection.getCommands().getRoot().getChildren()) {
            String name = node.getName().toLowerCase(Locale.ROOT);
            int colon = name.indexOf(':');
            Known k = byId(colon > 0 ? name.substring(colon + 1) : name);
            if (k == null && colon > 0) k = byId(name.substring(0, colon));
            if (k != null) return k;
        }
        return null;
    }

    /** Number of top-level commands, so callers can rescan when the server updates the list. */
    public static int commandCount(ClientPacketListener connection) {
        return connection == null ? 0 : connection.getCommands().getRoot().getChildren().size();
    }

    /**
     * The anti-cheat named by a chat alert, or null. The message must name a known anti-cheat as
     * a whole word near its start and use alert wording, so ordinary chat mentioning a name does
     * not count.
     */
    public static Known matchAlert(String text) {
        if (text == null || text.isEmpty() || !ALERT_WORDS.matcher(text).find()) return null;
        String head = text.length() > 48 ? text.substring(0, 48) : text;
        String lower = head.toLowerCase(Locale.ROOT);
        for (Known k : KNOWN) {
            for (String id : k.ids()) {
                if (id.length() < 4) continue; // too short to trust inside free text (ac, lac, acr)
                if (Pattern.compile("(^|[^a-z0-9])" + Pattern.quote(id) + "([^a-z0-9]|$)").matcher(lower).find()) return k;
            }
            String display = k.name().toLowerCase(Locale.ROOT);
            if (Pattern.compile("(^|[^a-z0-9])" + Pattern.quote(display) + "([^a-z0-9]|$)").matcher(lower).find()) return k;
        }
        return null;
    }
}
