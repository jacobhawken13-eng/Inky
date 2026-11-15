package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.AntiCheatDetector;
import dev.inky.client.core.SafeFiles;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.scores.DisplaySlot;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Works out which plugins a server runs, including when it hides its commands.
 *
 * <p>Sources, all read from what the server sends anyway, plus quiet tab completion:
 * <ul>
 *   <li><b>Plugin channels.</b> The server announces the custom channels it listens on, and most
 *       plugins that talk to clients register one ({@code worldedit:cui}, {@code floodgate:form},
 *       {@code voicechat:...}).</li>
 *   <li><b>Item data.</b> Items a plugin makes carry its name in their data ({@code PublicBukkitValues},
 *       keyed {@code plugin:key}): anything in your inventory, an open container or on the ground.</li>
 *   <li><b>Ping pattern.</b> A plain server never sends ping packets during play; anti-cheats that
 *       replay your movement (Grim and the like) send one or more every tick.</li>
 *   <li><b>Brand and commands.</b> The server's brand (Paper, Purpur, a proxy behind it), and any
 *       commands it does show, including {@code plugin:command} names.</li>
 *   <li><b>Tab completion.</b> Completing {@code /version }, {@code /about } and the like often
 *       lists plugins even when the command list is hidden, and {@code /server } lists a proxy's
 *       servers. Only completions are requested: no command is run, so nothing reaches the
 *       server's command log.</li>
 *   <li><b>World clues.</b> NPCs (players with a version 2 UUID), hologram armour stands and text
 *       displays, a sidebar scoreboard and the resource pack's address.</li>
 * </ul>
 * About ten seconds after joining (or when switched on) it prints what it found in chat and writes
 * a full report to {@code config/inky-scans/}.
 */
public class ServerScanner extends Module {

    public static ServerScanner INSTANCE;

    public final BooleanSetting tabComplete = register(new BooleanSetting("Tab Complete",
        "Ask the server to complete /version, /about and the like; quiet, no command is run", true));
    public final BooleanSetting chatReport = register(new BooleanSetting("Chat Report", "Print what was found in chat", true));
    public final BooleanSetting content = register(new BooleanSetting("Custom Content",
        "Name the datapacks, plugins and mods behind the server's own registry entries, tags and advancements", true));

    /** Commands whose completion often lists plugins (or a proxy's servers). */
    private static final List<String> PROBES = List.of(
        "/version ", "/ver ", "/about ", "/bukkit:version ", "/bukkit:ver ", "/icanhasbukkit ", "/pl ", "/plugins ", "/server ");
    /** Our tab-completion requests use ids far from the game's own. */
    private static final int PROBE_ID = 0x51A700;
    private static final int REPORT_DELAY = 200;

    /** Plugin name to where it was seen, in order found. */
    private final Map<String, Set<String>> plugins = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    /** Things about the server that are not a plugin by name. */
    private final Map<String, String> clues = new LinkedHashMap<>();
    private final Set<String> channels = new LinkedHashSet<>();
    private String resourcePack;
    private int pings, pingTicks, ticksInGame, probeIndex;
    private boolean reported;

    public ServerScanner() {
        super("ServerScanner", "Finds the plugins a server runs, even with its commands hidden", Category.MISC);
        INSTANCE = this;
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(this::startOver));
    }

    @Override
    protected void onEnable() {
        // Switched on in game: report what is known now and look again.
        reported = false;
        ticksInGame = 50; // the probes still go out (from 60) before the report (at 200)
        probeIndex = 0;
        pings = pingTicks = 0; // the rate is measured from here
    }

    private void startOver() {
        plugins.clear();
        clues.clear();
        channels.clear();
        resourcePack = null;
        pings = pingTicks = ticksInGame = probeIndex = 0;
        reported = false;
    }

    // -- Hooks, called from the packet listeners on the main thread -------------------------------

    /** A ping from the server during play. */
    public void onPing() {
        if (isEnabled()) pings++;
    }

    /** A plugin message on a channel the game does not know. */
    public void onUnknownChannel(Identifier channel) {
        channels.add(channel.toString());
    }

    public void onResourcePack(String url) {
        resourcePack = url;
    }

    /** Completion results: ours are picked out by their id. */
    public void onSuggestions(ClientboundCommandSuggestionsPacket packet) {
        int i = packet.id() - PROBE_ID;
        if (i < 0 || i >= PROBES.size()) return;
        String probe = PROBES.get(i).trim();
        // Some of these complete player names instead (/icanhasbukkit does): those are not plugins.
        Set<String> players = new java.util.HashSet<>();
        var connection = mc.getConnection();
        if (connection != null) connection.getOnlinePlayers().forEach(info -> players.add(info.getProfile().name().toLowerCase(Locale.ROOT)));
        for (var entry : packet.suggestions()) {
            String text = entry.text();
            if (text.isBlank() || players.contains(text.toLowerCase(Locale.ROOT))) continue;
            if (probe.equals("/server")) clues.merge("Proxy servers", text, (a, b) -> a + ", " + b);
            else note(text, "tab completion of " + probe);
        }
    }

    // -- Gathering ---------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        var connection = mc.getConnection();
        if (connection == null || mc.player == null || mc.level == null) return;
        ticksInGame++;
        pingTicks++;
        // One completion request every half second, starting a few seconds in.
        if (tabComplete.get() && ticksInGame >= 60 && ticksInGame % 10 == 0 && probeIndex < PROBES.size()) {
            connection.send(new ServerboundCommandSuggestionPacket(PROBE_ID + probeIndex, PROBES.get(probeIndex)));
            probeIndex++;
        }
        if (ticksInGame % 40 == 0) scanItems();
        if (!reported && ticksInGame >= REPORT_DELAY) {
            reported = true;
            gather();
            report();
        }
    }

    private void scanItems() {
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) readItem(inv.getItem(i), "an item in your inventory");
        mc.player.containerMenu.getItems().forEach(s -> readItem(s, "an item in an open container"));
        for (var e : mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(32))) {
            readItem(e.getItem(), "an item on the ground");
        }
    }

    private void readItem(ItemStack stack, String where) {
        if (stack.isEmpty()) return;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return;
        var tag = data.copyTag();
        for (String key : tag.getCompoundOrEmpty("PublicBukkitValues").keySet()) {
            int colon = key.indexOf(':');
            if (colon > 0) note(key.substring(0, colon), "data on " + where);
        }
    }

    /** Everything that is read once, at report time. */
    private void gather() {
        var connection = mc.getConnection();
        String brand = connection.serverBrand();
        if (brand != null) {
            clues.put("Server", brand);
            String lower = brand.toLowerCase(Locale.ROOT);
            if (lower.contains("velocity")) clues.put("Proxy", "Velocity");
            else if (lower.contains("bungee") || lower.contains("waterfall")) clues.put("Proxy", "BungeeCord or Waterfall");
        }
        try {
            for (Identifier id : ClientPlayNetworking.getSendable()) channels.add(id.toString());
        } catch (IllegalStateException notInGame) {
            // Left the server in the meantime.
        }
        for (String channel : channels) {
            String name = channelPlugin(channel);
            if (name != null) note(name, "plugin channel " + channel);
        }

        // Commands the server does show: plugin:command names, and known anti-cheats.
        var root = connection.getCommands().getRoot();
        for (var node : root.getChildren()) {
            String name = node.getName();
            int colon = name.indexOf(':');
            if (colon > 0) {
                String ns = name.substring(0, colon);
                if (!IGNORED_NAMESPACES.contains(ns)) note(ns, "command " + name);
            }
        }
        if (content.get()) scanContent(connection);

        AntiCheatDetector.Known known = AntiCheatDetector.scanCommands(connection);
        if (known != null) {
            // The same plugin may already be listed under its full name (Grim is GrimAC).
            String name = plugins.keySet().stream()
                .filter(k -> k.toLowerCase(Locale.ROOT).startsWith(known.name().toLowerCase(Locale.ROOT))).findFirst().orElse(known.name());
            note(name, "its commands");
        }

        // Ping pattern: none on a plain server; about one a tick with a replaying anti-cheat.
        double perSecond = pings / Math.max(1.0, pingTicks / 20.0);
        if (perSecond >= 5 && known != null) {
            // Pings like this only say an anti-cheat checks your movement; its commands say which.
            clues.put("Anti-cheat", String.format(Locale.ROOT,
                "%s (its commands; it also sends %.0f pings a second to check your movement)", known.name(), perSecond));
        } else if (known != null) {
            clues.put("Anti-cheat", known.name() + " (its commands)");
        } else if (perSecond >= 5) {
            clues.put("Anti-cheat", String.format(Locale.ROOT,
                "one that checks your movement, probably Grim (%.0f pings a second; plain servers send none; Vulcan and others do this too)", perSecond));
        } else if (pings > 0) {
            clues.put("Pings", String.format(Locale.ROOT, "%.1f a second, from a plugin (plain servers send none)", perSecond));
        }

        // World clues.
        int npcs = 0, holograms = 0, texts = 0;
        for (Player pl : mc.level.players()) if (pl != mc.player && pl.getUUID().version() == 2) npcs++;
        for (var e : mc.level.getEntitiesOfClass(ArmorStand.class, mc.player.getBoundingBox().inflate(128),
                a -> a.isInvisible() && a.isCustomNameVisible())) holograms++;
        texts = mc.level.getEntitiesOfClass(Display.TextDisplay.class, mc.player.getBoundingBox().inflate(128)).size();
        if (npcs > 0) clues.put("NPCs", npcs + " (an NPC plugin: Citizens, FancyNpcs or ZNPCs)");
        if (holograms > 0) clues.put("Holograms", holograms + " floating names (DecentHolograms or HolographicDisplays)");
        if (texts > 0) clues.put("Text displays", texts + " (a modern hologram plugin such as FancyHolograms or DecentHolograms)");
        var sidebar = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar != null) clues.put("Sidebar", "\"" + sidebar.getDisplayName().getString() + "\" (a scoreboard plugin such as TAB)");
        if (resourcePack != null) {
            clues.put("Resource pack", resourcePack);
            String url = resourcePack.toLowerCase(Locale.ROOT);
            for (String hint : List.of("itemsadder", "oraxen", "nexo", "modelengine", "craftengine")) {
                if (url.contains(hint)) note(hint, "the resource pack address");
            }
        }
    }

    /**
     * What the server's own content says about it.
     *
     * <p>When you join, the server sends its datapack registries, their tags and your advancement
     * tree. Anything in them outside the {@code minecraft} namespace was added by a datapack, a
     * plugin or a mod, and it is named after whatever added it: custom enchantments, biomes,
     * dimensions, wolf variants, jukebox songs, damage types, and every custom advancement.
     * Commands can be hidden from you, but this content cannot: the client needs it to play.
     */
    private void scanContent(net.minecraft.client.multiplayer.ClientPacketListener connection) {
        // Registry entries and their tags, counted by whoever added them.
        Map<String, Integer> byNamespace = new TreeMap<>();
        Map<String, Set<String>> where = new TreeMap<>();
        mc.level.registryAccess().registries().forEach(entry -> {
            String registry = entry.key().identifier().getPath();
            for (Identifier id : entry.value().keySet()) {
                if (IGNORED_NAMESPACES.contains(id.getNamespace())) continue;
                byNamespace.merge(id.getNamespace(), 1, Integer::sum);
                where.computeIfAbsent(id.getNamespace(), k -> new LinkedHashSet<>()).add(registry);
            }
            entry.value().getTags().forEach(tag -> {
                Identifier id = tag.key().location();
                if (IGNORED_NAMESPACES.contains(id.getNamespace())) return;
                byNamespace.merge(id.getNamespace(), 1, Integer::sum);
                where.computeIfAbsent(id.getNamespace(), k -> new LinkedHashSet<>()).add(registry + " tags");
            });
        });

        // Custom advancements: plugins that give out their own name them after themselves.
        Map<String, Integer> advancements = new TreeMap<>();
        var tree = connection.getAdvancements().getTree();
        for (var node : tree.nodes()) {
            Identifier id = node.holder().id();
            if (IGNORED_NAMESPACES.contains(id.getNamespace())) continue;
            advancements.merge(id.getNamespace(), 1, Integer::sum);
        }
        advancements.forEach((ns, count) -> {
            byNamespace.merge(ns, count, Integer::sum);
            where.computeIfAbsent(ns, k -> new LinkedHashSet<>()).add(count + " advancements");
        });

        byNamespace.forEach((ns, count) -> note(ns, "its own content: " + count + " entries (" + String.join(", ", where.get(ns)) + ")"));
        if (!byNamespace.isEmpty()) {
            clues.put("Custom content", byNamespace.entrySet().stream()
                .map(e -> e.getKey() + " (" + e.getValue() + ")").reduce((a, b) -> a + ", " + b).orElse(""));
        }
    }

    private static final Set<String> IGNORED_NAMESPACES = Set.of("minecraft", "bukkit", "paper", "spigot", "c", "fabric", "brigadier");

    /** Known channel owners; unknown namespaces are reported under their own name. */
    private static final Map<String, String> CHANNELS = Map.ofEntries(
        Map.entry("worldedit", "WorldEdit (or FastAsyncWorldEdit)"),
        Map.entry("fawe", "FastAsyncWorldEdit"),
        Map.entry("floodgate", "Floodgate (Geyser, Bedrock players)"),
        Map.entry("geyser", "Geyser (Bedrock players)"),
        Map.entry("voicechat", "Simple Voice Chat"),
        Map.entry("plasmo", "Plasmo Voice"),
        Map.entry("axiom", "Axiom"),
        Map.entry("lunar", "Lunar Client Apollo"),
        Map.entry("apollo", "Lunar Client Apollo"),
        Map.entry("badlion", "Badlion integration"),
        Map.entry("labymod", "LabyMod integration"),
        Map.entry("labymod3", "LabyMod integration"),
        Map.entry("wdl", "a World Downloader blocker"),
        Map.entry("authme", "AuthMe"),
        Map.entry("luckperms", "LuckPerms"),
        Map.entry("velocity", "Velocity (proxy)"),
        Map.entry("bungeecord", "a BungeeCord or Velocity proxy link"),
        Map.entry("worldguard", "WorldGuard"),
        Map.entry("essentials", "EssentialsX"),
        Map.entry("chunky", "Chunky"),
        Map.entry("bluemap", "BlueMap"),
        Map.entry("xaerominimap", "Xaero's map support"),
        Map.entry("xaeroworldmap", "Xaero's map support"),
        Map.entry("journeymap", "JourneyMap support"),
        Map.entry("packetevents", "PacketEvents (used by Grim and others)"));

    private static String channelPlugin(String channel) {
        int colon = channel.indexOf(':');
        String ns = (colon > 0 ? channel.substring(0, colon) : channel).toLowerCase(Locale.ROOT);
        if (IGNORED_NAMESPACES.contains(ns) || ns.startsWith("fabric")) return null;
        return CHANNELS.getOrDefault(ns, ns);
    }

    private void note(String plugin, String source) {
        plugins.computeIfAbsent(plugin, k -> new LinkedHashSet<>()).add(source);
    }

    // -- Report ------------------------------------------------------------------------------------

    private void report() {
        String server = WaypointManager.worldKey();
        StringBuilder text = new StringBuilder();
        text.append("Server scan of ").append(server).append(", ").append(LocalDateTime.now().withNano(0)).append("\n\n");
        clues.forEach((k, v) -> text.append(k).append(": ").append(v).append('\n'));
        text.append("\nPlugins (").append(plugins.size()).append("):\n");
        plugins.forEach((name, sources) -> text.append("  ").append(name).append("  <- ").append(String.join("; ", sources)).append('\n'));
        text.append("\nChannels the server announced:\n");
        channels.forEach(c -> text.append("  ").append(c).append('\n'));
        InkyClient.LOG.info("ServerScanner:\n{}", text);

        Path file = FabricLoader.getInstance().getConfigDir().resolve("inky-scans")
            .resolve(server.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_") + ".txt");
        try {
            SafeFiles.writeString(file, text.toString());
        } catch (Exception e) {
            InkyClient.LOG.error("Could not save the server scan", e);
        }

        if (!chatReport.get() || mc.player == null) return;
        say("&3Server scan&r: " + clues.getOrDefault("Server", "unknown")
            + (clues.containsKey("Proxy") ? " behind " + clues.get("Proxy") : ""));
        if (clues.containsKey("Anti-cheat")) say("&cAnti-cheat&r: " + clues.get("Anti-cheat"));
        say(plugins.isEmpty() ? "No plugins found by name" : "&3" + plugins.size() + " plugins&r: " + String.join(", ", plugins.keySet()));
        for (String k : List.of("Proxy servers", "NPCs", "Holograms", "Text displays", "Sidebar")) {
            if (clues.containsKey(k)) say("&7" + k + ": " + clues.get(k));
        }
        say("&7Full report: config/inky-scans/" + file.getFileName());
    }

    private void say(String s) {
        mc.player.sendSystemMessage(Component.literal(("&3[Inky] &r" + s).replace('&', '§')));
    }

    /** For tests: plugins found so far, with sources. */
    public Map<String, Set<String>> debugPlugins() {
        return plugins;
    }

    public Map<String, String> debugClues() {
        return clues;
    }
}
