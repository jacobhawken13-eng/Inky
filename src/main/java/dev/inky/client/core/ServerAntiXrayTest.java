package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.core.map.OreMemory;
import dev.inky.client.module.modules.render.XRay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Checks XRay against a Paper server with anti-xray on (any engine mode). Launch with
 * -Dinky.testAntiXray=true and quick-play into the server. Logs the verdict and what the chunk
 * scan counted, screenshots the view, then mines next to a buried spot to check that the real
 * blocks the server reveals are shown. Logs with {@code [xraytest]} and closes the game.
 */
public final class ServerAntiXrayTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testAntiXray");

    private static int ticks;
    private static boolean stopped;

    private ServerAntiXrayTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        ++ticks;
        XRay xray = XRay.INSTANCE;
        switch (ticks) {
            case 40 -> {
                cmd(mc, "gamemode creative");
                cmd(mc, "tp @s 0 90 0 0 30");
            }
            case 80 -> xray.enable();
            case 400 -> {
                log(mc, "verdict " + xray.verdict() + ", exposed only " + xray.exposedOnly()
                    + ", scanned " + xray.debugChunks + " chunks, most buried diamond/debris in one " + xray.debugMaxRare
                    + ", longest one-ore layer run " + xray.debugMaxRun + ", remembered " + OreMemory.INSTANCE.size());
                grab(mc, "xray view");
            }
            case 420 -> cmd(mc, "tp @s 0 90 0 0 90");
            case 460 -> grab(mc, "xray looking down");
            case 480 -> {
                // Dig a shaft; the server then sends the real blocks around it.
                cmd(mc, "fill 0 30 0 0 -40 0 minecraft:air");
                cmd(mc, "tp @s 0.5 -40 0.5 0 0");
            }
            case 560 -> {
                log(mc, "after digging a shaft: verdict " + xray.verdict() + ", exposed only " + xray.exposedOnly());
                grab(mc, "xray in shaft");
            }
            case 600 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> {}
        }
    }

    private static void cmd(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[xraytest] screenshot {}: {}", label, msg.getString()));
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[xraytest] {} (pos {}, {}, {})", msg, mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
    }
}
