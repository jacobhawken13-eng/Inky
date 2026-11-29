package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.DigRadar;
import dev.inky.client.module.modules.render.DigSites;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development aid, off unless launched with {@code -Dinky.testDigRadar=true} onto a server as an
 * operator (the dev server's flat world).
 *
 * <p>Builds two blocks of stone east and west of you, then turns DigRadar on (with its line raised
 * so the flat world counts as deep) and carves a tunnel through each: the east one also gets two
 * chests and a sign. DigRadar must call the east one an underground base and the west one digging,
 * from the block changes alone. Screenshots the tunnels through the stone. Logs with
 * {@code [digtest]} and closes the game.
 */
public final class DigRadarSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testDigRadar");
    private static int ticks, x, y, z;

    private DigRadarSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                x = mc.player.getBlockX(); y = mc.player.getBlockY(); z = mc.player.getBlockZ();
                c.sendCommand("time set noon");
                c.sendCommand("fill " + (x + 30) + " " + y + " " + (z - 4) + " " + (x + 45) + " " + (y + 5) + " " + (z + 4) + " stone");
                c.sendCommand("fill " + (x - 45) + " " + y + " " + (z - 4) + " " + (x - 30) + " " + (y + 5) + " " + (z + 4) + " stone");
            }
            case 60 -> {
                DigRadar radar = DigRadar.INSTANCE;
                radar.belowY.setValue(400);
                radar.enable();
                InkyClient.MODULE_MANAGER.getByName("BaseFinder").enable();
            }
            case 80 -> {
                // East: a tunnel into a room with storage.
                c.sendCommand("fill " + (x + 31) + " " + (y + 1) + " " + z + " " + (x + 44) + " " + (y + 2) + " " + (z + 1) + " air");
                c.sendCommand("fill " + (x + 38) + " " + (y + 1) + " " + (z - 3) + " " + (x + 43) + " " + (y + 3) + " " + (z + 3) + " air");
                c.sendCommand("setblock " + (x + 42) + " " + (y + 1) + " " + (z - 3) + " chest");
                c.sendCommand("setblock " + (x + 41) + " " + (y + 1) + " " + (z - 3) + " chest");
                c.sendCommand("setblock " + (x + 40) + " " + (y + 1) + " " + (z - 3) + " oak_sign");
                // West: just a tunnel.
                c.sendCommand("fill " + (x - 44) + " " + (y + 1) + " " + z + " " + (x - 31) + " " + (y + 2) + " " + (z + 1) + " air");
            }
            case 120 -> {
                DigRadar radar = DigRadar.INSTANCE;
                radar.debugRefresh();
                for (String line : radar.describe()) InkyClient.LOG.info("[digtest] {}", line);
                var east = radar.sites().stream().filter(s -> s.cx() > x).findFirst();
                var west = radar.sites().stream().filter(s -> s.cx() < x).findFirst();
                InkyClient.LOG.info("[digtest] {}", east.isPresent() && east.get().kind() == DigSites.Kind.BASE
                    ? "PASS the east tunnel with chests and a sign is an underground base (" + east.get().notableText() + ")"
                    : "FAIL east: " + east.map(Object::toString).orElse("not seen"));
                InkyClient.LOG.info("[digtest] {}", west.isPresent() && west.get().kind() == DigSites.Kind.DIGGING
                    ? "PASS the west tunnel is someone digging (" + west.get().dug() + " dug)"
                    : "FAIL west: " + west.map(Object::toString).orElse("not seen"));
                mc.player.setYRot(-90);
                mc.player.setXRot(8);
            }
            case 150 -> Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> InkyClient.LOG.info("[digtest] tunnels: {}", msg.getString()));
            case 160 -> {
                DigRadar.INSTANCE.belowY.setValue(32);
                InkyClient.LOG.info("[digtest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
