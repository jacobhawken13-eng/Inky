package dev.inky.client.module.modules.misc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import dev.inky.client.InkyClient;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Identifies the server anticheat from the command tree sent on join, since most register a
 * command under their own namespace.
 *
 * <p>Only works when that command is visible to you. Servers that gate it to operators will not
 * show it in the tree at all, so a negative result means nothing.
 */
public class AntiCheat extends Module {

    /** Name of the detected anticheat, or null. */
    public static String detected;

    private static final Map<String, String> SIGNATURES = new LinkedHashMap<>();
    static {
        SIGNATURES.put("grim", "Grim");
        SIGNATURES.put("grimac", "Grim");
        SIGNATURES.put("vulcan", "Vulcan");
        SIGNATURES.put("matrix", "Matrix");
        SIGNATURES.put("spartan", "Spartan");
        SIGNATURES.put("nocheatplus", "NoCheatPlus");
        SIGNATURES.put("ncp", "NoCheatPlus");
        SIGNATURES.put("intave", "Intave");
        SIGNATURES.put("polar", "Polar");
        SIGNATURES.put("verus", "Verus");
        SIGNATURES.put("karhu", "Karhu");
        SIGNATURES.put("themis", "Themis");
        SIGNATURES.put("kauri", "Kauri");
        SIGNATURES.put("aac", "AAC");
        SIGNATURES.put("anticheat", "AntiCheat");
    }

    private int ticks;
    private String notified;

    public AntiCheat() {
        super("AntiCheat Detect", "Detects the server anticheat from its commands", Category.MISC);
    }

    @Override protected void onEnable()  { reset(); }
    @Override protected void onDisable() { reset(); }
    @Override public void onWorldChanged() { reset(); }

    private void reset() { detected = null; notified = null; ticks = 0; }

    public void onEvent(TickEvent event) {
        if (mc.level == null || mc.getConnection() == null) { reset(); return; }
        if (ticks++ % 20 != 0) return;

        String found = scan(mc.getConnection().getCommands());
        detected = found;
        if (found != null && !found.equals(notified)) {
            notified = found;
            InkyClient.NOTIFICATIONS.push(found + " anticheat detected", false);
        }
    }

    private String scan(CommandDispatcher<?> dispatcher) {
        if (dispatcher == null) return null;
        for (CommandNode<?> node : dispatcher.getRoot().getChildren()) {
            String name = node.getName().toLowerCase(Locale.ROOT);
            String namespace = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
            String hit = SIGNATURES.get(namespace);
            if (hit == null) hit = SIGNATURES.get(name);
            if (hit != null) return hit;
        }
        return null;
    }
}
