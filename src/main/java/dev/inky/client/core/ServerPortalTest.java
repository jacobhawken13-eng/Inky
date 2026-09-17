package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.PortalPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testPortalServer=true} straight into a
 * local dedicated server (flat world, operator). Builds a nether portal, predicts the trip with
 * PortalPreview, goes through, compares where the server actually put the player, then predicts
 * and takes the trip back. Logs with {@code [portaltest]} and closes the game.
 */
public final class ServerPortalTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPortalServer");

    private static int ticks;
    private static Object connection;
    private static boolean stopped;
    private static BlockPos predictedExit, netherPortal;

    private ServerPortalTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[portaltest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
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
        PortalPreview preview = PortalPreview.INSTANCE;
        ++ticks;

        switch (ticks) {
            case 60 -> {
                // Creative players go through a portal on their first tick in it.
                command(mc, "gamemode creative");
                command(mc, "tp @s 0.5 -60 0.5 0 0");
            }
            case 100 -> {
                command(mc, "fill 4 -60 3 7 -56 3 minecraft:obsidian");
                command(mc, "fill 5 -59 3 6 -57 3 minecraft:air");
                command(mc, "fill 5 -59 3 6 -57 3 minecraft:nether_portal[axis=x]");
                preview.enable();
            }
            case 140 -> command(mc, "tp @s 5.5 -59 1.5 0 0");
            case 200 -> {
                BlockPos focus = preview.focusPortal();
                Vec3 entry = new Vec3(5.5, -59, 3.5);
                var pr = focus == null ? null : preview.predict(focus, entry);
                if (pr != null) predictedExit = pr.exit();
                log(mc, "looking at the portal: focus " + focus + ", predicted Nether exit " + (pr == null ? null : pr.exit())
                    + ", links to " + (pr == null ? null : pr.linked()) + ", Nether portals remembered "
                    + preview.knownCount("minecraft:the_nether"));
            }
            case 220 -> command(mc, "tp @s 5.5 -59 3.5 0 0");
            case 320 -> {
                double dx = p.getX() - (predictedExit == null ? 0 : predictedExit.getX() + 0.5);
                double dz = p.getZ() - (predictedExit == null ? 0 : predictedExit.getZ() + 0.5);
                log(mc, "arrived in " + mc.level.dimension().identifier() + ", " + fmt(Math.sqrt(dx * dx + dz * dz))
                    + " blocks sideways from the predicted exit (expected within 16: a new portal is built near it)");
            }
            case 400 -> {
                netherPortal = preview.focusPortal();
                var pr = netherPortal == null ? null : preview.predict(netherPortal, p.position());
                log(mc, "standing in the new Nether portal " + netherPortal + ": Nether portals remembered "
                    + preview.knownCount("minecraft:the_nether") + ", predicted Overworld exit " + (pr == null ? null : pr.exit())
                    + ", links to " + (pr == null ? null : pr.linked()) + " (expected inside the frame at x 5..6, z 3), return lands here "
                    + (pr == null ? null : pr.returnIsThis()) + " (expected true)");
            }
            case 420 -> command(mc, "tp @s ~ ~ ~-2");
            case 520 -> {
                if (netherPortal != null) {
                    command(mc, f("tp @s %d.5 %d %d.5", netherPortal.getX(), netherPortal.getY(), netherPortal.getZ()));
                }
            }
            case 640 -> log(mc, "back in " + mc.level.dimension().identifier() + " (expected overworld), inside the original frame "
                + (p.getX() >= 5 && p.getX() < 7 && Math.floor(p.getZ()) == 3) + " (expected true)");
            case 660 -> {
                preview.disable();
                log(mc, "done");
                stopped = true;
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
        InkyClient.LOG.info("[portaltest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
