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

    /** Splits a message into words of letters and digits. */
    private static final Pattern WORD = Pattern.compile("[a-z0-9]+");

    /**
     * The anti-cheat named by a chat alert, or null.
     *
     * <p>Alerts lead with the anti-cheat's name ("Grim > ...", "[Vulcan] ...", "NCP: ..."), sometimes
     * after one tag such as "[AC]". So only the first two words are checked, and the message must
     * use alert wording. Player chat that merely mentions a name later on ("polar bears flagged")
     * does not count, and vanilla player chat ("&lt;name&gt; ...") is ignored outright.
     */
    public static Known matchAlert(String text) {
        if (text == null || text.isEmpty() || text.startsWith("<") || !ALERT_WORDS.matcher(text).find()) return null;
        var words = WORD.matcher(text.toLowerCase(Locale.ROOT));
        for (int i = 0; i < 2 && words.find(); i++) {
            String word = words.group();
            Known k = byId(word);
            if (k == null) {
                for (Known known : KNOWN) {
                    if (known.name().toLowerCase(Locale.ROOT).equals(word)) { k = known; break; }
                }
            }
            if (k != null) return k;
        }
        return null;
    }
}
