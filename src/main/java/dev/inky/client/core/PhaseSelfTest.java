package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Phase;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testPhase=true} straight into a
 * singleplayer world (quick play). Switches to survival on peaceful and builds a sealed test room
 * through the integrated server (a ceiling {@value #CEILING} blocks thick overhead and a one-block
 * wall ahead), then clips up, down and through the wall, waits long enough for the server to
 * reject each move, and logs where the player ended up with {@code [phasetest]}. The integrated
 * server runs the same collision checks as a dedicated one (but not the distance check, which
 * singleplayer skips).
 */
public final class PhaseSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPhase");
    /** Ceiling thickness: thicker than the old 9-block clip limit. */
    private static final int CEILING = 12;
    /** Air between the floor and the ceiling: well above head height, so the clip has to cross a gap first. */
    private static final int HEADROOM = 4;
    private static final int ROOF = HEADROOM + CEILING + 3;

    private static int ticks;
    private static double before;
    private static BlockPos base;
    private static GameType originalMode;
    private static Difficulty originalDifficulty;

    private PhaseSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        Phase phase = Phase.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                phase.enable();
                phase.wallClip.setValue(true);
                phase.maxClip.setValueRaw(32);
                base = mc.player.blockPosition();
                originalMode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : GameType.CREATIVE;
                prepareServer(mc, GameType.SURVIVAL, true);
                buildRoom(mc, base);
            }
            case 110 -> centre(mc);
            case 130 -> {
                log(mc, "game mode " + mc.gameMode.getPlayerMode() + ", ceiling " + CEILING + " blocks thick with " + HEADROOM + " blocks of headroom");
                before = mc.player.getY();
                log(mc, "clipUp returned " + phase.clipUp());
            }
            case 170 -> {
                log(mc, "40 ticks after clip up: moved " + fmt(mc.player.getY() - before) + " (expected +" + (HEADROOM + CEILING) + ".00)");
                before = mc.player.getY();
                log(mc, "clipDown returned " + phase.clipDown());
            }
            case 210 -> {
                log(mc, "40 ticks after clip down: moved " + fmt(mc.player.getY() - before) + " (expected -" + (HEADROOM + CEILING) + ".00)");
                centre(mc);
            }
            case 220 -> {
                mc.player.setYRot(-90f); // face +X, toward the wall
                before = mc.player.getX();
                log(mc, "wallClipNow returned " + phase.wallClipNow());
            }
            case 260 -> {
                log(mc, "40 ticks after wall clip: moved " + fmt(mc.player.getX() - before)
                        + " (0.00 means the server rejected it, as expected in survival)");
                prepareServer(mc, originalMode, false);
            }
            case 280 -> {
                log(mc, "done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void centre(Minecraft mc) {
        mc.player.setDeltaMovement(0, 0, 0);
        mc.player.setPos(base.getX() + 0.5, base.getY(), base.getZ() + 0.5);
    }

    /** Sets the game mode, and switches to peaceful for the test (or back to the original difficulty). */
    private static void prepareServer(Minecraft mc, GameType mode, boolean starting) {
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

    /**
     * A sealed room: floor, a ceiling {@value #CEILING} blocks thick with two blocks of air above it
     * under a roof, a one-block wall one block ahead (+X), and glass all round so nothing outside
     * can push the player.
     */
    private static void buildRoom(Minecraft mc, BlockPos base) {
        var server = mc.getSingleplayerServer();
        if (server == null) {
            log(mc, "not singleplayer, cannot build the test room");
            return;
        }
        var dimension = mc.level.dimension();
        server.execute(() -> {
            ServerLevel level = server.getLevel(dimension);
            if (level == null) return;
            BlockState stone = Blocks.STONE.defaultBlockState(), glass = Blocks.GLASS.defaultBlockState(),
                    air = Blocks.AIR.defaultBlockState();
            for (int dx = -2; dx <= 4; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    boolean edge = dx == -2 || dx == 4 || dz == -2 || dz == 2;
                    for (int dy = -1; dy <= ROOF; dy++) {
                        BlockState state;
                        if (edge) state = glass;
                        else if (dy == -1 || (dy >= HEADROOM && dy < HEADROOM + CEILING) || dy == ROOF) state = stone;
                        else state = air;
                        level.setBlock(base.offset(dx, dy, dz), state, 3);
                    }
                }
            }
            level.setBlock(base.offset(1, 0, 0), stone, 3);            // wall ahead (+X), open space at +2
            level.setBlock(base.offset(1, 1, 0), stone, 3);
        });
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[phasetest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
