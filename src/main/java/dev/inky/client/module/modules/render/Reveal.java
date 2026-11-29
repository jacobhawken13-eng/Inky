package dev.inky.client.module.modules.render;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.StreamProof;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.RankText;
import dev.inky.client.util.RenderUtil;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.ChorusPlantBlock;
import net.minecraft.world.level.block.FrogspawnBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.SculkBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.WeightedPressurePlateBlock;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Shows players you are not meant to see, as far as the server lets anything through.
 *
 * <ul>
 *   <li><b>Invisibility.</b> The server still sends invisible players, with their position and
 *       armour; the game just leaves their body out. Here they are drawn see-through, the way
 *       spectators see them (LivingEntityRendererMixin).</li>
 *   <li><b>Spectators.</b> The server never sends a spectator to players who are not spectating
 *       (ServerPlayer.broadcastToPlayer), so where they are is unknown. The tab list still gives
 *       everyone's game mode, so this says who is spectating.</li>
 *   <li><b>Vanish.</b> A vanish plugin hides the player from you completely, so nothing says
 *       where they are. What can give them away:
 *       <ul>
 *         <li>name completion that still offers them, though they are not in the tab list;</li>
 *         <li>dropping off the tab list with no leave message, on a server that shows leaves,
 *             or coming back without a join message;</li>
 *         <li>the server list counting more players than the tab list shows, or naming them;</li>
 *         <li>doors, chests, levers and blocks changing with nobody you can see near them. The
 *             server filters a hidden player's sounds and particles, but not the block
 *             itself.</li>
 *       </ul></li>
 * </ul>
 * None of this runs a command: completion requests are what typing in chat sends, and the server
 * list ping is what the multiplayer screen sends.
 */
public class Reveal extends Module {

    public static Reveal INSTANCE;

    public final BooleanSetting invisible = register(new BooleanSetting("See Invisible", "Draw invisible players see-through", true));
    public final BooleanSetting invisibleMobs = register(new BooleanSetting("Invisible Mobs", "Draw other invisible creatures see-through too", false));
    public final BooleanSetting spectators = register(new BooleanSetting("Spectators", "Say who is in spectator mode", true));
    public final BooleanSetting vanish = register(new BooleanSetting("Vanish", "Look for players hidden by a vanish plugin", true));
    public final BooleanSetting ghosts = register(new BooleanSetting("Ghost Activity", "Mark doors, chests and blocks used by nobody you can see", true));
    public final BooleanSetting serverList = register(new BooleanSetting("Server List",
        "Compare the server list with the tab list (pings the server once a minute, like the multiplayer screen)", true));
    public final BooleanSetting staffOnly = register(new BooleanSetting("Staff Silent Leaves",
        "Count staff (owner, admin, mod...) leaving the tab list silently even where the server never shows leave messages", true));
    public final BooleanSetting hudList = register(new BooleanSetting("HUD List", "Show the Hidden Players list on the HUD", true));
    public final BooleanSetting notify = register(new BooleanSetting("Notify", "Pop up a notification for each find", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Ghost marker colour", 0xFFB78CFF));

    /** Commands whose first argument is an online player; asked for completions, never run. */
    private static final List<String> NAME_COMMANDS = List.of(
        "msg", "tell", "w", "whisper", "tpa", "tpahere", "pay", "seen", "whois", "ignore", "trade", "duel",
        // The game's own commands, under their namespace: a plugin that takes over /msg and hides
        // vanished names from it usually leaves these alone.
        "minecraft:msg", "minecraft:tell", "minecraft:w", "minecraft:tp", "minecraft:give");
    private static final int PROBE_ID = 0x5EE000;
    private static final int PROBE_EVERY = 100;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

    /** How long a clue keeps someone on the list without a new one, in ticks (30 minutes). */
    private static final int SUSPECT_LIFE = 36000;
    /** How long a join or leave waits for its chat message, either side, in ticks. */
    private static final int MESSAGE_WINDOW = 60;
    private static final int PING_EVERY = 1200;
    private static final long GHOST_LIFE = 120_000;
    private static final double CAUSE_RANGE = 6.0;
    private static final double GHOST_RANGE = 64.0;

    /** How much a clue says on its own. A suspect is shown once their clues add up to {@link #SHOW_SCORE}. */
    public enum Strength {
        /** Has innocent explanations most of the time (a quiet leave, chat from elsewhere). */
        WEAK(1),
        /** Usually means hidden, on a single server (a name that completes but is not listed). */
        MEDIUM(2),
        /** Only a hidden player near you explains it: they did something right here. */
        STRONG(4);
        public final int points;
        Strength(int points) { this.points = points; }
    }

    /** One clue: what it was, how strong, when (game tick and wall clock), and where if known. */
    public record Clue(String text, Strength strength, long tick, long time, BlockPos pos) {}

    public static final int SHOW_SCORE = 4;

    public static final class Suspect {
        final String name;
        final Map<String, Clue> clues = new LinkedHashMap<>();
        String rank;
        long lastClue;
        Suspect(String name) { this.name = name; }
        public String name() { return name; }
        public Set<String> clues() { return clues.keySet(); }
        public List<Clue> clueList() { return List.copyOf(clues.values()); }
        /** Their staff rank, when the tab list showed one; else null. */
        public String rank() { return rank; }
        /** All clues added up, each counted once. */
        public int score() {
            int s = 0;
            for (Clue c : clues.values()) s += c.strength().points;
            return s;
        }
        /** The clue to show: the strongest, the newest among equals. */
        public Clue best() {
            Clue best = null;
            for (Clue c : clues.values()) {
                if (best == null || c.strength().points > best.strength().points
                    || (c.strength() == best.strength() && c.tick() >= best.tick())) best = c;
            }
            return best;
        }
        /** Where they were last placed, or null. */
        public BlockPos lastPos() {
            Clue last = null;
            for (Clue c : clues.values()) if (c.pos() != null && (last == null || c.tick() >= last.tick())) last = c;
            return last == null ? null : last.pos();
        }
    }

    private record Change(UUID id, String name, String rank, boolean joined, long tick) {}
    private record Said(String text, long tick) {}
    public record Ghost(BlockPos pos, String what, long time) {}

    private long tick, inWorld, lastInteract = -1000;
    private int probeIndex;

    // Tab list, as of last tick.
    private Map<UUID, String> tab = new HashMap<>();
    private Map<UUID, String> ranks = new HashMap<>();
    private final Map<UUID, GameType> modes = new HashMap<>();
    private final Set<String> spectating = new LinkedHashSet<>();

    // Vanish clues.
    private final Map<String, Suspect> suspects = new LinkedHashMap<>();
    private final Map<String, Integer> completionHits = new HashMap<>();
    private final Deque<Change> changes = new ArrayDeque<>();
    private final Deque<Said> said = new ArrayDeque<>();
    /** Set once a join or leave came with a chat message: only then does a silent one mean something. */
    private boolean announcesChanges;
    /** Players whose last leave came with a leave message. */
    private final Set<String> announcedLeaves = new HashSet<>();

    // Server list.
    private static final ExecutorService PING_THREAD = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Inky Reveal ping");
        t.setDaemon(true);
        return t;
    });
    /** A server list ping in flight: its own pinger and the data its answer fills in. */
    private record Ping(ServerStatusPinger pinger, ServerData data, long started) {}
    private volatile Ping ping;
    private long nextPing = 200;
    private String listNote, lastPing;
    /**
     * Set once the server list or tab header counts far more players than the tab list holds: a
     * network of servers. Counting, name completion, chat and quiet leaves then point at players
     * on the network's other servers, not at hidden ones, so those clues are not used.
     */
    private boolean network;
    private String networkNote;
    private final Set<String> unlistedSeen = new HashSet<>();

    // Ghost activity.
    private final List<Ghost> ghostSpots = new ArrayList<>();

    // Hidden actors: entity ids and names of every player seen this session.
    private final Map<Integer, UUID> playerIds = new HashMap<>();
    private final Map<UUID, String> everSeen = new HashMap<>();
    private String headerNote;
    private record Recent(BlockPos pos, long tick, boolean build) {}
    private final Deque<Recent> recent = new ArrayDeque<>();
    /** Places where blocks change by themselves, until the tick in the value. */
    private final Map<BlockPos, Long> noisy = new HashMap<>();
    private static final int NOISY_RADIUS = 12;
    private final Map<BlockPos, Integer> chestCounts = new HashMap<>();
    private long lastGhostNotice;

    public Reveal() {
        super("Reveal", "Shows invisible, spectating and vanished players", Category.RENDER);
        INSTANCE = this;
        invisibleMobs.visibleWhen(invisible::get);
        serverList.visibleWhen(vanish::get);
        color.visibleWhen(ghosts::get);
        staffOnly.visibleWhen(vanish::get);
        hudList.onChanged(this::syncHud);
    }

    @Override
    protected void onEnable() {
        syncHud();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    @Override
    public void onWorldChanged() {
        reset();
    }

    private void reset() {
        tab = new HashMap<>();
        ranks = new HashMap<>();
        modes.clear();
        spectating.clear();
        suspects.clear();
        completionHits.clear();
        changes.clear();
        said.clear();
        ghostSpots.clear();
        playerIds.clear();
        everSeen.clear();
        headerNote = null;
        recent.clear();
        noisy.clear();
        chestCounts.clear();
        announcesChanges = false;
        announcedLeaves.clear();
        inWorld = 0;
        probeIndex = 0;
        nextPing = 200;
        listNote = null;
        network = false;
        networkNote = null;
        unlistedSeen.clear();
        stopPing();
    }

    /** True once this looks like one server of a network (see {@link #network}). */
    public boolean onNetwork() {
        return network;
    }

    /** A dim line about the network, or null. */
    public String networkNote() {
        return networkNote;
    }

    /** Marks this as a network, dropping the clues that only mean something on a single server. */
    private void markNetwork(int online, String where) {
        networkNote = "Network: " + PlayerCounts.shortCount(online) + " online, " + (tab.size() + 1) + " on your server";
        if (network) return;
        network = true;
        listNote = null;
        headerNote = null;
        completionHits.clear();
        int before = suspects.size();
        suspects.values().removeIf(s -> s.clues.values().stream().noneMatch(c -> c.strength() == Strength.STRONG));
        InkyClient.LOG.info("[Reveal] {} counts {} players, the tab list {}: a network. Dropped {} suspects from counting and name lists",
            where, online, tab.size() + 1, before - suspects.size());
        tell("This server is part of a network (" + PlayerCounts.shortCount(online) + " online across it). "
            + "Reveal now only uses what happens near you: unseen sounds, pickups, hits and blocks");
    }

    // -- Invisibility (LivingEntityRendererMixin) --------------------------------------------------

    /** True when this entity's body should be drawn see-through instead of left out. */
    public boolean seeThrough(LivingEntity entity) {
        if (!isEnabled() || !invisible.get() || entity == mc.player) return false;
        // The see-through body is part of the game frame; while streaming it is boxed on the overlay instead.
        if (StreamProof.active()) return false;
        return entity instanceof Player || invisibleMobs.get();
    }

    // -- Tick ---------------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        var connection = mc.getConnection();
        if (mc.player == null || mc.level == null || connection == null) return;
        tick++;
        inWorld++;
        if (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown()) lastInteract = tick;

        for (Player p : mc.level.players()) if (p != mc.player) playerIds.put(p.getId(), p.getUUID());
        Map<UUID, String> now = new HashMap<>();
        Map<UUID, String> nowRanks = new HashMap<>();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = info.getProfile().id();
            if (id.equals(mc.player.getUUID())) continue;
            now.put(id, info.getProfile().name());
            everSeen.put(id, info.getProfile().name());
            String rank = staffRank(info);
            if (rank != null) nowRanks.put(id, rank);
            if (spectators.get()) trackMode(id, info.getProfile().name(), info.getGameMode());
        }
        if (vanish.get() && inWorld > 100) {
            for (var e : tab.entrySet()) {
                if (!now.containsKey(e.getKey())) changes.add(new Change(e.getKey(), e.getValue(), ranks.get(e.getKey()), false, tick));
            }
            for (var e : now.entrySet()) {
                if (!tab.containsKey(e.getKey())) changes.add(new Change(e.getKey(), e.getValue(), nowRanks.get(e.getKey()), true, tick));
            }
        }
        tab = now;
        ranks = nowRanks;
        if (spectators.get() && inWorld == 40 && !spectating.isEmpty()) tell("Spectating: " + String.join(", ", spectating));
        modes.keySet().removeIf(id -> !now.containsKey(id));
        Set<String> names = lowerNames();
        spectating.removeIf(n -> !names.contains(n.toLowerCase(Locale.ROOT)));

        if (vanish.get()) {
            // Back in the tab list: no longer hidden from you.
            suspects.keySet().removeIf(names::contains);
            suspects.values().removeIf(s -> tick - s.lastClue > SUSPECT_LIFE);
            settleChanges();
            if (!network) {
                probe(connection);
                if (inWorld % 20 == 0) unlisted(connection);
            }
            if (serverList.get()) pingTick();
        }
        if (ghosts.get()) ghostSpots.removeIf(g -> System.currentTimeMillis() - g.time() > GHOST_LIFE);
    }

    private Set<String> lowerNames() {
        Set<String> out = new HashSet<>();
        for (String n : tab.values()) out.add(n.toLowerCase(Locale.ROOT));
        return out;
    }

    // -- Spectators ---------------------------------------------------------------------------------

    private void trackMode(UUID id, String name, GameType mode) {
        GameType before = modes.put(id, mode);
        boolean spec = mode == GameType.SPECTATOR;
        if (spec) spectating.add(name); else spectating.remove(name);
        // The first look at the tab list reports everyone at once; after that only changes.
        if (before == null) {
            if (spec && inWorld > 40) tell(name + " is spectating (joined in spectator mode)");
            return;
        }
        if (before != mode && spec) tell(name + " switched to spectator mode");
        else if (before == GameType.SPECTATOR && !spec) tell(name + " stopped spectating");
    }

    /** Names in spectator mode now. */
    public List<String> spectators() {
        return List.copyOf(spectating);
    }

    // -- Vanish: joins and leaves -------------------------------------------------------------------

    /** Every system chat line; joins and leaves are matched against these (ClientPacketListenerMixin). */
    public void onSystemChat(Component content) {
        if (!isEnabled() || !vanish.get()) return;
        said.add(new Said(content.getString().toLowerCase(Locale.ROOT), tick));
        while (said.size() > 200) said.poll();
    }

    /** Decides each join or leave once its message has had time to arrive. */
    private void settleChanges() {
        while (!changes.isEmpty() && tick - changes.peek().tick() > MESSAGE_WINDOW) {
            Change c = changes.poll();
            String lower = c.name().toLowerCase(Locale.ROOT);
            boolean announced = said.stream().anyMatch(s -> Math.abs(s.tick() - c.tick()) <= MESSAGE_WINDOW && s.text().contains(lower));
            // Checked even when a leave message came: PremiumVanish and SuperVanish send a fake one
            // when staff vanish, but the tab plugin's team for them stays until they really go.
            if (!c.joined() && ownTeamStays(c.name())) {
                clue(c.name(), announced ? "fake leave: their scoreboard team stayed" : "left the tab list, team stayed",
                    announced && !network ? Strength.STRONG : network ? Strength.WEAK : Strength.MEDIUM, null);
            }
            if (announced) {
                announcesChanges = true;
                if (!c.joined()) announcedLeaves.add(lower);
                else announcedLeaves.remove(lower);
                continue;
            }
            // On a network, players leave the tab list quietly all the time: they moved to another server.
            if (network) continue;
            // Where the server never shows leaves, a silent one means nothing, except from staff:
            // they are the ones with vanish, and they rarely really leave that quietly.
            boolean staff = c.rank() != null && staffOnly.get();
            if (!announcesChanges && !staff) continue;
            String who = staff ? c.name() + " (" + c.rank() + ")" : c.name();
            if (c.joined()) {
                // A silent join only means something where joins are normally announced.
                if (announcesChanges) tell(who + " appeared without a join message: they were probably vanished or spectating");
            } else {
                clue(c.name(), "left without a leave message", staff ? Strength.MEDIUM : Strength.WEAK, null);
                if (staff) suspects.get(c.name().toLowerCase(Locale.ROOT)).rank = c.rank();
            }
        }
        said.removeIf(s -> tick - s.tick() > MESSAGE_WINDOW * 3L);
    }

    /**
     * True when the player is still the only member of a scoreboard team. Nametag and tab plugins
     * give each player a team of their own and remove it when they really leave.
     */
    private boolean ownTeamStays(String name) {
        if (mc.level == null) return false;
        var team = mc.level.getScoreboard().getPlayersTeam(name);
        return team != null && team.getPlayers().size() == 1;
    }

    // -- Hidden actors: packets that name an entity the server does not show you ------------------

    private static final double ACTOR_RANGE = 32;

    /**
     * Something was done by entity {@code id}, near {@code where}. If you cannot see that entity
     * although it is close, it is hidden from you; and if it was a player you saw before, it is
     * them, and this is where they are now (ClientPacketListenerMixin).
     */
    public void onActor(int id, Vec3 where, String what) {
        if (!isEnabled() || !vanish.get() || mc.level == null || mc.player == null || id <= 0 || where == null) return;
        if (id == mc.player.getId() || mc.level.getEntity(id) != null) return;
        if (mc.player.position().distanceTo(where) > ACTOR_RANGE) return; // beyond that it may just be out of range
        UUID uuid = playerIds.get(id);
        String name = uuid == null ? null : everSeen.get(uuid);
        BlockPos pos = BlockPos.containing(where);
        String at = " at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
        if (name != null) {
            clue(name, what + " near you", Strength.STRONG, pos);
            ghost(pos, name + " " + what, name + " " + what + at + ", hidden from you: they are there");
        } else {
            ghost(pos, "someone " + what, "Someone you cannot see " + what + at);
        }
    }

    /** An item or arrow was picked up. */
    public void onTakeItem(int itemId, int collectorId) {
        if (mc.level == null) return;
        Entity item = mc.level.getEntity(itemId);
        if (item == null) return;
        String what = item instanceof net.minecraft.world.entity.item.ItemEntity ie
            ? "picked up " + ie.getItem().getHoverName().getString().toLowerCase(Locale.ROOT)
            : "picked up " + a(item.getType().getDescription().getString().toLowerCase(Locale.ROOT));
        onActor(collectorId, item.position(), what);
    }

    /** Something was hurt; the packet says by whom. */
    public void onDamage(int targetId, int causeId, int directId) {
        if (mc.level == null) return;
        Entity target = mc.level.getEntity(targetId);
        if (target == null) return;
        String what = "hurt " + (target == mc.player ? "you" : target.getName().getString());
        // The target's position only stands in for the attacker's in melee, where the two are within
        // reach. A shooter (cause other than the projectile) may be far beyond tracking range, not hidden.
        if (directId == causeId) onActor(causeId, target.position(), what);
        else onActor(directId, target.position(), what);
    }

    /** A projectile appeared; its owner comes with it. */
    public void onProjectile(Entity projectile, int ownerId) {
        if (projectile instanceof net.minecraft.world.entity.projectile.Projectile && ownerId > 0) {
            onActor(ownerId, projectile.position(), "threw or shot " + a(projectile.getType().getDescription().getString().toLowerCase(Locale.ROOT)));
        }
    }

    /** Who is riding something. */
    public void onPassengers(int vehicleId, int[] passengers) {
        if (mc.level == null) return;
        Entity vehicle = mc.level.getEntity(vehicleId);
        // Nametag and hologram plugins mount their text entities on players, and never send you the
        // ones on yourself: something "riding" a player is a nametag, not a hidden player.
        if (vehicle == null || vehicle instanceof Player) return;
        for (int id : passengers) onActor(id, vehicle.position(), "is riding " + a(vehicle.getName().getString().toLowerCase(Locale.ROOT)));
    }

    /** Chat from a player: someone who left the tab list but still talks is still here. */
    public void onPlayerChat(UUID sender) {
        if (!isEnabled() || !vanish.get() || mc.getConnection() == null || sender == null) return;
        if (mc.getConnection().getPlayerInfo(sender) != null) return;
        String name = everSeen.get(sender);
        // After a leave message, or anywhere on a network, they may just be on another server whose chat is shared.
        if (network || name == null || announcedLeaves.contains(name.toLowerCase(Locale.ROOT))) return;
        clue(name, "chatted while not in the tab list", Strength.WEAK, null);
    }

    /**
     * Players the server keeps in your player list but marks as not listed: they exist on this
     * server but the tab list leaves them out, which some vanish setups do. Only real accounts
     * (version 4 ids, or 3 on offline servers) with real names; NPC plugins use version 2.
     */
    private void unlisted(net.minecraft.client.multiplayer.ClientPacketListener connection) {
        Set<PlayerInfo> listed = new HashSet<>(connection.getListedOnlinePlayers());
        // A server that lists nobody at all just does not use the tab list.
        if (listed.isEmpty()) return;
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            if (listed.contains(info)) continue;
            UUID id = info.getProfile().id();
            String name = info.getProfile().name();
            if (id.equals(mc.player.getUUID()) || (id.version() != 4 && id.version() != 3) || !NAME.matcher(name).matches()) continue;
            if (mc.level.getPlayerByUUID(id) != null) continue; // you can see them anyway
            if (unlistedSeen.add(name.toLowerCase(Locale.ROOT))) continue; // twice in a row, not just joining
            clue(name, "known to the server but left off the tab list", Strength.MEDIUM, null);
        }
    }

    // -- Hidden actors: sounds --------------------------------------------------------------------

    private static final double SOUND_RANGE = 32;

    /**
     * A sound the server played at a place (ClientPacketListenerMixin). Sounds a player makes
     * (eating, hits, armour, placing blocks) are sent to everyone near except that player; one
     * with nobody you can see near it was made by someone hidden from you.
     */
    public void onSound(String soundId, net.minecraft.sounds.SoundSource source, double x, double y, double z) {
        if (!isEnabled() || !vanish.get() || mc.level == null || mc.player == null || inWorld < 40) return;
        String what = playerSound(soundId, source);
        if (what == null) return;
        Vec3 at = new Vec3(x, y, z);
        double d = mc.player.position().distanceTo(at);
        if (d < 3 || d > SOUND_RANGE) return;
        // The packet rounds the position to an eighth of a block; anything alive within a few blocks could be its maker.
        if (!mc.level.getEntitiesOfClass(LivingEntity.class, new AABB(BlockPos.containing(at)).inflate(4), e -> e != mc.player).isEmpty()) return;
        BlockPos pos = BlockPos.containing(at);
        ghost(pos, "someone " + what, "Someone you cannot see " + what + " at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()
            + " (" + Math.round(d) + "m away)");
    }

    /** A sound tied to an entity: if you do not have that entity, it is hidden from you. */
    public void onEntitySound(int entityId, String soundId, net.minecraft.sounds.SoundSource source) {
        if (!isEnabled() || !vanish.get() || mc.level == null || mc.player == null) return;
        if (mc.level.getEntity(entityId) != null || !playerIds.containsKey(entityId)) return;
        String what = playerSound(soundId, source);
        UUID uuid = playerIds.get(entityId);
        String name = everSeen.get(uuid);
        if (name != null && what != null) clue(name, what + " (heard, not seen)", Strength.STRONG, null);
    }

    /** What a player did to make this sound, or null when it is not one a player makes. */
    static String playerSound(String id, net.minecraft.sounds.SoundSource source) {
        if (id == null) return null;
        String s = id.startsWith("minecraft:") ? id.substring(10) : id;
        if (s.endsWith(".place") && s.startsWith("block.")) return "placed a block";
        if (source != net.minecraft.sounds.SoundSource.PLAYERS) return null;
        if (s.contains("burp") || s.endsWith(".eat")) return "ate";
        if (s.endsWith(".drink") || s.contains("honey_drink")) return "drank";
        if (s.startsWith("entity.player.attack")) return "attacked";
        if (s.startsWith("entity.player.hurt")) return "got hurt";
        if (s.startsWith("item.armor.equip")) return "put on armour";
        if (s.startsWith("item.shield")) return "used a shield";
        if (s.startsWith("entity.player.levelup")) return "levelled up";
        if (s.startsWith("item.totem")) return "used a totem";
        if (s.contains("bow") || s.contains("crossbow") || s.contains("trident")) return "fired";
        if (s.startsWith("entity.experience_orb")) return "picked up xp";
        if (s.startsWith("item.")) return "used an item";
        if (s.startsWith("entity.player")) return "moved";
        return null;
    }

    private static final Pattern ONLINE = Pattern.compile("(?i)(?:online|players)[^0-9\\n]{0,12}(\\d{1,4})|(\\d{1,4})\\s*/\\s*\\d{1,4}");

    /** The tab list header and footer: many servers print how many are online there. */
    public void onTabList(Component header, Component footer) {
        if (!isEnabled() || !vanish.get() || mc.getConnection() == null || inWorld < 100) return;
        int n = PlayerCounts.headerCount(header.getString() + "\n" + footer.getString());
        if (n < 0) return;
        PlayerCounts.Verdict v = PlayerCounts.compare(n, tab.size() + 1);
        if (v.kind() == PlayerCounts.Kind.NETWORK) {
            markNetwork(n, "The tab header");
            return;
        }
        String note = v.kind() == PlayerCounts.Kind.HIDDEN && !network
            ? "Tab header: " + n + " online, tab list: " + v.shown() + " (" + v.gap() + " hidden)" : null;
        if (note != null && !note.equals(headerNote)) tell(note);
        headerNote = note;
    }

    /** A staff rank from the tab list name or team prefix ("Admin", "T-Mod"), or null. */
    private static String staffRank(PlayerInfo info) {
        StringBuilder text = new StringBuilder();
        if (info.getTabListDisplayName() != null) text.append(info.getTabListDisplayName().getString()).append(' ');
        if (info.getTeam() != null) {
            text.append(info.getTeam().getPlayerPrefix().getString()).append(' ')
                .append(info.getTeam().getPlayerSuffix().getString()).append(' ').append(info.getTeam().getName());
        }
        return RankText.rank(text.toString(), info.getProfile().name());
    }

    /** Turns the Hidden Players HUD on or off with the HUD List setting, when Reveal is on. */
    private void syncHud() {
        if (!isEnabled() || InkyClient.MODULE_MANAGER == null) return;
        var hud = InkyClient.MODULE_MANAGER.getByName("Hidden Players");
        if (hud == null) return;
        if (hudList.get() && !hud.isEnabled()) hud.enable();
        else if (!hudList.get() && hud.isEnabled()) hud.disable();
    }

    // -- Vanish: name completion --------------------------------------------------------------------

    private void probe(net.minecraft.client.multiplayer.ClientPacketListener connection) {
        if (inWorld < 60 || inWorld % PROBE_EVERY != 0) return;
        var root = connection.getCommands().getRoot();
        List<String> known = NAME_COMMANDS.stream().filter(c -> root.getChild(c) != null).toList();
        if (known.isEmpty()) return;
        String command = known.get(probeIndex++ % known.size());
        connection.send(new ServerboundCommandSuggestionPacket(PROBE_ID + NAME_COMMANDS.indexOf(command), "/" + command + " "));
    }

    /** The answer to a completion request: any name offered that the tab list does not show. */
    public void onSuggestions(ClientboundCommandSuggestionsPacket packet) {
        int i = packet.id() - PROBE_ID;
        if (!isEnabled() || !vanish.get() || i < 0 || i >= NAME_COMMANDS.size() || mc.player == null || network) return;
        Set<String> names = lowerNames();
        String me = mc.player.getName().getString().toLowerCase(Locale.ROOT);
        for (var entry : packet.suggestions()) {
            String text = entry.text();
            if (!NAME.matcher(text).matches() || text.chars().noneMatch(Character::isLetter)) continue;
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.equals(me) || names.contains(lower)) continue;
            // Twice, so a player who just left is not counted.
            if (completionHits.merge(lower, 1, Integer::sum) >= 2) {
                clue(text, "completes in /" + NAME_COMMANDS.get(i) + " but is not listed", Strength.MEDIUM, null);
            }
        }
        // A command that completes far more names than the tab list holds lists the whole network.
        if (packet.suggestions().size() > Math.max(30, (tab.size() + 1) * 2)) {
            InkyClient.LOG.info("[Reveal] /{} completes {} names with {} in the tab list: treating it as a network",
                NAME_COMMANDS.get(i), packet.suggestions().size(), tab.size() + 1);
            markNetwork(packet.suggestions().size(), "Name completion");
        }
    }

    private void clue(String name, String clue, Strength strength, BlockPos pos) {
        String key = name.toLowerCase(Locale.ROOT);
        Suspect s = suspects.computeIfAbsent(key, k -> new Suspect(name));
        s.lastClue = tick;
        int before = s.score();
        boolean fresh = !s.clues.containsKey(clue);
        s.clues.put(clue, new Clue(clue, strength, tick, System.currentTimeMillis(), pos == null ? null : pos.immutable()));
        // Say so once they cross the line, and for every new strong clue after that.
        if (s.score() >= SHOW_SCORE && (before < SHOW_SCORE || (fresh && strength == Strength.STRONG))) {
            tell(name + " is probably hidden near you: " + clue);
        } else if (fresh) {
            InkyClient.LOG.info("[Reveal] weak clue for {} ({}): {}", name, strength, clue);
        }
    }

    /** Everyone with any clue at all, shown or not, with what gave each away. */
    public List<Suspect> suspects() {
        return List.copyOf(suspects.values());
    }

    /** The suspects whose clues add up to enough to show, strongest first. */
    public List<Suspect> shownSuspects() {
        List<Suspect> out = new ArrayList<>();
        for (Suspect s : suspects.values()) if (s.score() >= SHOW_SCORE) out.add(s);
        out.sort(Comparator.comparingInt(Suspect::score).reversed());
        return out;
    }

    /** Unseen activity of the last minute, newest first: what, where and when. */
    public List<Ghost> recentGhosts() {
        long now = System.currentTimeMillis();
        List<Ghost> out = new ArrayList<>();
        for (int i = ghostSpots.size() - 1; i >= 0; i--) {
            Ghost g = ghostSpots.get(i);
            if (now - g.time() < 60_000) out.add(g);
        }
        return out;
    }

    // -- Vanish: the server list --------------------------------------------------------------------

    private void pingTick() {
        ServerData current = mc.getCurrentServer();
        if (current == null || mc.hasSingleplayerServer()) return;
        Ping inFlight = ping;
        if (inFlight != null) {
            inFlight.pinger().tick();
            // Each ping fills in its own data, so an answer can never belong to an earlier ping.
            if (inFlight.data().players != null) {
                compare(inFlight.data().players);
                stopPing();
            } else if (tick - inFlight.started() > 200) {
                stopPing();
            }
            return;
        }
        if (tick < nextPing || network) return;
        nextPing = tick + PING_EVERY;
        Ping started = new Ping(new ServerStatusPinger(), new ServerData(current.name, current.ip, ServerData.Type.OTHER), tick);
        ping = started;
        boolean nativeTransport = mc.options.useNativeTransport();
        // Connecting blocks, so not on the game thread.
        PING_THREAD.execute(() -> {
            try {
                started.pinger().pingServer(started.data(), () -> {}, () -> {}, EventLoopGroupHolder.remote(nativeTransport));
            } catch (Exception e) {
                InkyClient.LOG.debug("Reveal: server list ping failed", e);
            }
            // Stopped while connecting (timed out, or you left): close the connection just opened,
            // which stopPing could not see yet.
            if (ping != started) started.pinger().removeAll();
        });
    }

    private void stopPing() {
        Ping stopped = ping;
        ping = null;
        if (stopped != null) stopped.pinger().removeAll();
    }

    private void compare(ServerStatus.Players players) {
        int shown = tab.size() + 1; // and you
        PlayerCounts.Verdict v = PlayerCounts.compare(players.online(), shown);
        lastPing = players.online() + " online, sample " + players.sample().size() + ", tab " + shown + ", " + v.kind();
        if (v.kind() == PlayerCounts.Kind.NETWORK) {
            // Thousands more online than in your tab list are on the network's other servers, not hidden.
            markNetwork(players.online(), "The server list");
            return;
        }
        if (network) return;
        Set<String> names = lowerNames();
        String me = mc.player == null ? "" : mc.player.getName().getString().toLowerCase(Locale.ROOT);
        for (NameAndId p : players.sample()) {
            String lower = p.name().toLowerCase(Locale.ROOT);
            if (NAME.matcher(p.name()).matches() && !lower.equals(me) && !names.contains(lower)) {
                clue(p.name(), "on the server list but not in the tab list", Strength.STRONG, null);
            }
        }
        String note = v.kind() == PlayerCounts.Kind.HIDDEN
            ? "Server list: " + players.online() + " online, tab list: " + shown + " (" + v.gap() + " hidden)"
            : null;
        if (note != null && !note.equals(listNote)) tell(note);
        listNote = note;
    }

    /** The server list and tab list disagreeing by a few on a single server, or null. */
    public String listNote() {
        return listNote != null ? listNote : headerNote;
    }

    // -- Ghost activity -----------------------------------------------------------------------------

    /** A block the server changed; called before the change is applied (ClientPacketListenerMixin). */
    public void onBlock(BlockPos pos, BlockState now) {
        if (!isEnabled() || !ghosts.get() || mc.level == null || mc.player == null || inWorld < 40) return;
        BlockState before = mc.level.getBlockState(pos);
        if (before == now || explained(pos)) return;
        // Every unexplained change counts towards spotting a machine, even ones that are no clue themselves.
        boolean build = before.isAir() != now.isAir();
        recent.add(new Recent(pos.immutable(), tick, build));
        while (recent.size() > 400 || (!recent.isEmpty() && tick - recent.peek().tick() > 1200)) recent.poll();
        if (automated(pos)) return;
        String what = describe(before, now);
        // A plate or wire can also be set off by an item or arrow lying on it.
        if (what != null && (what.startsWith("stepped") || what.startsWith("walked"))
                && !mc.level.getEntities(mc.player, new AABB(pos).inflate(1)).isEmpty()) return;
        if (what != null) ghost(pos, what);
    }

    /**
     * True when the changes around here look like a plugin or a machine rather than a hand: several
     * blocks in one tick, one block changed over and over, or blocks coming and going nearby again
     * and again. The area is then ignored for five minutes and its markers dropped.
     */
    private boolean automated(BlockPos pos) {
        noisy.entrySet().removeIf(e -> tick > e.getValue());
        for (BlockPos n : noisy.keySet()) if (n.distSqr(pos) <= NOISY_RADIUS * NOISY_RADIUS) return true;
        int sameTick = 0, samePos = 0, nearbyBuilds = 0;
        for (Recent r : recent) {
            if (r.tick() == tick) sameTick++;
            if (r.pos().equals(pos) && tick - r.tick() <= 1200) samePos++;
            if (r.build() && tick - r.tick() <= 1200 && r.pos().distSqr(pos) <= 100) nearbyBuilds++;
        }
        if (sameTick <= 3 && samePos < 3 && nearbyBuilds < 5) return false;
        noisy.put(pos.immutable(), tick + 6000);
        ghostSpots.removeIf(g -> g.pos().distSqr(pos) <= NOISY_RADIUS * NOISY_RADIUS);
        return true;
    }

    /** A block event: a chest lid opening, a bell ringing (ClientPacketListenerMixin). */
    public void onBlockEvent(BlockPos pos, Block block, int b0, int b1) {
        if (!isEnabled() || !ghosts.get() || mc.level == null || mc.player == null) return;
        String what = null;
        if ((block instanceof ChestBlock || block instanceof EnderChestBlock || block instanceof ShulkerBoxBlock) && b0 == 1) {
            Integer before = chestCounts.put(pos.immutable(), b1);
            if (b1 > (before == null ? 0 : before)) what = "opened " + a(name(block));
        } else if (block instanceof BellBlock) {
            what = "rang a bell";
        }
        if (what != null && inWorld >= 40 && !explained(pos)) ghost(pos, what);
    }

    /** What a player did to turn {@code before} into {@code now}, or null when it could be anything else. */
    private static String describe(BlockState before, BlockState now) {
        if (before.getBlock() == now.getBlock()) {
            if (before.hasProperty(BlockStateProperties.OPEN) && before.getValue(BlockStateProperties.OPEN) != now.getValue(BlockStateProperties.OPEN)) {
                // Redstone changes "powered" with it; a hand does not.
                boolean powered = before.hasProperty(BlockStateProperties.POWERED)
                    && before.getValue(BlockStateProperties.POWERED) != now.getValue(BlockStateProperties.POWERED);
                boolean handOpened = before.getBlock() instanceof DoorBlock || before.getBlock() instanceof TrapDoorBlock
                    || before.getBlock() instanceof FenceGateBlock || before.getBlock() instanceof BarrelBlock;
                if (!powered && handOpened) return (now.getValue(BlockStateProperties.OPEN) ? "opened " : "closed ") + a(name(now.getBlock()));
            }
            if (before.getBlock() instanceof LeverBlock && before.getValue(BlockStateProperties.POWERED) != now.getValue(BlockStateProperties.POWERED)) {
                return "flipped a lever";
            }
            // Stepped on: vanish plugins that only hide you from view still press these.
            if ((before.getBlock() instanceof PressurePlateBlock || before.getBlock() instanceof TripWireBlock)
                    && !before.getValue(BlockStateProperties.POWERED) && now.getValue(BlockStateProperties.POWERED)) {
                return before.getBlock() instanceof TripWireBlock ? "walked through a tripwire" : "stepped on " + a(name(now.getBlock()));
            }
            if (before.getBlock() instanceof WeightedPressurePlateBlock
                    && before.getValue(BlockStateProperties.POWER) == 0 && now.getValue(BlockStateProperties.POWER) > 0) {
                return "stepped on " + a(name(now.getBlock()));
            }
            return null;
        }
        if (before.isAir() && steady(now)) return "placed " + name(now.getBlock());
        if (now.isAir() && steady(before)) return "broke " + name(before.getBlock());
        return null;
    }

    /** A block that only changes when someone changes it. */
    private static boolean steady(BlockState state) {
        Block b = state.getBlock();
        return !state.isAir() && state.getFluidState().isEmpty() && !state.isRandomlyTicking()
            && !(b instanceof FallingBlock) && !(b instanceof BaseFireBlock) && !(b instanceof MovingPistonBlock)
            && !(b instanceof PistonHeadBlock) && !(b instanceof ScaffoldingBlock) && !(b instanceof SnowLayerBlock)
            && !(b instanceof TntBlock) && b != Blocks.COBWEB
            // Grow or spread on their own, from a neighbour that ticks.
            && !(b instanceof AmethystClusterBlock) && !(b instanceof ChorusPlantBlock) && !(b instanceof ChorusFlowerBlock)
            && !(b instanceof MultifaceBlock) && !(b instanceof SculkBlock) && !(b instanceof SculkSensorBlock)
            && !(b instanceof SculkShriekerBlock) && !(b instanceof PointedDripstoneBlock) && !(b instanceof FrogspawnBlock)
            && !(b instanceof BigDripleafBlock) && !(b instanceof VegetationBlock);
    }

    /** Something you can see could have done it: a player or creature nearby, you, or fire. */
    private boolean explained(BlockPos pos) {
        Vec3 centre = Vec3.atCenterOf(pos);
        // Far off, a change is much more likely the world than someone watching you: not counted.
        if (mc.player.distanceToSqr(centre) > GHOST_RANGE * GHOST_RANGE) return true;
        if (mc.player.distanceToSqr(centre) < 36 && tick - lastInteract < 20) return true;
        AABB area = new AABB(pos).inflate(CAUSE_RANGE);
        if (!mc.level.getEntitiesOfClass(LivingEntity.class, area, e -> e != mc.player && e.isAlive()).isEmpty()) return true;
        for (BlockPos q : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 2, 2))) {
            BlockState s = mc.level.getBlockState(q);
            if (s.getBlock() instanceof BaseFireBlock || s.is(Blocks.LAVA)) return true;
        }
        return false;
    }

    private void ghost(BlockPos pos, String what) {
        ghost(pos, what, "Something " + what + " at " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + " with nobody you can see near it");
    }

    private void ghost(BlockPos pos, String what, String notice) {
        long nowMs = System.currentTimeMillis();
        // One marker for a burst of changes in one place.
        for (int i = ghostSpots.size() - 1; i >= 0; i--) {
            Ghost g = ghostSpots.get(i);
            if (nowMs - g.time() < 5000 && g.pos().distSqr(pos) <= 9) {
                ghostSpots.set(i, new Ghost(pos.immutable(), what, nowMs));
                return;
            }
        }
        ghostSpots.add(new Ghost(pos.immutable(), what, nowMs));
        if (nowMs - lastGhostNotice > 10_000) {
            lastGhostNotice = nowMs;
            tell(notice);
        }
    }

    private static String a(String noun) {
        return ("aeiou".indexOf(noun.isEmpty() ? 'x' : noun.charAt(0)) >= 0 ? "an " : "a ") + noun;
    }

    private static String name(Block block) {
        return block.getName().getString().toLowerCase(Locale.ROOT);
    }

    // -- Drawing ------------------------------------------------------------------------------------

    public void onEvent(RenderWorldEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 cam = ModuleManager.cameraPos();
        long nowMs = System.currentTimeMillis();

        if (ghosts.get() && !ghostSpots.isEmpty()) {
            Ghost prev = null;
            for (Ghost g : ghostSpots) {
                float fade = 1f - (nowMs - g.time()) / (float) GHOST_LIFE;
                float[] c = RenderUtil.rgba(color.argb(), Math.max(0.15f, fade));
                AABB box = new AABB(g.pos()).inflate(0.05).move(-cam.x, -cam.y, -cam.z);
                RenderUtil.box(event.getCollector(), event.getPoseStack(), box, c[0], c[1], c[2], c[3]);
                // Consecutive finds close in time and place are likely one person moving: join them up.
                if (prev != null && g.time() - prev.time() < 20_000 && prev.pos().distSqr(g.pos()) < 24 * 24) {
                    RenderUtil.line(event.getCollector(), event.getPoseStack(),
                        Vec3.atCenterOf(prev.pos()).subtract(cam), Vec3.atCenterOf(g.pos()).subtract(cam), c[0], c[1], c[2], c[3] * 0.6f);
                }
                prev = g;
            }
        }

        // While streaming the see-through body is off (see seeThrough), so box invisible players on the overlay.
        if (invisible.get() && StreamProof.active()) {
            List<AABB> boxes = new ArrayList<>();
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e == mc.player || !e.isInvisible() || !(e instanceof LivingEntity)) continue;
                if (!(e instanceof Player) && !invisibleMobs.get()) continue;
                boxes.add(e.getBoundingBox().move(-cam.x, -cam.y, -cam.z));
            }
            float[] c = RenderUtil.rgba(0xFFFFFFFF, 0.6f);
            if (!boxes.isEmpty()) RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
        }
    }

    private static final int LABEL_H = 14, PAD = 5, GAP = 5;

    /** A tag over each ghost marker; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || !ghosts.get() || ghostSpots.isEmpty() || mc.player == null || !WorldToScreen.begin()) return;
        Vec3 cam = WorldToScreen.cameraPos();
        record Tag(Ghost ghost, WorldToScreen.Point point, double dist) {}
        List<Tag> tags = new ArrayList<>();
        for (Ghost gh : ghostSpots) {
            Vec3 top = Vec3.atCenterOf(gh.pos()).add(0, 0.9, 0);
            WorldToScreen.Point pt = WorldToScreen.project(top.x, top.y, top.z);
            if (pt != null) tags.add(new Tag(gh, pt, Math.sqrt(cam.distanceToSqr(top))));
        }
        tags.sort(Comparator.comparingDouble(Tag::dist).reversed());
        Font font = mc.font;
        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        try {
            // Nearest first, so it keeps its place; farther tags that would cover it move up.
            List<int[]> placed = new ArrayList<>();
            List<Runnable> draws = new ArrayList<>();
            for (int i = tags.size() - 1; i >= 0; i--) {
                Tag t = tags.get(i);
                int w = tagWidth(font, t.ghost(), t.dist());
                int x = (int) t.point().x() - w / 2;
                int y = (int) t.point().y() - LABEL_H;
                boolean moved = true;
                while (moved) {
                    moved = false;
                    for (int[] r : placed) {
                        if (x < r[0] + r[2] && x + w > r[0] && y < r[1] + LABEL_H + 2 && y + LABEL_H + 2 > r[1]) {
                            y = r[1] - LABEL_H - 2;
                            moved = true;
                        }
                    }
                }
                placed.add(new int[] {x, y, w});
                float dy = y - ((int) t.point().y() - LABEL_H);
                draws.add(0, () -> drawTag(g, font, t.ghost(), new WorldToScreen.Point(t.point().x(), t.point().y() + dy, t.point().depth(), t.point().unitsPerBlock()), t.dist()));
            }
            draws.forEach(Runnable::run);
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    /** Width of a ghost tag on screen, after its distance scaling. */
    private int tagWidth(Font font, Ghost gh, double dist) {
        int badgeW = Draw.width(font, "GHOST", Draw.Face.SM) + 8;
        String ago = ((System.currentTimeMillis() - gh.time()) / 1000) + "s ago";
        int w = PAD * 2 + badgeW + GAP + Draw.width(font, gh.what()) + GAP + Draw.width(font, ago) + GAP + Draw.width(font, Math.round(dist) + "m");
        float scale = 1f - 0.2f * (float) Math.max(0, Math.min(1, (dist - 16) / 80));
        return Math.round(w * scale);
    }

    private void drawTag(GuiGraphicsExtractor g, Font font, Ghost gh, WorldToScreen.Point pt, double dist) {
        String badge = "GHOST";
        String what = gh.what();
        String ago = ((System.currentTimeMillis() - gh.time()) / 1000) + "s ago";
        String distText = Math.round(dist) + "m";
        int badgeW = Draw.width(font, badge, Draw.Face.SM) + 8;
        int w = PAD * 2 + badgeW + GAP + Draw.width(font, what) + GAP + Draw.width(font, ago) + GAP + Draw.width(font, distText);
        float scale = 1f - 0.2f * (float) Math.max(0, Math.min(1, (dist - 16) / 80));
        int accent = color.argb();

        g.pose().pushMatrix();
        g.pose().translate(pt.x(), pt.y());
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        int x = -w / 2, y = -LABEL_H;
        Draw.shadow(g, x, y, w, LABEL_H, 5, 4, 0x70000000);
        Draw.round(g, x, y, w, LABEL_H, 5, 0xA0000000 | (accent & 0xFFFFFF));
        Draw.round(g, x + 1, y + 1, w - 2, LABEL_H - 2, 4, 0xF0121218);
        int tx = x + PAD, ty = y + 3;
        Draw.round(g, tx, y + 3, badgeW, 8, 3, 0x40000000 | (accent & 0xFFFFFF));
        Draw.str(g, font, badge, tx + 4, y + 4, accent, Draw.Face.SM);
        tx += badgeW + GAP;
        Draw.str(g, font, what, tx, ty, Palette.TEXT_HI);
        tx += Draw.width(font, what) + GAP;
        Draw.str(g, font, ago, tx, ty, Palette.TEXT_MID);
        tx += Draw.width(font, ago) + GAP;
        Draw.str(g, font, distText, tx, ty, Palette.TEXT_LO);
        g.pose().popMatrix();
    }

    private void tell(String text) {
        InkyClient.LOG.info("[Reveal] {}", text);
        if (notify.get()) InkyClient.NOTIFICATIONS.push(text, false);
    }

    @Override
    public String getInfo() {
        int n = spectating.size() + shownSuspects().size();
        return n == 0 ? null : Integer.toString(n);
    }

    /** For tests: what the last server list ping said. */
    public String lastPing() {
        return lastPing;
    }

    /** For tests. */
    public int ghostCount() {
        return ghostSpots.size();
    }
}
