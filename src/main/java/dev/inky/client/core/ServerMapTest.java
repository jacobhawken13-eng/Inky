package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.WorldMap;
import dev.inky.client.ui.MapScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development aid, off unless launched with {@code -Dinky.testMapServer=true} straight into a
 * local dedicated server (normal terrain, operator). Explores two areas, checks they were
 * recorded and saved, and screenshots the map at two zoom levels into run/screenshots. Logs with
 * {@code [maptest]} and closes the game.
 */
public final class ServerMapTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testMapServer");

    private static int ticks;
    private static Object connection;
    private static boolean stopped;

    private ServerMapTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[maptest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) { stopped = true; mc.stop(); return; }
            connection = mc.getConnection();
        }
        ++ticks;
        WorldMap map = WorldMap.INSTANCE;
        switch (ticks) {
            case 60 -> {
                mc.getConnection().sendCommand("gamemode creative");
                mc.getConnection().sendCommand("tp @s 0 140 0 0 90");
            }
            case 400 -> {
                var store = map.store();
                log(mc, "explored under you " + (store.get(mc.player.getBlockX(), mc.player.getBlockZ()) != 0)
                    + " (expected true), 100 blocks away " + (store.get(mc.player.getBlockX() + 100, mc.player.getBlockZ()) != 0)
                    + " (expected true), 900 blocks away " + (store.get(mc.player.getBlockX() + 900, mc.player.getBlockZ()) != 0) + " (expected false)");
                mc.getConnection().sendCommand("tp @s 250 140 120 0 90");
            }
            case 700 -> {
                mc.gui.setScreen(new MapScreen());
            }
            case 740 -> log(mc, "yaw " + mc.player.getYRot() + " (arrow should point that way: 0 south/down, 90 west/left, 180 north/up, -90 east/right)");
            case 760 -> grab(mc, "zoom 1");
            case 870 -> mc.player.setYRot(-90f);
            case 780 -> ((MapScreen) mc.gui.screen()).debugZoom(0.25f);
            case 840 -> grab(mc, "zoom quarter");
            case 860 -> ((MapScreen) mc.gui.screen()).debugZoom(4f);
            case 880 -> log(mc, "zoom after setting 4: " + ((MapScreen) mc.gui.screen()).debugZoomValue());
            case 920 -> grab(mc, "zoom 4");
            case 940 -> {
                mc.gui.setScreen(null);
                map.store().saveDirty();
            }
            case 1000 -> {
                var dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("inky-map");
                try (var files = java.nio.file.Files.walk(dir)) {
                    log(mc, "region files saved: " + files.filter(p -> p.toString().endsWith(".bin")).count() + " (expected at least 1)");
                } catch (java.io.IOException e) {
                    log(mc, "no map folder: " + e);
                }
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[maptest] screenshot {}: {}", label, msg.getString()));
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[maptest] {} (pos {}, {}, {})", msg, mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
    }
}
