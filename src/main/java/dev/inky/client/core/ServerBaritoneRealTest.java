package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.module.modules.baritone.BaritoneSettings;
import dev.inky.client.module.modules.baritone.Follow;
import dev.inky.client.module.modules.baritone.Goto;
import dev.inky.client.module.modules.baritone.Mine;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testBaritoneReal=true} into a local
 * dedicated server (flat world, operator) with a real Baritone jar added. Places two diamond ores
 * in the ground and has Mine collect 2, walks to coordinates with Goto, then starts Follow and
 * stops it with {@code .b stop}. Logs with {@code [realbaritonetest]} and closes the game.
 */
public final class ServerBaritoneRealTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBaritoneReal");

    private static int ticks, mineDoneAt = -1, gotoDoneAt = -1;
    private static BlockPos base;
    private static Object connection;
    private static boolean stopped;

    private ServerBaritoneRealTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[realbaritonetest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                InkyClient.LOG.info("[realbaritonetest] refusing to run in singleplayer");
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        var modules = InkyClient.MODULE_MANAGER;
        Mine mine = (Mine) modules.getByName("Mine");
        Goto go = (Goto) modules.getByName("Goto");
        Follow follow = (Follow) modules.getByName("Follow");
        ++ticks;

        if (mine != null && mine.isEnabled() && ticks > 140 && ticks % 100 == 0) {
            log(mc, "mining: diamonds " + diamonds(mc) + ", pathing " + BaritoneBridge.isPathing());
        }
        if (mineDoneAt < 0 && ticks > 140 && ticks < 1500 && mine != null && !mine.isEnabled()) {
            mineDoneAt = ticks;
            log(mc, "Mine turned itself off after " + (ticks - 140) + " ticks: diamonds " + diamonds(mc) + " (expected 2)");
        }
        if (gotoDoneAt < 0 && ticks > 1520 && ticks < 2400 && go != null && !go.isEnabled()) {
            gotoDoneAt = ticks;
            double dx = mc.player.getX() - (base.getX() + 12.5), dz = mc.player.getZ() - (base.getZ() + 8.5);
            log(mc, "Goto turned itself off after " + (ticks - 1520) + " ticks, " + fmt(Math.sqrt(dx * dx + dz * dz))
                + " blocks from the target (expected under 1.5)");
        }

        switch (ticks) {
            case 100 -> {
                base = mc.player.blockPosition();
                log(mc, "available " + BaritoneBridge.available() + ", Mine " + (mine != null) + ", Goto " + (go != null)
                    + ", Follow " + (follow != null) + ", BaritoneSettings " + (BaritoneSettings.INSTANCE != null));
                command(mc, "gamemode survival");
                command(mc, "time set noon");
                command(mc, "clear");
                command(mc, "effect give @s resistance infinite 4 true");
                command(mc, "give @s minecraft:diamond_pickaxe");
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, f("setblock %d %d %d minecraft:diamond_ore", x + 4, y - 2, z));
                command(mc, f("setblock %d %d %d minecraft:diamond_ore", x + 7, y - 2, z + 2));
            }
            case 120 -> {
                BaritoneSettings.INSTANCE.push();
                log(mc, "settings: allowParkour " + BaritoneBridge.get("allowParkour") + ", maxFallHeightNoWater "
                    + BaritoneBridge.get("maxFallHeightNoWater") + ", blockReachDistance " + BaritoneBridge.get("blockReachDistance"));
                for (var s : mine.getSettings()) {
                    if (s instanceof dev.inky.client.core.setting.BooleanSetting b && b != mine.legit) b.setValue(b == mine.diamond);
                }
                mine.legit.setValue(false);
                mine.amount.setValueRaw(2);
            }
            case 140 -> {
                mine.enable();
                log(mc, "Mine enabled " + mine.isEnabled() + " for 2 diamonds");
            }
            case 1500 -> {
                if (mine.isEnabled()) {
                    log(mc, "Mine still running after 68 s: diamonds " + diamonds(mc) + "; stopping it");
                    mine.disable();
                }
            }
            case 1520 -> {
                go.setCoordinates(base.getX() + 12, base.getY(), base.getZ() + 8);
                go.ignoreHeight.setValue(false);
                go.enable();
                log(mc, "Goto enabled " + go.isEnabled() + " to " + go.getInfo());
            }
            case 2400 -> {
                if (go.isEnabled()) {
                    log(mc, "Goto still running after 44 s; stopping it");
                    go.disable();
                }
                follow.who.setValue(Follow.Who.PLAYERS);
                follow.enable();
                log(mc, "Follow enabled " + follow.isEnabled() + " (no other players, so it waits)");
            }
            case 2500 -> {
                log(mc, "Follow after 5 s enabled " + follow.isEnabled() + " (expected true or stopped by Baritone)");
                mc.player.connection.sendChat(".b stop");
            }
            case 2540 -> log(mc, "after .b stop: Follow enabled " + follow.isEnabled() + " (expected false), pathing " + BaritoneBridge.isPathing());
            case 2560 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    private static int diamonds(Minecraft mc) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(Items.DIAMOND)) n += inv.getItem(i).getCount();
        return n;
    }

    private static void command(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static String f(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[realbaritonetest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
