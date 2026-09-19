package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.core.map.OreMemory;
import dev.inky.client.core.map.PlayerTracker;
import dev.inky.client.module.modules.render.WorldMap;
import dev.inky.client.module.modules.render.XRay;
import dev.inky.client.ui.MapScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development aid, off unless launched with {@code -Dinky.testMapServer=true} straight into a
 * local dedicated server (normal terrain, operator), with a second client named Bystander
 * online. Explores four far-apart spots, checks XRay's anti-xray verdict and ore memory, walks
 * Bystander about and then out of range, screenshots the map (live player, last-seen player, far
 * zoom), then buries a sea of diamond ore to check fake-ore detection. Logs with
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
        XRay xray = XRay.INSTANCE;
        switch (ticks) {
            case 60 -> {
                cmd(mc, "gamemode creative");
                cmd(mc, "gamemode creative Bystander");
                cmd(mc, "tp @s 0 150 0 0 90");
            }
            case 80 -> cmd(mc, "fill -32 -50 -32 31 -43 31 minecraft:deepslate replace minecraft:diamond_ore");
            case 120 -> xray.enable();
            case 140 -> cmd(mc, "tp @s 1500 150 0");
            case 240 -> cmd(mc, "tp @s 1500 150 1500");
            case 340 -> cmd(mc, "tp @s 0 150 1500");
            case 440 -> cmd(mc, "tp @s 0 150 0");
            case 520 -> log(mc, "anti-xray verdict " + xray.verdict() + " (expected NONE on a vanilla server), remembered "
                + OreMemory.INSTANCE.size() + " valuable blocks (expected some)");
            case 540 -> cmd(mc, "tp Bystander 12 100 12");
            case 650 -> mc.gui.setScreen(new MapScreen());
            case 660 -> ((MapScreen) mc.gui.screen()).debugZoom(2f);
            case 700 -> {
                var seen = PlayerTracker.INSTANCE.recent(30);
                log(mc, "tracked players " + seen.size() + " (expected 1), visible " + (!seen.isEmpty() && seen.get(0).visible)
                    + ", trail points " + (seen.isEmpty() ? 0 : seen.get(0).trail.size()) + " (expected several)");
                grab(mc, "live player");
            }
            case 720 -> cmd(mc, "tp Bystander 4000 120 4000");
            case 780 -> {
                var seen = PlayerTracker.INSTANCE.recent(30);
                log(mc, "after Bystander left: tracked " + seen.size() + " (expected 1), visible "
                    + (!seen.isEmpty() && seen.get(0).visible) + " (expected false: a last-seen marker)");
                grab(mc, "last seen player");
            }
            case 790 -> ((MapScreen) mc.gui.screen()).debugZoom(1f);
            case 800 -> grab(mc, "zoom 1 with ores");
            case 810 -> ((MapScreen) mc.gui.screen()).debugZoom(1 / 32f);
            case 880 -> {
                log(mc, "far zoom: regions " + MapScreen.debugRegions + ", built " + MapScreen.debugBuilt + ", drawn " + MapScreen.debugDrawn);
                grab(mc, "far zoom");
            }
            case 900 -> ((MapScreen) mc.gui.screen()).debugZoom(1 / 64f);
            case 960 -> grab(mc, "farthest zoom");
            case 980 -> {
                mc.gui.setScreen(null);
                WorldMap.INSTANCE.store().saveDirty();
                // A server with Paper's anti-xray (engine mode 2) buries fake ores everywhere; imitate that.
                cmd(mc, "fill -32 -50 -32 31 -43 31 minecraft:diamond_ore");
            }
            case 1040 -> xray.debugResetVerdict();
            case 1140 -> log(mc, "after burying fake diamonds: verdict " + xray.verdict() + " (expected FAKE_ORES), exposed only "
                + xray.exposedOnly() + " (expected true)");
            // Paper's anti-xray sends the real blocks around one that changes; a block update is always real.
            case 1145 -> cmd(mc, "setblock 40 -60 40 minecraft:diamond_ore");
            case 1155 -> log(mc, "buried diamond sent in a block update: confirmed real "
                + xray.confirmedReal(new net.minecraft.core.BlockPos(40, -60, 40)) + " (expected true)");
            case 1160 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> {
                // Walk Bystander about so there is a trail.
                if (ticks > 560 && ticks < 720 && ticks % 12 == 0) {
                    int step = (ticks - 560) / 12;
                    cmd(mc, "tp Bystander " + (12 + step * 5) + " 100 " + (12 + (step % 4) * 4));
                }
            }
        }
    }

    private static void cmd(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[maptest] screenshot {}: {}", label, msg.getString()));
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[maptest] {} (pos {}, {}, {})", msg, mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
    }
}
