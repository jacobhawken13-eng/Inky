package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.AutoWalk;
import dev.inky.client.module.modules.movement.Rewind;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testRewindServer=true} straight into a
 * local dedicated server (flat world, operator). Walks off a 20-block tower, rewinds, and checks
 * that the player ends up back on top and that the server keeps them there. Logs with
 * {@code [rewindtest]} and closes the game.
 */
public final class ServerRewindTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testRewindServer");

    private static int ticks;
    private static BlockPos base;
    private static double topY;
    private static Object connection;
    private static boolean stopped;

    private ServerRewindTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[rewindtest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        var p = mc.player;
        Rewind rewind = Rewind.INSTANCE;
        ++ticks;

        switch (ticks) {
            case 60 -> {
                command(mc, "gamemode survival");
                command(mc, "tp @s 0.5 -60 0.5 -90 0");
            }
            case 100 -> {
                base = p.blockPosition();
                int x = base.getX(), y = base.getY(), z = base.getZ();

                command(mc, f("fill %d %d %d %d %d %d minecraft:stone", x - 2, y + 29, z - 2, x + 2, y + 29, z + 2));
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", x, y + 30, z));
            }
            case 140 -> {
                rewind.target.setValue(Rewind.Target.LAST_FALL);
                rewind.enable();
                topY = p.getY();
                log(mc, "on the tower, Rewind recording");
            }
            case 180 -> AutoWalk.INSTANCE.enable();
            case 260 -> {
                AutoWalk.INSTANCE.disable();
                log(mc, "walked off: dropped " + fmt(topY - p.getY()) + " blocks (expected about 0: caught before landing), on ground " + p.onGround());
            }
            case 300 -> log(mc, "auto rewinds so far " + Rewind.debugRewinds + " (expected 1), dead " + p.isDeadOrDying());
            case 520 -> log(mc, "after the rewind: height above the tower top " + fmt(p.getY() - topY)
                + " (expected about 0), on ground " + p.onGround() + ", still rewinding " + rewind.replaying());
            case 600 -> log(mc, "4 s later the server kept it: height above the tower top " + fmt(p.getY() - topY)
                + " (expected about 0), health " + fmt(p.getHealth()));
            case 620 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> {
                if (Rewind.debugRewinds > 0 && AutoWalk.INSTANCE.isEnabled()) AutoWalk.INSTANCE.disable();
                if (ticks > 180 && ticks < 300 && ticks % 10 == 0) log(mc, "tick " + ticks + ": " + rewind.debugState());
            }
        }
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
        InkyClient.LOG.info("[rewindtest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
