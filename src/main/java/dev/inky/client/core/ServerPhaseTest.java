package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Phase;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testPhaseServer=true} straight into a
 * local dedicated server (quick play multiplayer) as an operator. Unlike singleplayer, a dedicated
 * server runs the "moved too quickly" distance check, so this verifies long clips for real: it
 * builds a sealed room with {@code /fill} (a {@value #CEILING}-block ceiling), clips up and down
 * {@value #CEILING}+2 blocks with the extra movement packets, then clips up again without them,
 * which the server should reject. Logs with {@code [serverphasetest]} and closes the game.
 */
public final class ServerPhaseTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPhaseServer");
    /** 14 blocks thick, so the clip covers the full 16-block server cap. */
    private static final int CEILING = 14;
    private static final int ROOF = 2 + CEILING + 3;

    private static int ticks;
    private static double before;
    private static BlockPos base;

    private ServerPhaseTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        Phase phase = Phase.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                log(mc, "connected, singleplayer=" + mc.hasSingleplayerServer() + ", game mode " + mc.gameMode.getPlayerMode());
                phase.enable();
                phase.maxClip.setValueRaw(32);
                base = mc.player.blockPosition();
                command(mc, "gamemode survival");
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, String.format("fill %d %d %d %d %d %d glass", x - 2, y - 1, z - 2, x + 4, y + ROOF, z + 2));
                command(mc, String.format("fill %d %d %d %d %d %d air", x - 1, y, z - 1, x + 3, y + ROOF - 1, z + 1));
                command(mc, String.format("fill %d %d %d %d %d %d stone", x - 1, y - 1, z - 1, x + 3, y - 1, z + 1));
                command(mc, String.format("fill %d %d %d %d %d %d stone", x - 1, y + 2, z - 1, x + 3, y + 1 + CEILING, z + 1));
                command(mc, String.format("fill %d %d %d %d %d %d stone", x - 1, y + ROOF, z - 1, x + 3, y + ROOF, z + 1));
            }
            case 160 -> centre(mc);
            case 200 -> {
                log(mc, "game mode " + mc.gameMode.getPlayerMode() + ", on ground " + mc.player.onGround());
                before = mc.player.getY();
                log(mc, "with extra packets: clipUp returned " + phase.clipUp());
            }
            case 240 -> {
                log(mc, "40 ticks later: moved " + fmt(mc.player.getY() - before) + " (expected +" + (CEILING + 2) + ".00, kept)");
                before = mc.player.getY();
                log(mc, "with extra packets: clipDown returned " + phase.clipDown());
            }
            case 280 -> log(mc, "40 ticks later: moved " + fmt(mc.player.getY() - before) + " (expected -" + (CEILING + 2) + ".00, kept)");
            case 290 -> centre(mc);
            case 310 -> {
                Phase.testNoFillers = true;
                before = mc.player.getY();
                log(mc, "WITHOUT extra packets: clipUp returned " + phase.clipUp());
            }
            case 350 -> {
                Phase.testNoFillers = false;
                log(mc, "40 ticks later: moved " + fmt(mc.player.getY() - before) + " (expected 0.00: the server rejects it)");
            }
            case 370 -> {
                centre(mc);
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, String.format("fill %d %d %d %d %d %d stone", x + 1, y, z - 1, x + 1, y + 1, z + 1));
                command(mc, "clear");
                phase.wallClip.setValue(true);
                phase.useWindCharges.setValue(false);
                mc.player.setYRot(-90f); // face +X, toward the wall
            }
            case 400 -> {
                before = mc.player.getX();
                log(mc, "wall clip WITHOUT a wind charge: returned " + phase.wallClipNow());
            }
            case 440 -> {
                log(mc, "40 ticks later: moved " + fmt(mc.player.getX() - before) + " sideways (expected 0.00: rejected in survival)");
                centre(mc);
                command(mc, "give @s minecraft:wind_charge 16");
                phase.useWindCharges.setValue(true);
                mc.player.setYRot(-90f);
            }
            case 470 -> {
                before = mc.player.getX();
                log(mc, "wall clip WITH a wind charge: fired " + phase.wallClipNow());
            }
            case 530 -> log(mc, "60 ticks later: moved " + fmt(mc.player.getX() - before) + " sideways (expected +2.00: kept)");
            case 550 -> {
                log(mc, "done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void command(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static void centre(Minecraft mc) {
        mc.player.setDeltaMovement(0, 0, 0);
        mc.player.setPos(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[serverphasetest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
