package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Fly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testFly=true} straight into a
 * singleplayer world (quick play). In survival on peaceful, lifts the player into open air above
 * the highest block of their column, checks that Motion mode holds its height with no input (only
 * the small anti-kick dips), then that Glide sinks at its set speed. Logs with {@code [flytest]}
 * and closes the game.
 */
public final class FlySelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testFly");
    private static int ticks;
    private static double startY, minY, maxY;
    private static GameType originalMode;
    private static Difficulty originalDifficulty;

    private FlySelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        Fly fly = Fly.INSTANCE;
        int t = ++ticks;

        if (t == 100) {
            originalMode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : GameType.CREATIVE;
            setServerState(mc, GameType.SURVIVAL, true);
        } else if (t == 110) {
            int x = (int) Math.floor(mc.player.getX()), z = (int) Math.floor(mc.player.getZ());
            int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            fly.mode.setValueByName("MOTION");
            fly.enable();
            mc.player.setDeltaMovement(0, 0, 0);
            mc.player.setPos(mc.player.getX(), top + 10, mc.player.getZ());
            state(mc, "lifted to open air (column top " + top + ")");
        } else if (t == 111 || t == 112 || t == 115 || t == 119) {
            state(mc, "tick " + t);
        } else if (t == 120) {
            startY = minY = maxY = mc.player.getY();
            state(mc, "Motion hover start, game mode " + mc.gameMode.getPlayerMode());
        } else if (t > 120 && t <= 220) {
            minY = Math.min(minY, mc.player.getY());
            maxY = Math.max(maxY, mc.player.getY());
            if (t == 220) {
                state(mc, "Motion hover after 100 ticks: net " + fmt(mc.player.getY() - startY)
                        + ", lowest " + fmt(minY - startY) + ", highest " + fmt(maxY - startY)
                        + " (expected net about 0, dips within 0.05)");
                fly.mode.setValueByName("GLIDE");
            }
        }

        if (t == 230) startY = mc.player.getY();
        if (t == 290) {
            state(mc, "Glide after 60 ticks: moved " + fmt(mc.player.getY() - startY)
                    + " (expected about " + fmt(-fly.glideFall.asDouble() * 3.0) + ")");
            fly.disable();
            setServerState(mc, originalMode, false);
        }
        if (t == 310) {
            state(mc, "done");
            mc.stop();
        }
    }

    private static void setServerState(Minecraft mc, GameType mode, boolean starting) {
        var server = mc.getSingleplayerServer();
        if (server == null || mode == null) return;
        var id = mc.player.getUUID();
        server.execute(() -> {
            if (starting) {
                originalDifficulty = server.getWorldData().getDifficulty();
                server.setDifficulty(Difficulty.PEACEFUL, true);
            } else if (originalDifficulty != null) {
                server.setDifficulty(originalDifficulty, true);
            }
            var sp = server.getPlayerList().getPlayer(id);
            if (sp != null) sp.setGameMode(mode);
        });
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void state(Minecraft mc, String msg) {
        var p = mc.player;
        InkyClient.LOG.info("[flytest] {} | pos {}, {}, {} | onGround {} | vel {} | fly on {} mode {} | moves replaced {}",
                msg, fmt(p.getX()), fmt(p.getY()), fmt(p.getZ()), p.onGround(), fmt(p.getDeltaMovement().y),
                Fly.INSTANCE.isEnabled(), Fly.INSTANCE.mode.getValue(), Fly.debugMoves);
    }
}
