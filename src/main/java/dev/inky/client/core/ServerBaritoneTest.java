package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.baritone.BaritoneSettings;
import dev.inky.client.module.modules.baritone.Explore;
import dev.inky.client.module.modules.baritone.Follow;
import dev.inky.client.module.modules.baritone.Goto;
import dev.inky.client.module.modules.baritone.Mine;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testBaritone=true} into a local
 * dedicated server with a stand-in Baritone API mod (it prints every command it receives with
 * {@code [baritone-stub]}). Checks that the Baritone modules register, push settings, start and
 * hand over jobs, stop when a job ends, refuse jobs they cannot start, and that {@code .b} works.
 * Logs with {@code [baritonetest]} and closes the game.
 */
public final class ServerBaritoneTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBaritone");

    private static int ticks;
    private static boolean stopped;

    private ServerBaritoneTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped || mc.player == null || mc.getConnection() == null) return;
        var modules = InkyClient.MODULE_MANAGER;
        Mine mine = (Mine) modules.getByName("Mine");
        Goto go = (Goto) modules.getByName("Goto");
        Follow follow = (Follow) modules.getByName("Follow");
        Explore explore = (Explore) modules.getByName("Explore");
        switch (++ticks) {
            case 100 -> {
                log("available " + BaritoneBridge.available() + ", modules Mine " + (mine != null) + " Goto " + (go != null)
                    + " Follow " + (follow != null) + " Explore " + (explore != null) + " Farm " + (modules.getByName("Farm") != null)
                    + " BaritoneSettings " + (BaritoneSettings.INSTANCE != null));
                BaritoneSettings.INSTANCE.parkour.setValue(true);
                BaritoneSettings.INSTANCE.maxFall.setValueRaw(7);
                log("settings pushed: allowParkour " + BaritoneBridge.get("allowParkour") + " (expected true), maxFallHeightNoWater "
                    + BaritoneBridge.get("maxFallHeightNoWater") + " (expected 7)");
            }
            case 110 -> {
                mine.amount.setValueRaw(5);
                mine.iron.setValue(true);
                mine.enable();
                log("Mine enabled " + mine.isEnabled() + " (expected true; stub mines for 3 s)");
            }
            case 200 -> log("Mine enabled " + mine.isEnabled() + " (expected false: finished)");
            case 210 -> {
                go.setCoordinates(10, 64, -20);
                go.enable();
                log("Goto enabled " + go.isEnabled());
            }
            case 240 -> {
                explore.enable();
                log("Explore enabled " + explore.isEnabled() + ", Goto enabled " + go.isEnabled() + " (expected true, false: handed over)");
            }
            case 260 -> {
                follow.who.setValue(Follow.Who.FRIENDS);
                follow.enable();
                log("Follow with no friends enabled " + follow.isEnabled() + " (expected false), Explore still enabled "
                    + explore.isEnabled() + " (expected true)");
            }
            case 280 -> {
                explore.disable();
                log("Explore disabled (stub should get stop)");
            }
            case 300 -> {
                mc.player.connection.sendChat(".b goto 1 70 2");
                log("sent .b goto 1 70 2");
            }
            case 320 -> {
                log("Goto enabled " + go.isEnabled() + " (expected true), target " + go.getInfo() + " (expected 1 70 2)");
                mc.player.connection.sendChat(".b stop");
            }
            case 340 -> {
                log("after .b stop: Goto enabled " + go.isEnabled() + " (expected false)");
                Module farm = modules.getByName("Farm");
                farm.enable();
            }
            case 360 -> {
                log("done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    private static void log(String msg) {
        InkyClient.LOG.info("[baritonetest] {}", msg);
    }
}
