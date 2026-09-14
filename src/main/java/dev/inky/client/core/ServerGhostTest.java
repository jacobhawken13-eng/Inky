package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.AutoWalk;
import dev.inky.client.module.modules.movement.CeilingSprint;
import dev.inky.client.module.modules.movement.ElytraFly;
import dev.inky.client.module.modules.movement.GhostBridge;
import dev.inky.client.module.modules.movement.Sprint;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testGhostServer=true} straight into a
 * local dedicated server (flat world, operator). Checks against the real server:
 * <ol>
 *   <li>Ghost Bridge: walk 10 seconds off a pad into open air, then stand still for 10 seconds.
 *       The server should keep the position and never kick for floating.</li>
 *   <li>Ceiling Sprint: 100 ticks of sprinting down a packed-ice tunnel with a 2-block ceiling,
 *       off and then on.</li>
 *   <li>Fake Fireworks: 100 ticks of gliding with chained fake rockets, then 100 without.</li>
 *   <li>Ghost Bridge without Anti Kick: the server should kick after about 80 ticks.</li>
 * </ol>
 * Logs with {@code [serverghosttest]} and closes the game.
 */
public final class ServerGhostTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testGhostServer");

    private static int ticks;
    private static BlockPos base;
    private static double startX, startY;
    private static int kickTestStart = -1;
    private static int fakeTicksBefore;
    private static Object connection;
    private static boolean stopped;

    private ServerGhostTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            // Stop at once: carrying on would run the remaining commands in whatever world opens next.
            if (kickTestStart > 0) {
                InkyClient.LOG.info("[serverghosttest] disconnected {} ticks after Anti Kick was turned off (expected: kicked for floating after about 80)",
                    ticks - kickTestStart);
            } else {
                InkyClient.LOG.info("[serverghosttest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            }
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                InkyClient.LOG.info("[serverghosttest] refusing to run in singleplayer; launch into the local dedicated server");
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        GhostBridge ghost = GhostBridge.INSTANCE;
        CeilingSprint ceiling = CeilingSprint.INSTANCE;
        ElytraFly elytra = ElytraFly.INSTANCE;
        AutoWalk walk = AutoWalk.INSTANCE;
        ++ticks;
        switch (ticks) {
            // -- Ghost Bridge ---------------------------------------------------------------------
            case 100 -> {
                base = mc.player.blockPosition();
                log(mc, "connected, singleplayer=" + mc.hasSingleplayerServer());
                command(mc, "gamemode survival");
                command(mc, "clear");
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, f("fill %d %d %d %d %d %d stone", x - 1, y + 19, z - 1, x + 1, y + 19, z + 1));
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", x, y + 20, z));
            }
            case 160 -> {
                log(mc, "on the pad, on ground " + mc.player.onGround());
                ghost.extend.setValue(GhostBridge.Extend.ALWAYS);
                ghost.antiKick.setValue(true);
                ghost.antiKickInterval.setValueRaw(40);
                ghost.enable();
                walk.enable();
                startX = mc.player.getX();
                startY = mc.player.getY();
            }
            case 200, 240, 280, 320 -> log(mc, "walking: dx " + fmt(mc.player.getX() - startX) + ", dy " + fmt(mc.player.getY() - startY)
                    + ", on ground " + mc.player.onGround() + ", ghosts " + ghost.count() + ", dips " + GhostBridge.debugDips);
            case 360 -> {
                walk.disable();
                log(mc, "walked 200 ticks: dx " + fmt(mc.player.getX() - startX) + " (expected about 43), dy " + fmt(mc.player.getY() - startY)
                        + " (expected 0.00), dips " + GhostBridge.debugDips);
                startX = mc.player.getX();
            }
            case 460 -> log(mc, "standing on the bridge: dy " + fmt(mc.player.getY() - startY) + ", dips " + GhostBridge.debugDips);
            case 560 -> {
                log(mc, "stood 200 ticks in the air and still connected: dx " + fmt(mc.player.getX() - startX)
                        + ", dy " + fmt(mc.player.getY() - startY) + " (expected 0.00, 0.00), dips " + GhostBridge.debugDips);
                ghost.disable();
                ghost.clear();
                int x = base.getX(), y = base.getY() + 40, z = base.getZ() + 10;
                command(mc, f("fill %d %d %d %d %d %d packed_ice", x - 2, y, z - 1, x + 90, y, z + 1));
                command(mc, f("fill %d %d %d %d %d %d glass", x - 2, y + 1, z - 2, x + 90, y + 2, z - 2));
                command(mc, f("fill %d %d %d %d %d %d glass", x - 2, y + 1, z + 2, x + 90, y + 2, z + 2));
                command(mc, f("fill %d %d %d %d %d %d stone", x - 2, y + 3, z - 1, x + 90, y + 3, z + 1));
                command(mc, f("fill %d %d %d %d %d %d air", x - 2, y + 1, z - 1, x + 90, y + 2, z + 1));
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", x, y + 1, z));
            }

            // -- Ceiling Sprint -------------------------------------------------------------------
            case 620 -> {
                Sprint.INSTANCE.enable();
                walk.enable();
                startX = mc.player.getX();
                log(mc, "tunnel run WITHOUT Ceiling Sprint");
            }
            case 720 -> {
                walk.disable();
                log(mc, "100 ticks without: dx " + fmt(mc.player.getX() - startX) + ", sprinting " + mc.player.isSprinting());
                int x = base.getX(), y = base.getY() + 40, z = base.getZ() + 10;
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", x, y + 1, z));
            }
            case 780 -> {
                ceiling.enable();
                walk.enable();
                startX = mc.player.getX();
                log(mc, "tunnel run WITH Ceiling Sprint");
            }
            case 880 -> {
                walk.disable();
                ceiling.disable();
                Sprint.INSTANCE.disable();
                log(mc, "100 ticks with: dx " + fmt(mc.player.getX() - startX) + " (expected well above the run without)");
                int x = base.getX(), z = base.getZ() - 40;
                command(mc, "item replace entity @s armor.chest with minecraft:elytra");
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", x, base.getY() + 180, z));
            }

            // -- Fake Fireworks -------------------------------------------------------------------
            case 900 -> {
                elytra.mode.setValue(ElytraFly.Mode.GLIDE);
                elytra.autoTakeoff.setValue(true);
                elytra.autoReplace.setValue(false);
                elytra.fireworks.setValue(false);
                elytra.fakeFireworks.setValue(false);
                elytra.fakeTrigger.setValue(ElytraFly.FakeTrigger.CHAIN);
                elytra.enable();
            }
            case 940 -> {
                startX = mc.player.getX();
                startY = mc.player.getY();
                log(mc, "gliding " + mc.player.isFallFlying() + ", fake rockets off");
            }
            case 1040 -> {
                log(mc, "100 ticks WITHOUT fake rockets: dx " + fmt(mc.player.getX() - startX) + ", dy " + fmt(mc.player.getY() - startY)
                        + ", gliding " + mc.player.isFallFlying());
                elytra.fakeFireworks.setValue(true);
                fakeTicksBefore = ElytraFly.debugFakeTicks;
                startX = mc.player.getX();
                startY = mc.player.getY();
            }
            case 1140 -> {
                var v = mc.player.getDeltaMovement();
                log(mc, "100 ticks WITH fake rockets: dx " + fmt(mc.player.getX() - startX) + ", dy " + fmt(mc.player.getY() - startY)
                        + ", speed now " + fmt(v.length()) + " blocks/tick, fake push ticks " + (ElytraFly.debugFakeTicks - fakeTicksBefore)
                        + ", gliding " + mc.player.isFallFlying());
                elytra.disable();
                command(mc, "item replace entity @s armor.chest with minecraft:air");
                command(mc, f("tp @s %d.5 %d %d.5 -90 0", base.getX(), base.getY() + 20, base.getZ()));
            }

            // -- Ghost Bridge without Anti Kick ---------------------------------------------------
            case 1200 -> {
                ghost.antiKick.setValue(false);
                ghost.enable();
                walk.enable();
                startX = mc.player.getX();
            }
            case 1215 -> {
                walk.disable();
                kickTestStart = ticks;
                log(mc, "off the pad without Anti Kick, standing on " + ghost.count() + " ghost blocks");
            }
            case 1400 -> {
                log(mc, "still connected 185 ticks later (unexpected)");
                mc.stop();
            }
            default -> { }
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
        InkyClient.LOG.info("[serverghosttest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
