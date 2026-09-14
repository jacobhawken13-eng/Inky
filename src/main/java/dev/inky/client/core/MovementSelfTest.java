package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Fly;
import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.movement.NoSlow;
import dev.inky.client.module.modules.movement.Speed;
import dev.inky.client.module.modules.movement.Spider;
import dev.inky.client.module.modules.movement.Jesus;
import dev.inky.client.module.modules.movement.NoFall;
import dev.inky.client.module.modules.movement.Sprint;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testMovement=true} straight into a
 * singleplayer world. Builds a flat stone track with a tall wall at its end through the integrated
 * server, holds keys through their key mappings, and logs how far the player moved with each
 * module ({@code [movetest]}): walking normally, Speed Strafe at 10 blocks per second, BunnyHop jumps,
 * Spider climbing, Freecam (the player must not move), and sneaking with and without NoSlow.
 */
public final class MovementSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testMovement");
    private static final int TRACK = 60;

    private static int ticks;
    private static BlockPos base;
    private static Vec3 start;
    private static int jumps;
    private static boolean wasAirborne;
    private static float healthBefore, minHealth;
    private static GameType originalMode;
    private static Difficulty originalDifficulty;

    private MovementSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        var o = mc.options;
        Speed speed = Speed.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                base = mc.player.blockPosition();
                originalMode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : GameType.CREATIVE;
                server(mc, GameType.SURVIVAL, true);
                build(mc);
                if (Fly.INSTANCE.isEnabled()) Fly.INSTANCE.disable();
                speed.disable();
                Spider.INSTANCE.disable();
                NoSlow.INSTANCE.disable();
                Freecam.INSTANCE.disable();
            }
            // -- Walking normally ------------------------------------------------------------------
            case 130 -> begin(mc, o.keyUp);
            case 170 -> end(mc, "walking normally for 2 s (expected about 8.6 blocks)", o.keyUp);
            // -- Speed Strafe ----------------------------------------------------------------------
            case 180 -> {
                speed.mode.setValueByName("STRAFE");
                speed.moveSpeed.setValueRaw(10);
                speed.sprintOnly.setValue(false);
                speed.enable();
                begin(mc, o.keyUp);
            }
            case 220 -> end(mc, "Speed Strafe 10 b/s for 2 s (expected about 20 blocks)", o.keyUp);
            // -- BunnyHop --------------------------------------------------------------------------
            case 230 -> {
                speed.mode.setValueByName("BUNNYHOP");
                jumps = 0;
                wasAirborne = false;
                begin(mc, o.keyUp);
            }
            case 270 -> {
                end(mc, "BunnyHop 10 b/s for 2 s: " + jumps + " jumps (expected several, and about 20 blocks)", o.keyUp);
                speed.disable();
            }
            // -- Spider ----------------------------------------------------------------------------
            case 280 -> {
                Spider.INSTANCE.climbRate.setValueRaw(4);
                Spider.INSTANCE.enable();
                place(mc, TRACK - 0.5);
                begin(mc, o.keyUp);
            }
            case 320 -> {
                end(mc, "Spider 4 b/s against the wall for 2 s (expected about +8 up)", o.keyUp);
                Spider.INSTANCE.disable();
            }
            // -- Freecam ---------------------------------------------------------------------------
            case 340 -> {
                Freecam.INSTANCE.enable();
                begin(mc, o.keyUp);
            }
            case 380 -> {
                Vec3 camera = Freecam.INSTANCE.getInterpolatedPos(1f);
                end(mc, "Freecam holding forward for 2 s: player (expected 0), camera "
                        + fmt(camera.distanceTo(start.add(0, mc.player.getEyeHeight(), 0))) + " blocks away", o.keyUp);
                Freecam.INSTANCE.disable();
            }
            // -- Sneaking with and without NoSlow --------------------------------------------------
            case 400 -> { begin(mc, o.keyUp); o.keyShift.setDown(true); }
            case 440 -> { o.keyShift.setDown(false); end(mc, "sneaking normally for 2 s (expected about 2.6 blocks)", o.keyUp); }
            case 450 -> {
                NoSlow.INSTANCE.sneaking.setValue(true);
                NoSlow.INSTANCE.enable();
                begin(mc, o.keyUp);
                o.keyShift.setDown(true);
            }
            case 490 -> {
                o.keyShift.setDown(false);
                end(mc, "sneaking with NoSlow Sneaking for 2 s (expected about 8.6 blocks)", o.keyUp);
                NoSlow.INSTANCE.disable();
            }
            // -- Sprint Omni: strafing sideways along the track ----------------------------------
            case 500 -> {
                Sprint.INSTANCE.mode.setValueByName("OMNI");
                Sprint.INSTANCE.enable();
                beginAt(mc, 10.5, 0f, o.keyLeft); // facing +Z, so left is +X along the track
            }
            case 540 -> {
                end(mc, "Sprint Omni strafing for 2 s (expected about 11 blocks; plain strafing is about 8.6)", o.keyLeft);
                Sprint.INSTANCE.disable();
            }
            // -- NoFall Packet: a 20 block drop ----------------------------------------------------
            case 550 -> {
                NoFall.INSTANCE.mode.setValueByName("PACKET");
                NoFall.INSTANCE.enable();
                healthBefore = minHealth = mc.player.getHealth();
                mc.player.setDeltaMovement(Vec3.ZERO);
                mc.player.setPos(base.getX() + 10.5, base.getY() + 20, base.getZ() + 0.5);
                start = mc.player.position();
            }
            case 600 -> {
                log(mc, "NoFall Packet after a 20 block drop: lowest health " + fmt(minHealth) + " (was " + fmt(healthBefore)
                        + ", expected no loss; without it the drop does 17), on ground " + mc.player.onGround());
                NoFall.INSTANCE.disable();
            }
            // -- Jesus: walking across a water pool -------------------------------------------------
            case 610 -> {
                fill(mc, 20, -1, -1, 30, -1, 1, Blocks.WATER.defaultBlockState());
                Jesus.INSTANCE.enable();
            }
            case 620 -> beginAt(mc, 17.5, -90f, o.keyUp);
            case 650 -> {
                boolean overWater = mc.level.getBlockState(mc.player.blockPosition().below()).is(Blocks.WATER);
                end(mc, "Jesus walking onto water for 1.5 s: over water " + overWater + ", in water " + mc.player.isInWater()
                        + " (expected over water true, in water false, 0.00 up)", o.keyUp);
                Jesus.INSTANCE.disable();
            }
            // -- Spider Fast Ladders ----------------------------------------------------------------
            case 660 -> {
                fill(mc, TRACK, 0, 0, TRACK, 20, 0, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
                Spider.INSTANCE.walls.setValue(false);
                Spider.INSTANCE.fastLadders.setValue(true);
                Spider.INSTANCE.ladderRate.setValueRaw(5);
                Spider.INSTANCE.enable();
            }
            case 670 -> beginAt(mc, TRACK + 0.5, -90f, o.keyUp);
            case 710 -> {
                end(mc, "Fast Ladders at 5 b/s for 2 s (expected about +10 up; vanilla climbs about +4.7)", o.keyUp);
                Spider.INSTANCE.disable();
            }
            case 720 -> server(mc, originalMode, false);
            case 740 -> {
                log(mc, "done");
                mc.stop();
            }
            default -> { }
        }
        if (ticks > 230 && ticks <= 270) {
            boolean airborne = !mc.player.onGround();
            if (airborne && !wasAirborne) jumps++;
            wasAirborne = airborne;
        }
        if (ticks > 550 && ticks <= 600) minHealth = Math.min(minHealth, mc.player.getHealth());
    }

    private static void place(Minecraft mc, double dx) {
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(base.getX() + dx, base.getY(), base.getZ() + 0.5);
        mc.player.setYRot(-90f); // face +X, along the track
        mc.player.setXRot(0f);
    }

    private static void begin(Minecraft mc, KeyMapping key) {
        if (ticks != 280) place(mc, 0.5);
        start = mc.player.position();
        key.setDown(true);
    }

    private static void end(Minecraft mc, String what, KeyMapping key) {
        key.setDown(false);
        Vec3 d = mc.player.position().subtract(start);
        log(mc, what + ": moved " + fmt(Math.hypot(d.x, d.z)) + " sideways, " + fmt(d.y) + " up");
    }

    private static void beginAt(Minecraft mc, double dx, float yaw, KeyMapping key) {
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(base.getX() + dx, base.getY(), base.getZ() + 0.5);
        mc.player.setYRot(yaw);
        mc.player.setXRot(0f);
        start = mc.player.position();
        key.setDown(true);
    }

    private static void fill(Minecraft mc, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        var dimension = mc.level.dimension();
        BlockPos b = base;
        server.execute(() -> {
            ServerLevel level = server.getLevel(dimension);
            if (level == null) return;
            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++) level.setBlock(b.offset(x, y, z), state, 3);
        });
    }

    private static void build(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        var dimension = mc.level.dimension();
        BlockPos b = base;
        server.execute(() -> {
            ServerLevel level = server.getLevel(dimension);
            if (level == null) return;
            var stone = Blocks.STONE.defaultBlockState();
            var air = Blocks.AIR.defaultBlockState();
            for (int dx = -2; dx <= TRACK + 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlock(b.offset(dx, -1, dz), stone, 3);
                    for (int dy = 0; dy <= 24; dy++) level.setBlock(b.offset(dx, dy, dz), air, 3);
                }
            }
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 24; dy++) level.setBlock(b.offset(TRACK + 1, dy, dz), stone, 3);
            }
        });
    }

    private static void server(Minecraft mc, GameType mode, boolean starting) {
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
        InkyClient.LOG.info("[movetest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
