package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.combat.Velocity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testVelocity=true} straight into a
 * singleplayer world (quick play). In survival on peaceful, has the integrated server knock the
 * player back the way a hit does (server velocity plus the "hurt marked" flag, which sends the
 * velocity packet), first with Velocity at 0% and then at 100%, and logs how far the player was
 * moved each time. Logs with {@code [velocitytest]} and closes the game.
 */
public final class VelocitySelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testVelocity");
    private static final Vec3 KNOCK = new Vec3(1.2, 0.45, 0.0);

    private static int ticks;
    private static Vec3 start;
    private static GameType originalMode;
    private static Difficulty originalDifficulty;
    private static boolean wasEnabled;
    private static double savedH, savedV;

    private VelocitySelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        Velocity v = Velocity.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                originalMode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : GameType.CREATIVE;
                wasEnabled = v.isEnabled();
                savedH = v.horizontal.asDouble();
                savedV = v.vertical.asDouble();
                setServerState(mc, GameType.SURVIVAL, true);
                v.mode.setValueByName("SCALE");
                v.horizontal.setValueRaw(0);
                v.vertical.setValueRaw(0);
                v.enable();
            }
            case 120 -> {
                start = mc.player.position();
                log(mc, "knockback at 0% (on ground " + mc.player.onGround() + ")");
                knock(mc);
            }
            case 122, 162 -> log(mc, "velocity 2 ticks after the hit: " + fmt(mc.player.getDeltaMovement().x)
                    + ", " + fmt(mc.player.getDeltaMovement().y) + ", " + fmt(mc.player.getDeltaMovement().z));
            case 140 -> {
                log(mc, "0%: moved " + describe(mc) + " (expected about 0)");
                v.horizontal.setValueRaw(100);
                v.vertical.setValueRaw(100);
            }
            case 160 -> {
                start = mc.player.position();
                log(mc, "knockback at 100% (on ground " + mc.player.onGround() + ")");
                knock(mc);
            }
            case 180 -> {
                log(mc, "100%: moved " + describe(mc) + " (expected clearly more than 0)");
                v.horizontal.setValueRaw(savedH);
                v.vertical.setValueRaw(savedV);
                if (!wasEnabled) v.disable();
                setServerState(mc, originalMode, false);
            }
            case 200 -> {
                log(mc, "done");
                mc.stop();
            }
            default -> { }
        }
    }

    /**
     * Knocks the player back the way a player hit does: vanilla's attack code sends the victim a
     * velocity packet straight away rather than waiting for the entity tracker.
     */
    private static void knock(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        // Knock toward a side with open space, so a wall cannot hide the horizontal part.
        Vec3 knock = KNOCK;
        double[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (double[] d : dirs) {
            if (mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(d[0] * 3, 0.1, d[1] * 3))
                    && mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(d[0] * 1.5, 0.1, d[1] * 1.5))) {
                knock = new Vec3(d[0] * KNOCK.x, KNOCK.y, d[1] * KNOCK.x);
                break;
            }
        }
        log(mc, "knocking toward " + fmt(knock.x) + ", " + fmt(knock.z));
        final Vec3 sent = knock;
        var id = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(id);
            if (sp == null) return;
            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(sp.getId(), sent));
        });
    }

    private static String describe(Minecraft mc) {
        Vec3 d = mc.player.position().subtract(start);
        return "horizontal " + fmt(Math.sqrt(d.x * d.x + d.z * d.z)) + ", vertical " + fmt(d.y);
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

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[velocitytest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
