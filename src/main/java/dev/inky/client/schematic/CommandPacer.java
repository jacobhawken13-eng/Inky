package dev.inky.client.schematic;

import dev.inky.client.InkyClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Properties;

/**
 * Every command a paste sends goes out through here, at a rate the server takes.
 *
 * <p>Vanilla servers do not limit an operator's commands, but Paper and Spigot (and proxies such as
 * Velocity and BungeeCord, and some anti-cheats) kick a player sending more than about 500 packets a
 * second, all packets counted. So the rate is picked from the server: fast in single player and on
 * a plain vanilla or Fabric server, and 400 a second on anything else. A number set in the Hologram
 * settings wins over that.
 *
 * <p>If a paste still gets you kicked for packets, the rate that did it is remembered for that
 * server, halved, in {@code inky-paste-rates.properties}, and used from the next time on.
 *
 * <p>Commands queue in order and go out a few each tick; the senders ask {@link #room()} first so
 * the queue stays short.
 */
public final class CommandPacer {

    /** Commands a second on a server that does not limit them. */
    public static final int FAST = 4000;
    /** Commands a second on Paper, Spigot, proxies and anything not known to be vanilla. */
    public static final int LIMITED = 400;
    private static final int LOWEST = 40;

    private static final ArrayDeque<String> queue = new ArrayDeque<>();
    private static double tokens;
    /** The rate in use, and when it was sent at in the last few seconds, for a kick to learn from. */
    private static int rate = LIMITED;
    private static long lastSentAt;
    private static int override;
    private static final Properties learned = new Properties();
    private static boolean loaded;
    private static String server;

    private CommandPacer() {}

    /** The Hologram's "Max Commands Per Second": 0 picks it from the server. */
    public static void setOverride(int perSecond) { override = perSecond; }

    /** Commands a second now, and why. */
    public static int rate() { return rate; }

    public static String why() {
        if (override > 0) return "set in the settings";
        if (learnedFor(server) > 0) return "learned from a kick on this server";
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) return "single player";
        return rate == FAST ? "vanilla server" : "server limits packets";
    }

    /** Queues a command. */
    public static void send(String command) {
        queue.add(command);
    }

    /** Commands a sender may queue this tick without the queue backing up. */
    public static int room() {
        return Math.max(0, (int) tokens - queue.size());
    }

    public static int queued() { return queue.size(); }

    /** Drops what has not gone out, when a paste is stopped; all but letting go of force-loaded chunks. */
    public static void clear() { queue.removeIf(c -> !c.startsWith("forceload remove")); }

    /** Each tick: works out the rate, and sends what it allows. */
    public static void tick(Minecraft mc) {
        var connection = mc.getConnection();
        if (connection == null) {
            queue.clear();
            tokens = 0;
            return;
        }
        rate = pickRate(mc);
        double perTick = rate / 20.0;
        tokens = Math.min(tokens + perTick, Math.max(1, perTick * 2)); // a little burst, never a flood
        while (!queue.isEmpty() && tokens >= 1) {
            connection.sendCommand(queue.poll());
            tokens -= 1;
            lastSentAt = System.currentTimeMillis();
        }
    }

    private static int pickRate(Minecraft mc) {
        server = mc.getCurrentServer() == null ? (mc.hasSingleplayerServer() ? "singleplayer" : "?") : mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
        if (override > 0) return override;
        int learnt = learnedFor(server);
        if (learnt > 0) return learnt;
        if (mc.hasSingleplayerServer()) return FAST;
        String brand = mc.getConnection().serverBrand();
        String b = brand == null ? "" : brand.toLowerCase(Locale.ROOT);
        // A proxy shows in the brand ("... (Velocity)", "BungeeCord ... <- Paper"): limited, whatever is behind it.
        boolean proxy = b.contains("velocity") || b.contains("bungee") || b.contains("waterfall") || b.contains("<-");
        boolean plain = b.equals("vanilla") || b.startsWith("fabric") || b.startsWith("forge") || b.startsWith("neoforge") || b.startsWith("quilt");
        return plain && !proxy ? FAST : LIMITED;
    }

    // -- Learning from a kick -----------------------------------------------------------------------

    private static Path file() {
        return FabricLoader.getInstance().getGameDir().resolve("inky-paste-rates.properties");
    }

    private static int learnedFor(String srv) {
        if (srv == null) return 0;
        if (!loaded) {
            loaded = true;
            try {
                if (Files.exists(file())) try (var in = Files.newBufferedReader(file())) { learned.load(in); }
            } catch (IOException e) {
                InkyClient.LOG.warn("Could not read {}", file(), e);
            }
        }
        try {
            return Integer.parseInt(learned.getProperty(srv, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Called with the reason of every disconnect. A kick for packets or spam within a few seconds of
     * paste commands going out means the rate was too high here: half of it is kept for this server.
     */
    public static void onDisconnect(Component reason) {
        if (reason == null || server == null || System.currentTimeMillis() - lastSentAt > 10_000) return;
        if (server.equals("singleplayer")) return; // nothing limits packets there
        String text = reason.getString().toLowerCase(Locale.ROOT);
        String key = reason.getContents() instanceof TranslatableContents t ? t.getKey() : "";
        // A broken connection ("Internal Exception: ... Failed to decode packet") is not a kick for rate.
        boolean error = text.contains("exception") || key.equals("disconnect.genericReason");
        boolean packets = !error && (text.contains("packet") || text.contains("spam") || text.contains("rate limit")
            || key.contains("packet") || key.contains("spam"));
        if (!packets) return;
        // Never above the usual safe rate again, and half of what did it if that was already lower.
        int lower = Math.max(LOWEST, Math.min(rate / 2, LIMITED));
        if (override > 0) resetOverride = true; // a number set by hand did it: back to automatic
        learnedFor(server); // loads the file first
        learned.setProperty(server, String.valueOf(lower));
        try (var out = Files.newBufferedWriter(file())) {
            learned.store(out, "Commands per second a paste may send, per server, learned from kicks. Delete a line to forget it.");
        } catch (IOException e) {
            InkyClient.LOG.warn("Could not write {}", file(), e);
        }
        InkyClient.LOG.info("[Hologram] kicked for packets while pasting at {}/s on {}: {}/s from now on", rate, server, lower);
        pendingNotice = "Kicked for too many packets while pasting at " + rate + " commands a second; pastes here now go at " + lower + " a second";
        queue.clear();
    }

    private static boolean resetOverride;

    /** True once after a kick caused by a rate set by hand, which then goes back to automatic. */
    public static boolean takeResetOverride() {
        boolean r = resetOverride;
        resetOverride = false;
        return r;
    }

    /** Told once back in a world, after a kick taught a lower rate. */
    private static String pendingNotice;

    public static void noticeIfAny() {
        if (pendingNotice == null) return;
        InkyClient.NOTIFICATIONS.push("Hologram: " + pendingNotice, false);
        pendingNotice = null;
    }
}
