package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.BarrierView;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testBarriers=true} onto a flat server as an
 * operator: builds barriers (a wall, a solid cube, one on its own) and a light block, turns
 * BarrierView on and takes screenshots. Logs with {@code [barriertest]} and closes the game.
 */
public final class BarrierSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBarriers");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static int ticks;

    private BarrierSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[barriertest] " + msg, args);
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        BarrierView v = BarrierView.INSTANCE;
        switch (++ticks) {
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                c.sendCommand("tp @s 7000 " + Y + " 6990 facing 7003 " + (Y + 1) + " 7000");
            }
            case 40 -> {
                c.sendCommand("clear @s");
                c.sendCommand("fill 6990 " + Y + " 6995 7015 " + (Y + 8) + " 7010 air");
                c.sendCommand("fill 6995 " + Y + " 7000 7000 " + (Y + 3) + " 7000 barrier");      // a wall, 6 by 4
                c.sendCommand("fill 7003 " + Y + " 7000 7005 " + (Y + 2) + " 7002 barrier");      // a solid cube, 3 by 3 by 3
                c.sendCommand("setblock 7008 " + (Y + 1) + " 7000 barrier");                        // one on its own
                c.sendCommand("setblock 7010 " + (Y + 1) + " 7000 light");
                v.lightBlocks.setValue(true);
                v.throughWalls.setValue(false);
                if (!v.isEnabled()) v.enable();
            }
            case 80 -> {
                log("showing {} blocks (24 + 27 + 1 barriers, 1 light block = 53)", v.shown());
                log("{}", v.shown() == 53 ? "PASS every one found" : "FAIL expected 53");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    m -> log("screenshot: {}", m.getString()));
            }
            case 90 -> {
                v.disable();
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }
}
