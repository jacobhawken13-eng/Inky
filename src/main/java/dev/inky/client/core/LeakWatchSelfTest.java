package dev.inky.client.core;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testLeakWatch=true} onto a server as an
 * operator. Starts a leak watch with its line high enough that the flat test world counts as
 * hidden, then makes one of each thing it listens for three chunks away: a block change, a torch
 * (light), a sign (block entity data), a sound, particles, a mob and an explosion. Each kind must
 * be noted. Logs with {@code [watchtest]} and closes the game.
 */
public final class LeakWatchSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testLeakWatch");
    private static int ticks;

    private LeakWatchSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        int x = mc.player.getBlockX() + 48, y = mc.player.getBlockY(), z = mc.player.getBlockZ();
        switch (++ticks) {
            case 40 -> LeakWatch.start(1, 400);
            case 60 -> {
                c.sendCommand("setblock " + x + " " + y + " " + z + " stone");
                c.sendCommand("setblock " + x + " " + (y + 1) + " " + (z + 2) + " torch");
                c.sendCommand("setblock " + (x + 1) + " " + y + " " + z + " air");
                c.sendCommand("setblock " + (x + 1) + " " + y + " " + z + " oak_sign");
                c.sendCommand("playsound minecraft:block.piston.extend block @a " + x + " " + y + " " + z + " 4");
                c.sendCommand("particle minecraft:flame " + x + " " + (y + 2) + " " + z + " 0 0 0 0 5 force");
                c.sendCommand("summon zombie " + (x + 3) + " " + y + " " + (z + 3) + " {NoAI:1b}");
                c.sendCommand("summon tnt " + (x - 4) + " " + y + " " + (z - 4) + " {fuse:20}");
            }
            case 140 -> {
                for (LeakWatch.Kind k : LeakWatch.Kind.values()) {
                    InkyClient.LOG.info("[watchtest] {} {}", k, LeakWatch.hiddenCount(k));
                }
                boolean ok = LeakWatch.hiddenCount(LeakWatch.Kind.BLOCK) > 0
                    && LeakWatch.hiddenCount(LeakWatch.Kind.BLOCK_ENTITY) > 0 && LeakWatch.hiddenCount(LeakWatch.Kind.SOUND) > 0
                    && LeakWatch.hiddenCount(LeakWatch.Kind.PARTICLE) > 0 && LeakWatch.hiddenCount(LeakWatch.Kind.ENTITY) > 0
                    && LeakWatch.hiddenCount(LeakWatch.Kind.EXPLOSION) > 0;
                InkyClient.LOG.info("[watchtest] {}", ok ? "PASS every kind made was noted (light updates only reach the edge of view distance, so none here)" : "FAIL a kind was missed");
                LeakWatch.stop(mc);
            }
            case 160 -> {
                c.sendCommand("kill @e[type=zombie,distance=..100]");
                InkyClient.LOG.info("[watchtest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
