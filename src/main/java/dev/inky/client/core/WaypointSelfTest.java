package dev.inky.client.core;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testWaypoints=true} straight into a
 * singleplayer world. Checks the world key (the save folder), and that a waypoint name is unique
 * per dimension: "home" in the Overworld and in the Nether are two waypoints, and removing one
 * leaves the other. Logs with {@code [wptest]} and closes the game.
 */
public final class WaypointSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testWaypoints");
    private static int ticks;

    private WaypointSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        WaypointManager wm = WaypointManager.INSTANCE;
        switch (++ticks) {
            // Start in the Overworld: the world remembers where the last run left you.
            case 40 -> run(mc, "execute in minecraft:overworld run tp @s 0 100 0");
            case 100 -> {
                log("world key " + WaypointManager.worldKey() + ", level name " + mc.getSingleplayerServer().getWorldData().getLevelName()
                    + ", waypoints here " + wm.current().size() + ", in " + WaypointManager.dimension());
                wm.add("home", 1, 64, 1, false);
                run(mc, "execute in minecraft:the_nether run tp @s 0 100 0");
            }
            case 180 -> {
                log("now in " + WaypointManager.dimension());
                wm.add("home", 2, 70, 2, false);
                long homes = wm.current().stream().filter(w -> w.name().equals("home")).count();
                log("homes after adding one in each dimension: " + homes + " (expected 2)");
                log("find(home) here gives " + wm.find("home").dimension() + " (expected the nether)");
                wm.remove("home");
                var left = wm.current().stream().filter(w -> w.name().equals("home")).toList();
                log("after removing home here: " + left.size() + " left, in " + (left.isEmpty() ? "-" : left.get(0).dimension())
                    + " (expected 1, in the overworld)");
                wm.remove("home");
            }
            case 200 -> {
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void run(Minecraft mc, String command) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withEntity(server.getPlayerList().getPlayer(mc.player.getUUID())), command));
    }

    private static void log(String msg) {
        InkyClient.LOG.info("[wptest] {}", msg);
    }
}
