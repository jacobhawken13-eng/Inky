package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.RenderUtil;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.handshake.HandshakeProtocols;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.status.StatusProtocols;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Holds back, delays or drops the packets you pick, in either direction.
 *
 * <ul>
 *   <li><b>Hold.</b> The packets wait in a queue, in order, until you turn this off, the Hold Time
 *       runs out, or {@code .packets release}. Held going out, the server sees you standing still
 *       and then gets everything at once (what other clients call Blink); held coming in, the world
 *       stops for you and then catches up. Pulse lets them go every Hold Time and starts again.</li>
 *   <li><b>Delay.</b> Each packet goes on late by the same time, order kept: a steady extra ping,
 *       one way or both.</li>
 *   <li><b>Drop.</b> The packets never arrive.</li>
 * </ul>
 * Which packets is set by group, or one by one: every packet the game has can be put on the list
 * (the PACKETS bar on this module's page, or {@code .packets add}), and a listed packet is always
 * acted on, whatever the groups say. Only Listed Packets leaves the groups out altogether. Packets
 * not picked pass as usual, so they overtake the held ones: hold only Movement and you can still
 * hit and open chests from where the server has you. The list is kept in inky-packets.json. It
 * offers the packets of every phase of a connection, not only play; outside a world a listed
 * packet can be dropped but not held or delayed.
 *
 * <p>What a vanilla server makes of it, from its own code:
 * <ul>
 *   <li><b>Keep-alives.</b> It asks every 15 seconds and kicks you at the next ask if the last one
 *       is still unanswered, or at once for an answer it is not waiting for
 *       ({@code ServerCommonPacketListenerImpl.keepConnectionAlive}, {@code handleKeepAlive}). So
 *       Keep Connection lets those through whatever else is held, and throwing a hold away still
 *       sends the answers that were in it.</li>
 *   <li><b>Floating.</b> If the last movement it got had you in the air and not falling, it goes on
 *       counting that every tick it hears nothing, and kicks you for flying after 80 ticks
 *       ({@code ServerGamePacketListenerImpl.tickPlayer}). Start On Ground waits for a movement
 *       sent from the ground before anything is held or dropped.</li>
 *   <li><b>Letting go.</b> Movement packets are checked one by one, so a held walk is accepted
 *       step by step. But past five movement packets in one server tick they may together cover
 *       only 10 blocks from where the tick began, and the first one over is thrown back with all
 *       that follow ({@code handleMovePlayer}: "moved too quickly"). A long hold sent as one burst
 *       is therefore undone. Release Rate lets it go over a few ticks instead, never more than 4
 *       blocks of travel in one, with whatever you do meanwhile queued behind it.</li>
 * </ul>
 * Anti-cheats that pair every movement with a ping (Grim) see movement stop while pings go on, or
 * with Keep Connection off see your ping jump; either can be flagged.
 *
 * <p>It only ever acts while you are in a world: joining, configuration and leaving are never
 * touched, and whatever is held is let go before the connection changes phase.
 */
public class PacketControl extends Module {

    public static PacketControl INSTANCE;

    public enum Action { HOLD, DELAY, DROP }
    public enum OnRelease { SEND, DISCARD }

    public final EnumSetting<Action> action = register(new EnumSetting<>("Action",
        "Hold keeps packets until released; Delay sends each one late; Drop throws them away", Action.HOLD));
    public final NumberSetting<Float> holdTime = register(new NumberSetting<>("Hold Time",
        "Seconds to hold for, then let go and turn off (0 = until you turn it off)", 0f, 0f, 60f));
    public final BooleanSetting pulse = register(new BooleanSetting("Pulse",
        "When Hold Time runs out, let the packets go and start holding again", false));
    public final EnumSetting<OnRelease> onRelease = register(new EnumSetting<>("When Turned Off",
        "Send delivers what was held; Discard throws away what you held going out and puts you back where the server has you", OnRelease.SEND));
    public final NumberSetting<Integer> releaseRate = register(new NumberSetting<>("Release Rate",
        "Packets let go each tick when a hold ends, so a long hold is not one burst the server throws back (0 = all at once)", 20, 0, 200));
    public final BooleanSetting startOnGround = register(new BooleanSetting("Start On Ground",
        "Hold or drop nothing until a movement from the ground has gone out: stopped in mid-air, a server kicks you for flying after 4 seconds", true));
    public final NumberSetting<Integer> delay = register(new NumberSetting<>("Delay",
        "Milliseconds each packet is late by", 300, 20, 5000));

    public final BooleanSetting onlyListed = register(new BooleanSetting("Only Listed Packets",
        "Act on the packets in the list below and no others, leaving the groups out", false));

    public final BooleanSetting outMovement = register(new BooleanSetting("Out: Movement",
        "Your position, rotation, sprint and sneak, vehicle moves and teleport confirmations", true));
    public final BooleanSetting outActions = register(new BooleanSetting("Out: Actions",
        "Hits, use and place, digging, arm swings and hotbar slot changes", true));
    public final BooleanSetting outInventory = register(new BooleanSetting("Out: Inventory",
        "Clicks in inventories and containers, and closing them", true));
    public final BooleanSetting outOther = register(new BooleanSetting("Out: Everything Else",
        "Chat, commands, settings and whatever the other groups do not cover", true));

    public final BooleanSetting inEntities = register(new BooleanSetting("In: Entity Movement",
        "Where other players and mobs are: they freeze, or lag behind", false));
    public final BooleanSetting inKnockback = register(new BooleanSetting("In: Knockback",
        "Velocity the server gives you, from hits and explosions", false));
    public final BooleanSetting inCorrections = register(new BooleanSetting("In: Corrections",
        "The server moving you (rubber-banding, teleports). Dropped, the server ignores your movement until you rejoin", false));
    public final BooleanSetting inOther = register(new BooleanSetting("In: Everything Else",
        "Blocks, chunks, chat, health, inventories and whatever the other groups do not cover", false));

    public final BooleanSetting keepAlive = register(new BooleanSetting("Keep Connection",
        "Always let keep-alives and pings through, so a long hold does not time you out", true));
    public final BooleanSetting showServer = register(new BooleanSetting("Show Server Position",
        "Box where the server last heard you were, while your movement is held or late", true));
    public final ColorSetting color = register(new ColorSetting("Colour", "Server position box colour", 0xFFFF9F43));
    public final BooleanSetting log = register(new BooleanSetting("Log",
        "Write every packet held, delayed or dropped to the game log", false));

    private enum In { ENTITIES, KNOCKBACK, CORRECTIONS, OTHER }

    /** A packet waiting, with what puts it back on its way. Due at Long.MAX_VALUE means held. */
    private record Held(long id, long due, Runnable release, Packet<?> packet) {}

    private static final long HELD = Long.MAX_VALUE;
    /** Set on a thread while it lets held packets go, so they pass this module the second time. */
    private static final ThreadLocal<Boolean> RELEASING = ThreadLocal.withInitial(() -> false);

    private final ConcurrentLinkedDeque<Held> outQueue = new ConcurrentLinkedDeque<>();
    private final ConcurrentLinkedDeque<Held> inQueue = new ConcurrentLinkedDeque<>();
    private final Object outLock = new Object();
    private final AtomicLong ids = new AtomicLong();
    /** Incoming packets up to this id are let go on the network thread, whatever they were due. */
    private volatile long inFlushUpTo = -1;
    /** The network thread of the connection, the only one incoming packets are replayed on. */
    private volatile Executor inLoop;
    /** Where the server last heard you were. */
    private volatile Vec3 serverPos;
    private volatile int dropped;
    private volatile long holdStarted;
    private boolean discard;
    /** False while Start On Ground is still waiting for a movement sent from the ground. */
    private volatile boolean armed = true;
    /** True once this is off but a hold is still going out, a few packets a tick. */
    private volatile boolean draining;
    /** The server moved you: where it has you is where you are, once the game has handled that. */
    private volatile boolean corrected;

    /** Most blocks of travel let go in one tick. Two ticks' worth landing in one server tick still pass its 10. */
    private static final double RELEASE_STEP = 4.0;

    public PacketControl() {
        super("PacketControl", "Hold, delay or drop the packets you pick, going out or coming in", Category.MISC);
        INSTANCE = this;
        holdTime.visibleWhen(() -> action.getValue() == Action.HOLD);
        pulse.visibleWhen(() -> action.getValue() == Action.HOLD && holdTime.asFloat() > 0);
        onRelease.visibleWhen(() -> action.getValue() == Action.HOLD);
        delay.visibleWhen(() -> action.getValue() == Action.DELAY);
        releaseRate.visibleWhen(() -> action.getValue() == Action.HOLD);
        startOnGround.visibleWhen(() -> action.getValue() != Action.DELAY);
        color.visibleWhen(showServer::get);
        for (BooleanSetting group : List.of(outMovement, outActions, outInventory, outOther, inEntities, inKnockback, inCorrections, inOther, keepAlive)) {
            group.visibleWhen(() -> !onlyListed.get());
        }
        loadListed();
    }

    // -- The list: packets picked one by one ------------------------------------------------------

    private static final Path FILE = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("inky-packets.json");
    private static volatile List<PacketType<?>> allPackets;

    /** The packets on the list, as {@link #key} names, in the order added. Replaced whole on a change. */
    private volatile Set<String> listed = Set.of();
    /** The same as packet types, worked out when first needed: the game's packet tables load late. */
    private volatile Set<PacketType<?>> listedTypes;

    /**
     * Every packet the game has, of every phase of a connection (handshake, status, login,
     * configuration and play), going out first, then coming in. One the phases share, such as
     * keep_alive, is in once.
     */
    public static List<PacketType<?>> allPackets() {
        List<PacketType<?>> all = allPackets;
        if (all == null) {
            Set<PacketType<?>> found = new LinkedHashSet<>();
            for (net.minecraft.network.ProtocolInfo.DetailsProvider protocol : List.of(
                    GameProtocols.SERVERBOUND_TEMPLATE, ConfigurationProtocols.SERVERBOUND_TEMPLATE, LoginProtocols.SERVERBOUND_TEMPLATE,
                    StatusProtocols.SERVERBOUND_TEMPLATE, HandshakeProtocols.SERVERBOUND_TEMPLATE,
                    GameProtocols.CLIENTBOUND_TEMPLATE, ConfigurationProtocols.CLIENTBOUND_TEMPLATE, LoginProtocols.CLIENTBOUND_TEMPLATE,
                    StatusProtocols.CLIENTBOUND_TEMPLATE)) {
                protocol.details().listPackets((type, id) -> found.add(type));
            }
            allPackets = all = List.copyOf(found);
        }
        return all;
    }

    public static boolean outgoing(PacketType<?> type) { return type.flow() == PacketFlow.SERVERBOUND; }

    /** "out:move_player_pos": the name a packet goes by in the list, the file and the command. */
    public static String key(PacketType<?> type) { return (outgoing(type) ? "out:" : "in:") + type.id().getPath(); }

    public Set<String> listed() { return listed; }

    public boolean isListed(PacketType<?> type) {
        if (listed.isEmpty()) return false;
        Set<PacketType<?>> types = listedTypes;
        if (types == null) {
            Set<String> keys = listed;
            Set<PacketType<?>> found = new java.util.HashSet<>();
            for (PacketType<?> t : allPackets()) if (keys.contains(key(t))) found.add(t);
            listedTypes = types = found;
        }
        return types.contains(type);
    }

    public void addListed(PacketType<?> type) {
        Set<String> next = new LinkedHashSet<>(listed);
        if (next.add(key(type))) setListed(next);
    }

    public void removeListed(PacketType<?> type) {
        Set<String> next = new LinkedHashSet<>(listed);
        if (next.remove(key(type))) setListed(next);
    }

    public void clearListed() { setListed(new LinkedHashSet<>()); }

    private void setListed(Set<String> next) {
        listed = java.util.Collections.unmodifiableSet(next);
        listedTypes = null;
        try {
            Files.writeString(FILE, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(next));
        } catch (Exception e) {
            InkyClient.LOG.warn("Could not write {}", FILE, e);
        }
    }

    private void loadListed() {
        try {
            if (!Files.exists(FILE)) return;
            Set<String> read = new LinkedHashSet<>();
            for (var e : com.google.gson.JsonParser.parseString(Files.readString(FILE)).getAsJsonArray()) read.add(e.getAsString());
            listed = java.util.Collections.unmodifiableSet(read);
        } catch (Exception e) {
            InkyClient.LOG.warn("Could not read {}", FILE, e);
        }
    }

    // -- Switching ---------------------------------------------------------------------------------

    @Override
    protected void onEnable() {
        holdStarted = System.currentTimeMillis();
        dropped = 0;
        discard = false;
        draining = false; // what was still going out stays in the queue, ahead of what comes now
        corrected = false;
        LocalPlayer p = mc.player;
        serverPos = p == null ? null : p.position();
        armed = !startOnGround.get() || p == null || p.onGround() || p.getAbilities().mayfly || p.isPassenger() || p.isSpectator();
        if (!armed && action.getValue() != Action.DELAY) {
            InkyClient.NOTIFICATIONS.push("PacketControl: starts when you are on the ground", false);
        }
    }

    @Override
    protected void onDisable() {
        boolean back = discard || (action.getValue() == Action.HOLD && onRelease.getValue() == OnRelease.DISCARD);
        discard = false;
        if (back) discardOutgoing();
        else if (releaseRate.asInt() > 0 && heldOut() > releaseRate.asInt()) draining = true; // goes out in tick()
        else releaseOutgoing(true);
        // What came in is always delivered: a world missing half its updates cannot be put right.
        releaseIncoming();
    }

    @Override
    public void onWorldChanged() {
        // The connection is gone, and with it anything held for it. Off, so the next join is untouched.
        synchronized (outLock) { outQueue.clear(); }
        draining = false;
        if (isEnabled()) disable();
    }

    /** Holds from now, for this many seconds (0 = until turned off). For the command. */
    public void startHold(float seconds) {
        action.setValue(Action.HOLD);
        holdTime.setValue(seconds);
        restart();
    }

    /** Delays from now by this many milliseconds. For the command. */
    public void startDelay(int millis) {
        action.setValue(Action.DELAY);
        delay.setValue(millis);
        restart();
    }

    /** Drops from now. For the command. */
    public void startDrop() {
        action.setValue(Action.DROP);
        restart();
    }

    private void restart() {
        if (isEnabled()) holdStarted = System.currentTimeMillis();
        else enable();
    }

    /** Turns off, throwing away what was held going out and putting you back where the server has you. */
    public void cancel() {
        if (!isEnabled()) return;
        discard = true;
        disable();
    }

    /** True while incoming packets have to come past this: it is on, or still has some to hand on. */
    public boolean watchesIncoming() { return isEnabled() || !inQueue.isEmpty(); }

    /** True while a hold that has ended is still going out. */
    public boolean draining() { return draining; }

    public int heldOut() { return outQueue.size(); }
    public int heldIn() { return inQueue.size(); }
    public int droppedCount() { return dropped; }

    // -- Outgoing (ConnectionMixin, any thread) ----------------------------------------------------

    /** True when this packet is not to go out now: it was queued or dropped. */
    public boolean onOutgoing(Connection connection, Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        boolean on = isEnabled();
        if (RELEASING.get() || !(on || draining)) return false;
        var net = mc.getConnection();
        if (mc.player == null || net == null || net.getConnection() != connection) {
            return on && connection.getSending() == PacketFlow.SERVERBOUND && dropOutsidePlay("out", packet, isListed(packet.type()));
        }
        if (packet.isTerminal()) {
            // Leaving the play phase: nothing may stay behind it.
            releaseOutgoing(true);
            draining = false;
            return false;
        }
        if (!on) {
            // A hold is still going out: this goes behind it, so the server gets everything in order.
            if (isKeepAlive(packet)) return false;
            synchronized (outLock) {
                if (outQueue.isEmpty()) {
                    draining = false;
                    return false;
                }
                outQueue.add(new Held(ids.incrementAndGet(), 0, () -> connection.send(packet, listener, flush), packet));
            }
            return true;
        }
        if (!armed && action.getValue() != Action.DELAY) {
            // Start On Ground: everything passes until the server has you standing on something.
            if (packet instanceof ServerboundMovePlayerPacket move && move.isOnGround()) {
                armed = true;
                holdStarted = System.currentTimeMillis();
            }
            notePosition(packet);
            return false;
        }
        if (!affectsOut(packet)) {
            notePosition(packet);
            return false;
        }
        Action a = action.getValue();
        if (a == Action.DROP) {
            dropped++;
            note("out", "dropped", packet);
            return true;
        }
        long due = a == Action.HOLD ? HELD : System.currentTimeMillis() + delay.asInt();
        synchronized (outLock) {
            outQueue.add(new Held(ids.incrementAndGet(), due, () -> connection.send(packet, listener, flush), packet));
        }
        note("out", a == Action.HOLD ? "held" : "delayed", packet);
        return true;
    }

    /**
     * Outside a world (pinging, logging in, configuration): a listed packet can be dropped, and that
     * is all. Held or delayed there, a packet would outlive its phase, and each phase has its own
     * packet numbering, so it could not be sent or read any more.
     */
    private boolean dropOutsidePlay(String direction, Packet<?> packet, boolean listed) {
        if (!listed || action.getValue() != Action.DROP) return false;
        dropped++;
        note(direction, "dropped", packet);
        return true;
    }

    private static boolean isKeepAlive(Packet<?> p) {
        return p instanceof ServerboundKeepAlivePacket || p instanceof ServerboundPongPacket;
    }

    private boolean affectsOut(Packet<?> p) {
        if (isListed(p.type())) return true;
        if (onlyListed.get()) return false;
        if (isKeepAlive(p)) return !keepAlive.get() && outOther.get();
        if (p instanceof ServerboundMovePlayerPacket || p instanceof ServerboundMoveVehiclePacket || p instanceof ServerboundPaddleBoatPacket
                || p instanceof ServerboundAcceptTeleportationPacket || p instanceof ServerboundPlayerInputPacket
                || p instanceof ServerboundPlayerCommandPacket || p instanceof ServerboundClientTickEndPacket) {
            return outMovement.get();
        }
        if (p instanceof ServerboundInteractPacket || p instanceof ServerboundAttackPacket || p instanceof ServerboundUseItemOnPacket
                || p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerActionPacket || p instanceof ServerboundSwingPacket
                || p instanceof ServerboundSetCarriedItemPacket) {
            return outActions.get();
        }
        if (p instanceof ServerboundContainerClickPacket || p instanceof ServerboundContainerClosePacket
                || p instanceof ServerboundContainerButtonClickPacket || p instanceof ServerboundSetCreativeModeSlotPacket) {
            return outInventory.get();
        }
        return outOther.get();
    }

    /** A position that really goes out is where the server has you from then on. */
    private void notePosition(Packet<?> p) {
        if (p instanceof ServerboundMovePlayerPacket move && move.hasPosition()) {
            serverPos = new Vec3(move.getX(0), move.getY(0), move.getZ(0));
        }
    }

    /** Sends what is waiting to go out: all of it, or only what is due. In order either way. */
    private void releaseOutgoing(boolean all) {
        boolean holding = isEnabled() && action.getValue() == Action.HOLD;
        long now = System.currentTimeMillis();
        synchronized (outLock) {
            RELEASING.set(true);
            try {
                for (Held h; (h = outQueue.peek()) != null; ) {
                    // A packet held before the action was changed away from Hold counts as due.
                    boolean due = h.due() == HELD ? !holding : h.due() <= now;
                    if (!all && !due) break;
                    outQueue.poll();
                    notePosition(h.packet());
                    h.release().run();
                }
            } finally {
                RELEASING.set(false);
            }
        }
    }

    /** Each tick, whether this is on or not: sends the next part of a hold that is being let go. */
    public static void tick() {
        PacketControl control = INSTANCE;
        if (control != null && control.draining) control.drainStep();
    }

    /**
     * The next few packets of a hold that has ended: up to Release Rate of them, and no further than
     * {@link #RELEASE_STEP} blocks from where this tick's part began, which is how the server
     * measures it (from your position at the start of its tick).
     */
    private void drainStep() {
        if (mc.getConnection() == null) {
            synchronized (outLock) { outQueue.clear(); }
            draining = false;
            return;
        }
        Vec3 from = serverPos;
        int budget = Math.max(1, releaseRate.asInt());
        synchronized (outLock) {
            RELEASING.set(true);
            try {
                boolean sentMove = false;
                for (Held h; budget > 0 && (h = outQueue.peek()) != null; budget--) {
                    if (h.packet() instanceof ServerboundMovePlayerPacket move && move.hasPosition()) {
                        double dx = move.getX(0) - (from == null ? move.getX(0) : from.x), dy = move.getY(0) - (from == null ? move.getY(0) : from.y),
                            dz = move.getZ(0) - (from == null ? move.getZ(0) : from.z);
                        // One position always goes, or a single step longer than the limit would never leave.
                        if (sentMove && dx * dx + dy * dy + dz * dz > RELEASE_STEP * RELEASE_STEP) break;
                        sentMove = true;
                    }
                    outQueue.poll();
                    notePosition(h.packet());
                    h.release().run();
                }
            } finally {
                RELEASING.set(false);
            }
            if (outQueue.isEmpty()) draining = false;
        }
    }

    /** The server moved you (ClientPacketListenerMixin): what it has is no longer what was last sent. */
    public void onServerCorrection() {
        serverCorrections++;
        if (isEnabled()) corrected = true;
    }

    /** Times the server has moved you, for tests. */
    public static volatile int serverCorrections;

    /** Throws away what is waiting to go out, and puts you back where the server has you. */
    private void discardOutgoing() {
        boolean moved;
        synchronized (outLock) {
            moved = outQueue.stream().anyMatch(h -> h.packet() instanceof ServerboundMovePlayerPacket);
            // The answers to keep-alives and pings still go: the server kicks for one it never gets.
            outQueue.removeIf(h -> !isKeepAlive(h.packet()));
        }
        releaseOutgoing(true);
        LocalPlayer p = mc.player;
        Vec3 at = serverPos;
        if (moved && p != null && at != null) {
            p.setPos(at.x, at.y, at.z);
            p.setDeltaMovement(Vec3.ZERO);
        }
    }

    // -- Incoming (ConnectionReadMixin, the connection's network thread) ---------------------------

    /**
     * True when this packet is not to be handled now: it was queued or dropped. {@code replay} hands
     * it to the game as if it had just arrived, and is only ever run on {@code loop}.
     */
    public boolean onIncoming(Connection connection, Packet<?> packet, Executor loop, Runnable replay) {
        // The integrated server's connections come through the same class: only the client's own.
        if (connection.getReceiving() != PacketFlow.CLIENTBOUND) return false;
        inLoop = loop;
        drainIncoming(); // whatever has been let go is handled first, so nothing arrives out of order
        if (!isEnabled()) return false;
        if (mc.player == null) return dropOutsidePlay("in", packet, listedIn(packet));
        if (packet.isTerminal() || packet instanceof ClientboundDisconnectPacket) {
            inFlushUpTo = ids.get();
            drainIncoming();
            return false;
        }
        if (!affectsIn(packet)) return false;
        Action a = action.getValue();
        if (a == Action.DROP) {
            dropped++;
            note("in", "dropped", packet);
            return true;
        }
        long due = a == Action.HOLD ? HELD : System.currentTimeMillis() + delay.asInt();
        inQueue.add(new Held(ids.incrementAndGet(), due, replay, packet));
        note("in", a == Action.HOLD ? "held" : "delayed", packet);
        return true;
    }

    private boolean affectsIn(Packet<?> p) {
        if (listedIn(p)) return true;
        if (onlyListed.get()) return false;
        if (p instanceof ClientboundKeepAlivePacket || p instanceof ClientboundPingPacket) return !keepAlive.get() && inOther.get();
        return switch (groupIn(p)) {
            case ENTITIES -> inEntities.get();
            case KNOCKBACK -> inKnockback.get();
            case CORRECTIONS -> inCorrections.get();
            case OTHER -> inOther.get();
        };
    }

    /** True for a listed packet, or a bundle with one in it: a bundle is handled as one. */
    private boolean listedIn(Packet<?> p) {
        if (listed.isEmpty()) return false;
        if (p instanceof BundlePacket<?> bundle) {
            for (Packet<?> sub : bundle.subPackets()) if (listedIn(sub)) return true;
            return false;
        }
        return isListed(p.type());
    }

    private In groupIn(Packet<?> p) {
        if (p instanceof BundlePacket<?> bundle) {
            // A bundle is handled as one: it goes by the most particular thing in it.
            In best = In.OTHER;
            for (Packet<?> sub : bundle.subPackets()) {
                In g = groupIn(sub);
                if (g.ordinal() < best.ordinal()) best = g;
            }
            return best;
        }
        if (p instanceof ClientboundSetEntityMotionPacket motion) {
            LocalPlayer me = mc.player;
            return me != null && motion.id() == me.getId() ? In.KNOCKBACK : In.ENTITIES;
        }
        if (p instanceof ClientboundExplodePacket explode) return explode.playerKnockback().isPresent() ? In.KNOCKBACK : In.OTHER;
        if (p instanceof ClientboundPlayerPositionPacket) return In.CORRECTIONS;
        if (p instanceof ClientboundMoveEntityPacket || p instanceof ClientboundTeleportEntityPacket
                || p instanceof ClientboundEntityPositionSyncPacket || p instanceof ClientboundRotateHeadPacket) {
            return In.ENTITIES;
        }
        return In.OTHER;
    }

    /** Hands on every incoming packet that has been let go or is due. Network thread only. */
    private void drainIncoming() {
        if (inQueue.isEmpty()) return;
        boolean holding = isEnabled() && action.getValue() == Action.HOLD;
        long now = System.currentTimeMillis();
        for (Held h; (h = inQueue.peek()) != null; ) {
            boolean due = h.due() == HELD ? !holding : h.due() <= now;
            if (h.id() > inFlushUpTo && !due) break;
            inQueue.poll();
            h.release().run();
        }
    }

    /** Lets go of everything that has come in so far. */
    private void releaseIncoming() {
        inFlushUpTo = ids.get();
        scheduleDrain();
    }

    private void scheduleDrain() {
        Executor loop = inLoop;
        if (loop == null || inQueue.isEmpty()) return;
        try {
            loop.execute(this::drainIncoming);
        } catch (RejectedExecutionException closed) {
            inQueue.clear(); // the connection has shut down: there is nothing to hand them to
        }
    }

    // -- Timing ------------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (corrected && mc.player != null) {
            // Handled by now: you stand where the server put you.
            corrected = false;
            serverPos = mc.player.position();
        }
        pump();
        if (!armed) return; // nothing is held yet, so no time has run
        if (action.getValue() != Action.HOLD || holdTime.asFloat() <= 0) return;
        if (System.currentTimeMillis() - holdStarted < (long) (holdTime.asFloat() * 1000)) return;
        if (pulse.get()) {
            releaseOutgoing(true);
            releaseIncoming();
            holdStarted = System.currentTimeMillis();
        } else {
            int out = heldOut(), in = heldIn();
            disable();
            InkyClient.NOTIFICATIONS.push("PacketControl: hold over, " + out + " out and " + in + " in let go", true);
        }
    }

    /** Sends on whatever a delay has finished with. Run every tick and every frame, for finer timing. */
    private void pump() {
        if (!outQueue.isEmpty()) releaseOutgoing(false);
        Held head = inQueue.peek();
        if (head != null && (head.due() <= System.currentTimeMillis() || action.getValue() != Action.HOLD)) scheduleDrain();
    }

    public void onEvent(RenderWorldEvent event) {
        pump();
        LocalPlayer p = mc.player;
        Vec3 at = serverPos;
        if (!showServer.get() || p == null || at == null || !outMovement.get() || action.getValue() == Action.DROP) return;
        if (p.position().distanceToSqr(at) < 0.25) return; // on top of you: nothing to show
        Vec3 cam = ModuleManager.cameraPos();
        AABB box = p.getDimensions(p.getPose()).makeBoundingBox(at).move(-cam.x, -cam.y, -cam.z);
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.box(event.getCollector(), event.getPoseStack(), box, c[0], c[1], c[2], c[3]);
    }

    private void note(String direction, String what, Packet<?> packet) {
        if (log.get()) InkyClient.LOG.info("[packets] {} {} {}", direction, what, packet.type().id());
    }

    @Override
    public String getInfo() {
        return switch (action.getValue()) {
            case DROP -> "Drop " + dropped;
            case DELAY -> "Delay " + delay.asInt() + "ms";
            case HOLD -> {
                String held = "Hold " + (heldOut() + heldIn());
                if (holdTime.asFloat() <= 0 || !isEnabled()) yield held;
                double left = Math.max(0, holdTime.asFloat() - (System.currentTimeMillis() - holdStarted) / 1000.0);
                yield held + String.format(Locale.ROOT, " %.1fs", left);
            }
        };
    }

    /** One line on what it is doing now, for the command. */
    public String status() {
        if (!isEnabled()) return draining ? "off; letting go, " + heldOut() + " still to send" : "off";
        if (!armed && action.getValue() != Action.DELAY) return "waiting until you are on the ground";
        return getInfo().toLowerCase(Locale.ROOT) + "; waiting: " + heldOut() + " out, " + heldIn() + " in; dropped " + dropped;
    }
}
