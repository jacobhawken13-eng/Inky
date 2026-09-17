package dev.inky.client.core;

import com.mojang.brigadier.tree.CommandNode;
import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import dev.inky.client.module.Module;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.TreeSet;

/**
 * Chat-prefix command system. Any chat message starting with "." is intercepted and handled
 * locally, never sent to the server.
 */
public class CommandManager {

    private static final String PREFIX = ".";

    private final Minecraft mc = Minecraft.getInstance();

    public void init() {
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith(PREFIX)) return true;
            handle(message.substring(PREFIX.length()).trim());
            return false;
        });
    }

    private void handle(String input) {
        if (input.isEmpty()) return;
        String[] args = input.split("\\s+");
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "toggle" -> toggle(args);
            case "set"    -> set(args);
            case "list"   -> list();
            case "friend" -> friend(args);
            case "profile"-> profile(args);
            case "search" -> search(args);
            case "waypoint", "wp" -> waypoint(args);
            case "plugins", "pl" -> plugins();
            case "baritone", "b" -> baritone(args, input);
            case "rewind" -> {
                var rewind = dev.inky.client.module.modules.movement.Rewind.INSTANCE;
                if (rewind == null || !rewind.isEnabled()) msg("&cTurn on Rewind first, so it can record your path");
                else rewind.rewind();
            }
            case "help"   -> help();
            default       -> msg("&cUnknown command &f" + args[0] + "&c. Try &f.help");
        }
    }

    private void toggle(String[] args) {
        if (args.length < 2) { msg("&cUsage: &f.toggle <module>"); return; }
        Module m = InkyClient.MODULE_MANAGER.getByName(args[1]);
        if (m == null) { msg("&cNo module named &f" + args[1]); return; }
        m.toggle();
        InkyClient.CONFIG.markDirty();
        InkyClient.NOTIFICATIONS.push(m.getName() + (m.isEnabled() ? " enabled" : " disabled"), m.isEnabled());
        msg("&b" + m.getName() + " &7" + (m.isEnabled() ? "&aenabled" : "&cdisabled"));
    }

    private void set(String[] args) {
        if (args.length < 4) { msg("&cUsage: &f.set <module> <setting> <value>"); return; }
        Module m = InkyClient.MODULE_MANAGER.getByName(args[1]);
        if (m == null) { msg("&cNo module named &f" + args[1]); return; }

        Setting<?> target = null;
        for (Setting<?> s : m.getSettings()) {
            if (s.getName().replace(" ", "").equalsIgnoreCase(args[2].replace(" ", ""))) { target = s; break; }
        }
        if (target == null) { msg("&cNo setting &f" + args[2] + " &con &f" + m.getName()); return; }

        String value = args[3];
        // Every branch reports its own outcome. The old version printed success unconditionally,
        // so a bad enum name or any colour setting silently did nothing and still said "set".
        if (target instanceof BooleanSetting bs) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                msg("&cExpected true or false, got &f" + value); return;
            }
            bs.setValue(Boolean.parseBoolean(value));
        } else if (target instanceof NumberSetting<?> ns) {
            try {
                double parsed = Double.parseDouble(value);
                if (parsed < ns.getMin() || parsed > ns.getMax()) {
                    msg("&7Clamped to range &f" + ns.getMin() + "&7..&f" + ns.getMax());
                }
                ns.setValueRaw(parsed);
            } catch (NumberFormatException e) {
                msg("&cInvalid number: &f" + value); return;
            }
        } else if (target instanceof EnumSetting<?> es) {
            if (!es.setValueByName(value)) {
                StringBuilder options = new StringBuilder();
                for (Enum<?> c : es.constants()) {
                    if (options.length() > 0) options.append(", ");
                    options.append(c.name());
                }
                msg("&cNo such option &f" + value + "&c. Valid: &f" + options);
                return;
            }
        } else if (target instanceof ColorSetting cs) {
            Integer parsed = parseColor(value);
            if (parsed == null) { msg("&cExpected a colour like &fRRGGBB &cor &fAARRGGBB"); return; }
            cs.setValue(parsed);
        } else {
            msg("&cSetting type not supported from chat.");
            return;
        }

        InkyClient.CONFIG.markDirty();
        msg("&b" + m.getName() + " &7" + target.getName() + " &f= &a" + value);
    }

    /** Accepts RRGGBB or AARRGGBB, with or without a leading hash. */
    private static Integer parseColor(String raw) {
        String s = raw.startsWith("#") ? raw.substring(1) : raw;
        if (s.length() != 6 && s.length() != 8) return null;
        try {
            long v = Long.parseLong(s, 16);
            return s.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void friend(String[] args) {
        if (args.length < 2) { msg("&cUsage: &f.friend <add|remove|list> [name]"); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 3) { msg("&cUsage: &f.friend add <name>"); return; }
                msg(InkyClient.FRIEND_MANAGER.add(args[2]) ? "&aAdded friend &f" + args[2] : "&7Already a friend: &f" + args[2]);
            }
            case "remove", "del" -> {
                if (args.length < 3) { msg("&cUsage: &f.friend remove <name>"); return; }
                msg(InkyClient.FRIEND_MANAGER.remove(args[2]) ? "&aRemoved friend &f" + args[2] : "&7Not a friend: &f" + args[2]);
            }
            case "list" -> {
                var all = InkyClient.FRIEND_MANAGER.all();
                msg(all.isEmpty() ? "&7No friends added." : "&bFriends: &f" + String.join(", ", all));
            }
            default -> msg("&cUsage: &f.friend <add|remove|list> [name]");
        }
    }

    private void profile(String[] args) {
        if (args.length < 2) { msg("&cUsage: &f.profile <save|load|list> [name]"); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "save" -> {
                if (args.length < 3) { msg("&cUsage: &f.profile save <name>"); return; }
                InkyClient.CONFIG.saveProfile(args[2]);
                msg("&aSaved profile &f" + args[2]);
            }
            case "load" -> {
                if (args.length < 3) { msg("&cUsage: &f.profile load <name>"); return; }
                msg(InkyClient.CONFIG.loadProfile(args[2]) ? "&aLoaded profile &f" + args[2] : "&cNo profile &f" + args[2]);
            }
            case "list" -> {
                var all = InkyClient.CONFIG.listProfiles();
                msg(all.isEmpty() ? "&7No saved profiles." : "&bProfiles: &f" + String.join(", ", all));
            }
            default -> msg("&cUsage: &f.profile <save|load|list> [name]");
        }
    }

    /** Command names used by common anti-cheat plugins (shared with AntiCheatAware). */
    private static final java.util.Set<String> ANTICHEATS = AntiCheatDetector.ALL_IDS;

    /**
     * Server software, plugins and anti-cheat, as far as the client can see.
     *
     * <p>Plugin names come from namespaced commands (plugin:command). Many servers turn those off,
     * so the visible commands are also checked against known anti-cheat command names, which often
     * remain visible even then. Staff-only commands are never sent, so nothing here can rule an
     * anti-cheat out.
     */
    private void plugins() {
        if (mc.getConnection() == null) { msg("&cNot connected."); return; }
        String brand = mc.getConnection().serverBrand();
        msg("&bServer software: &f" + (brand == null || brand.isBlank() ? "unknown" : brand));

        TreeSet<String> namespaces = new TreeSet<>();
        TreeSet<String> anticheat = new TreeSet<>();
        int commands = 0;
        for (CommandNode<?> node : mc.getConnection().getCommands().getRoot().getChildren()) {
            commands++;
            String name = node.getName().toLowerCase(Locale.ROOT);
            int colon = name.indexOf(':');
            String namespace = colon > 0 ? name.substring(0, colon) : null;
            String command = colon > 0 ? name.substring(colon + 1) : name;
            if (namespace != null) namespaces.add(namespace);
            if (ANTICHEATS.contains(command)) anticheat.add(command);
            if (namespace != null && ANTICHEATS.contains(namespace)) anticheat.add(namespace);
        }
        namespaces.remove("minecraft");
        namespaces.remove("bukkit");

        if (!anticheat.isEmpty()) {
            msg("&cAnti-cheat found: &f" + String.join(", ", anticheat) + " &7- clips and flight will likely be blocked here");
        }
        if (namespaces.isEmpty()) {
            msg("&7Plugin names are hidden on this server. &f" + commands + " &7commands visible"
                + (anticheat.isEmpty() ? ", none from a known anti-cheat." : "."));
        } else {
            msg("&bPlugins (" + namespaces.size() + "): &f" + String.join(", ", namespaces));
        }
        if (anticheat.isEmpty()) msg("&7Anti-cheats can hide their commands too, so this cannot rule one out.");
    }

    private void search(String[] args) {
        var search = dev.inky.client.module.modules.render.Search.INSTANCE;
        String usage = "&cUsage: &f.search <add|remove|list|clear> [block] [colour]";
        if (args.length < 2) { msg(usage); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 3) { msg("&cUsage: &f.search add <block> [RRGGBB]"); return; }
                Integer colour = null;
                if (args.length >= 4) {
                    colour = parseColor(args[3]);
                    if (colour == null) { msg("&cExpected a colour like &fRRGGBB"); return; }
                }
                msg(search.addCustom(args[2], colour));
            }
            case "remove", "del" -> {
                if (args.length < 3) { msg("&cUsage: &f.search remove <block>"); return; }
                msg(search.removeCustom(args[2]));
            }
            case "list" -> msg(search.listCustom());
            case "clear" -> msg(search.clearCustom());
            default -> msg(usage);
        }
    }

    private void waypoint(String[] args) {
        var waypoints = dev.inky.client.core.WaypointManager.INSTANCE;
        String usage = "&cUsage: &f.waypoint <add|remove|hide|show|list|clear> [name] [x y z]";
        if (args.length < 2) { msg(usage); return; }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add", "set" -> {
                if (args.length < 3) { msg("&cUsage: &f.waypoint add <name> [x y z]"); return; }
                int x, y, z;
                if (args.length >= 6) {
                    try {
                        x = Integer.parseInt(args[3]); y = Integer.parseInt(args[4]); z = Integer.parseInt(args[5]);
                    } catch (NumberFormatException e) {
                        msg("&cCoordinates must be whole numbers"); return;
                    }
                } else if (mc.player != null) {
                    var pos = mc.player.blockPosition();
                    x = pos.getX(); y = pos.getY(); z = pos.getZ();
                } else {
                    msg("&cJoin a world first"); return;
                }
                waypoints.add(args[2], x, y, z, false);
                msg("&aWaypoint &f" + args[2] + " &aset at &f" + x + " " + y + " " + z);
            }
            case "remove", "del" -> {
                if (args.length < 3) { msg("&cUsage: &f.waypoint remove <name>"); return; }
                String name = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                msg(waypoints.remove(name) ? "&aRemoved waypoint &f" + name : "&7No waypoint named &f" + name);
            }
            case "list" -> {
                var all = waypoints.current();
                if (all.isEmpty()) { msg("&7No waypoints here. Press N or use &f.waypoint add <name>"); return; }
                msg("&bWaypoints (" + all.size() + "):");
                for (var w : all) {
                    String dim = w.dimension().substring(w.dimension().indexOf(':') + 1).replace('_', ' ');
                    msg("&f" + w.name() + " &7" + w.x() + " " + w.y() + " " + w.z() + " &8(" + dim + ")" + (w.hidden() ? " &8[hidden]" : ""));
                }
            }
            case "hide", "show" -> {
                if (args.length < 3) { msg("&cUsage: &f.waypoint " + args[1].toLowerCase(Locale.ROOT) + " <name>"); return; }
                String name = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                boolean hide = args[1].equalsIgnoreCase("hide");
                msg(waypoints.setHidden(name, hide)
                    ? (hide ? "&aHid waypoint &f" : "&aShowing waypoint &f") + name
                    : "&7No waypoint named &f" + name);
            }
            case "clear" -> msg("&aRemoved &f" + waypoints.clear() + " &awaypoints");
            default -> msg(usage);
        }
    }

    private void list() {
        int on = 0;
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) if (m.isEnabled()) on++;
        msg("&b" + on + " &7of &b" + InkyClient.MODULE_MANAGER.getModules().size() + " &7modules enabled.");
        StringBuilder sb = new StringBuilder();
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) {
            if (!m.isEnabled()) continue;
            if (sb.length() > 0) sb.append("&7, &f");
            sb.append(m.getName());
        }
        if (sb.length() > 0) msg("&f" + sb);
    }

    private void help() {
        msg("&b-- Inky Commands --");
        msg("&f.toggle <module> &7- toggle a module");
        msg("&f.set <module> <setting> <value> &7- change a setting");
        msg("&f.list &7- list enabled modules");
        msg("&f.friend <add|remove|list> [name] &7- manage friends");
        msg("&f.profile <save|load|list> [name] &7- config profiles");
        msg("&f.search <add|remove|list|clear> [block] [colour] &7- blocks for Search");
        msg("&f.waypoint <add|remove|hide|show|list|clear> [name] &7- waypoints (alias .wp; also the ClickGUI page)");
        msg("&f.plugins &7- list server plugins");
        msg("&f.rewind &7- retrace your path back to before your last fall (Rewind module)");
        if (dev.inky.client.baritone.BaritoneBridge.available()) {
            msg("&f.b <stop|goto x [y] z|mine add|remove|list|clear [block]|any Baritone command> &7- Baritone");
        }
        msg("&7Open the ClickGUI with Right Shift (rebind in Controls).");
    }

    private void baritone(String[] args, String input) {
        if (!dev.inky.client.baritone.BaritoneBridge.available()) {
            msg("&cBaritone is not installed. Put a Baritone jar for 26.2 in your mods folder.");
            return;
        }
        if (args.length < 2) {
            msg("&cUsage: &f.b <stop|goto x [y] z|mine add|remove|list|clear [block]|any Baritone command>");
            return;
        }
        var modules = InkyClient.MODULE_MANAGER;
        String sub = args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("stop") || sub.equals("cancel")) {
            dev.inky.client.module.modules.baritone.BaritoneTask.stopAll();
            msg("&aBaritone stopped");
            return;
        }
        if (sub.equals("goto") && (args.length == 4 || args.length == 5)) {
            var go = (dev.inky.client.module.modules.baritone.Goto) modules.getByName("Goto");
            try {
                int x = Integer.parseInt(args[2]);
                int y = args.length == 5 ? Integer.parseInt(args[3]) : (mc.player != null ? mc.player.blockPosition().getY() : 64);
                int z = Integer.parseInt(args[args.length - 1]);
                go.setCoordinates(x, y, z);
                go.ignoreHeight.setValue(args.length == 4);
            } catch (NumberFormatException e) {
                msg("&cCoordinates must be whole numbers");
                return;
            }
            if (go.isEnabled()) go.disable();
            go.enable();
            InkyClient.CONFIG.markDirty();
            return;
        }
        if (sub.equals("mine") && args.length >= 3 && java.util.List.of("add", "remove", "del", "list", "clear").contains(args[2].toLowerCase(Locale.ROOT))) {
            var mine = (dev.inky.client.module.modules.baritone.Mine) modules.getByName("Mine");
            String action = args[2].toLowerCase(Locale.ROOT);
            switch (action) {
                case "list" -> msg(mine.listCustom());
                case "clear" -> msg(mine.clearCustom());
                default -> {
                    if (args.length < 4) { msg("&cUsage: &f.b mine " + action + " <block>"); return; }
                    msg(action.equals("add") ? mine.addCustom(args[3]) : mine.removeCustom(args[3]));
                }
            }
            return;
        }
        // Anything else goes to Baritone as it is, like its own # prefix.
        String raw = input.substring(input.indexOf(' ') + 1).trim();
        if (!dev.inky.client.baritone.BaritoneBridge.command(raw)) msg("&cBaritone did not accept &f" + raw);
    }

    private void msg(String s) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(("&3[Inky] &r" + s).replace('&', '\u00a7')));
        }
    }
}
