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
            case "schem", "schematic" -> schematic(args);
            case "packets", "packet" -> packets(args);
            case "bases", "base" -> bases();
            case "digs", "dig" -> digs();
            case "probe" -> probe(args);
            case "ah", "auction", "auctions" -> mc.execute(() -> mc.gui.setScreen(new dev.inky.client.ui.AuctionScreen()));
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

    /** .probe, .probe watch [minutes] [below Y], .probe watch stop */
    private void probe(String[] args) {
        if (args.length < 2) { mc.execute(() -> DepthProbe.run(mc)); return; }
        if (!args[1].equalsIgnoreCase("watch")) { msg("&cUsage: &f.probe &7or &f.probe watch [minutes] [below Y] &7or &f.probe watch stop"); return; }
        if (args.length >= 3 && args[2].equalsIgnoreCase("stop")) { mc.execute(() -> LeakWatch.stop(mc)); return; }
        int minutes = 5, y = 32;
        try {
            if (args.length >= 3) minutes = Math.max(1, Math.min(60, Integer.parseInt(args[2])));
            if (args.length >= 4) y = Integer.parseInt(args[3]);
        } catch (NumberFormatException e) {
            msg("&cMinutes and Y must be numbers");
            return;
        }
        int m = minutes, belowY = y;
        mc.execute(() -> LeakWatch.start(m, belowY));
    }

    private void digs() {
        var radar = dev.inky.client.module.modules.render.DigRadar.INSTANCE;
        if (radar == null || !radar.isEnabled()) { msg("&cTurn on DigRadar first"); return; }
        var lines = radar.describe();
        if (lines.isEmpty()) { msg("&7Nobody seen digging or building underground yet. DigRadar notes changes while you are in range."); return; }
        msg("&b-- Underground activity --");
        for (String line : lines) msg("&f" + line);
    }

    private void bases() {
        var finder = dev.inky.client.module.modules.render.BaseFinder.INSTANCE;
        if (finder == null || !finder.isEnabled()) { msg("&cTurn on BaseFinder first"); return; }
        var lines = finder.describe();
        if (lines.isEmpty()) { msg("&7No likely bases yet. BaseFinder looks at every chunk you load."); return; }
        msg("&b-- Likely bases --");
        for (String line : lines) msg("&f" + line);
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
        msg("&f.bases &7- list the places BaseFinder thinks are bases");
        msg("&f.digs &7- list where DigRadar saw people mining or building underground");
        msg("&f.probe &7- measure how this server hides what is underground (writes a report)");
        msg("&f.probe watch [minutes] [below Y] &7- listen for packets about hidden places (default 5 min, Y 32)");
        msg("&f.ah &7- open the auction looker: priciest items and easy money from /ah pages you opened");
        msg("&f.rewind &7- retrace your path back to before your last fall (Rewind module)");
        msg("&f.packets <hold [seconds]|delay <ms>|drop|release|cancel|status> &7- hold, delay or drop packets (PacketControl module)");
        msg("&f.packets <add|remove> <packet> | list | clear | types [part] &7- pick single packets for it");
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

    /** .schem: the schematics menu, or load / turn / mirror / move / clear / list without it. */
    private void schematic(String[] args) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var hologram = dev.inky.client.module.modules.render.Hologram.INSTANCE;
        if (args.length < 2) {
            // After the chat screen has closed, or it would close the menu straight away.
            mc.execute(() -> mc.gui.setScreen(new dev.inky.client.ui.SchematicScreen()));
            return;
        }
        var placement = hologram.placement();
        switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
            case "list" -> {
                var files = dev.inky.client.schematic.SchematicLibrary.list();
                msg("&a" + files.size() + " schematics&r in " + dev.inky.client.schematic.SchematicLibrary.folder());
                files.stream().limit(20).forEach(f -> msg("  &f" + f.getFileName()));
            }
            case "load", "place" -> {
                if (args.length < 3) { msg("&cUsage: .schem load <name>"); return; }
                var file = dev.inky.client.schematic.SchematicLibrary.find(String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)));
                if (file == null) { msg("&cNo schematic called that. Try .schem list"); return; }
                String error = hologram.load(file, mc.player.blockPosition());
                if (error != null) msg("&cCould not read " + file.getFileName() + ": " + error);
            }
            case "turn", "rotate" -> { if (placement != null) hologram.setPlacement(placement.turned()); }
            case "mirror", "flip" -> { if (placement != null) hologram.setPlacement(placement.flipped()); }
            case "here" -> { if (placement != null) hologram.setPlacement(placement.movedTo(mc.player.blockPosition())); }
            case "move" -> {
                if (placement == null || args.length < 5) { msg("&cUsage: .schem move <dx> <dy> <dz>"); return; }
                try {
                    hologram.setPlacement(placement.movedTo(placement.origin().offset(
                        Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]))));
                } catch (NumberFormatException e) {
                    msg("&cMove takes three whole numbers");
                }
            }
            case "paste" -> {
                if (placement == null) { msg("&cLoad a schematic first: .schem load <name>"); return; }
                // "air" is for this paste only: the setting goes back to what it was.
                boolean air = args.length > 2 && args[2].equalsIgnoreCase("air"), was = hologram.pasteAir.get();
                if (air) hologram.pasteAir.setValue(true);
                hologram.paste();
                if (air) hologram.pasteAir.setValue(was);
            }
            case "undo" -> hologram.undo();
            case "redo" -> hologram.redo();
            case "stop", "cancel" -> hologram.stop();
            case "fix" -> hologram.fixMarked();
            case "rescan", "check" -> {
                if (placement == null) { msg("&cLoad a schematic first"); return; }
                hologram.rescan();
            }
            case "pos1", "pos2" -> {
                // The block you look at, or where you stand with "here".
                var at = args.length > 2 && args[2].equalsIgnoreCase("here") ? mc.player.blockPosition()
                    : dev.inky.client.schematic.WorldSaver.aimedOrFeet();
                dev.inky.client.schematic.WorldSaver.setCorner(args[1].endsWith("1") ? 1 : 2, at);
                hologram.showSelection();
            }
            case "layers" -> {
                if (args.length < 3) { msg("&cUsage: .schem layers <1-64 | auto>"); return; }
                try {
                    int n = args[2].equalsIgnoreCase("auto") ? 0 : Math.max(1, Math.min(64, Integer.parseInt(args[2])));
                    hologram.pasteLayers.setValue(n);
                    InkyClient.CONFIG.markDirty();
                    msg("Pasting " + (n == 0 ? "automatically, by commands per tick" : n + " layer" + (n == 1 ? "" : "s") + " each tick"));
                } catch (NumberFormatException e) {
                    msg("&cA number from 1 to 64, or auto");
                }
            }
            case "far" -> {
                boolean on = args.length < 3 ? !hologram.pasteFar.get() : args[2].equalsIgnoreCase("on");
                hologram.pasteFar.setValue(on);
                InkyClient.CONFIG.markDirty();
                msg(on ? "Pastes go out of render too, with /forceload" : "Pastes wait for out-of-render parts until you are near");
            }
            case "tool", "corners" -> {
                var tool = dev.inky.client.module.modules.render.CornerTool.INSTANCE;
                tool.toggle();
                msg(tool.isEnabled() ? "&aCorner Tool on&r: right click places a ghost block, left click sets a corner, middle click removes a ghost" : "Corner Tool off");
            }
            case "select" -> {
                if (placement == null) { msg("&cLoad a schematic first, or use .schem pos1 / pos2"); return; }
                dev.inky.client.schematic.WorldSaver.select(placement);
                hologram.showSelection();
            }
            case "save" -> {
                String name = args.length > 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : "";
                String error = dev.inky.client.schematic.WorldSaver.save(name);
                if (error != null) msg("&cCannot save: " + error);
            }
            case "clear", "remove" -> hologram.clear();
            default -> msg("&cUse .schem, or .schem list | load <name> | turn | mirror | here | move dx dy dz | paste [air] | layers <n|auto> | far [on|off] | undo | redo | stop | rescan | fix | pos1 | pos2 | tool | select | save [name] | clear");
        }
    }

    /** .packets: PacketControl without the menu. Which packets it acts on is set in the module. */
    private void packets(String[] args) {
        var control = dev.inky.client.module.modules.misc.PacketControl.INSTANCE;
        String what = args.length < 2 ? "status" : args[1].toLowerCase(Locale.ROOT);
        try {
            switch (what) {
                case "hold", "pause", "blink" -> {
                    float seconds = args.length > 2 ? Float.parseFloat(args[2].replaceAll("s$", "")) : 0;
                    control.startHold(seconds);
                    msg("Holding packets" + (control.holdTime.asFloat() > 0 ? " for " + control.holdTime.asFloat() + " seconds" : " until &f.packets release"));
                }
                case "delay", "lag" -> {
                    if (args.length < 3) { msg("&cUsage: .packets delay <milliseconds>"); return; }
                    control.startDelay(Integer.parseInt(args[2].replaceAll("ms$", "")));
                    msg("Delaying packets by " + control.delay.asInt() + " ms");
                }
                case "drop" -> {
                    control.startDrop();
                    msg("Dropping packets until &f.packets release");
                }
                case "release", "send", "off", "stop" -> {
                    if (!control.isEnabled()) { msg("PacketControl is off"); return; }
                    int out = control.heldOut(), in = control.heldIn();
                    control.disable();
                    msg("Let go: " + out + " out, " + in + " in" + (control.draining() ? "; going out " + control.releaseRate.asInt() + " a tick" : ""));
                }
                case "cancel", "discard", "back" -> {
                    if (!control.isEnabled()) { msg("PacketControl is off"); return; }
                    int out = control.heldOut();
                    control.cancel();
                    msg("Threw away " + out + " outgoing packets; you are back where the server has you");
                }
                case "status" -> msg("PacketControl: " + control.status());
                case "add", "remove", "del" -> {
                    if (args.length < 3) { msg("&cUsage: .packets " + what + " <packet>, such as move_player_pos or in:set_health"); return; }
                    var found = packetTypes(args[2], true);
                    if (found.isEmpty()) { msg("&cNo packet called that. Try &f.packets types " + args[2]); return; }
                    for (var type : found) {
                        if (what.equals("add")) control.addListed(type); else control.removeListed(type);
                        msg((what.equals("add") ? "Listed &f" : "Took off &f") + dev.inky.client.module.modules.misc.PacketControl.key(type));
                    }
                }
                case "list" -> {
                    msg("&a" + control.listed().size() + " packets listed");
                    control.listed().forEach(k -> msg("  &f" + k));
                }
                case "clear" -> { control.clearListed(); msg("Packet list cleared"); }
                case "types", "find" -> {
                    var found = packetTypes(args.length > 2 ? args[2] : "", false);
                    msg("&a" + found.size() + " packets" + (found.size() > 40 ? ", the first 40 (add part of a name to narrow it)" : ""));
                    found.stream().limit(40).forEach(t -> msg("  &f" + dev.inky.client.module.modules.misc.PacketControl.key(t)));
                }
                default -> msg("&cUse .packets hold [seconds] | delay <ms> | drop | release | cancel | status | add <packet> | remove <packet> | list | clear | types [part]");
            }
        } catch (NumberFormatException e) {
            msg("&cThat is not a number");
        }
        InkyClient.CONFIG.markDirty();
    }

    /**
     * Packets by name, with or without "in:" or "out:" in front. Exact asks for the whole name (the
     * same name both ways, such as keep_alive, gives both); otherwise any name with the text in it.
     */
    private static java.util.List<net.minecraft.network.protocol.PacketType<?>> packetTypes(String text, boolean exact) {
        String want = text.toLowerCase(Locale.ROOT);
        java.util.List<net.minecraft.network.protocol.PacketType<?>> out = new java.util.ArrayList<>();
        for (var type : dev.inky.client.module.modules.misc.PacketControl.allPackets()) {
            String key = dev.inky.client.module.modules.misc.PacketControl.key(type), path = type.id().getPath();
            if (exact ? key.equals(want) || path.equals(want) : key.contains(want)) out.add(type);
        }
        return out;
    }

    private void msg(String s) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(("&3[Inky] &r" + s).replace('&', '\u00a7')));
        }
    }
}
