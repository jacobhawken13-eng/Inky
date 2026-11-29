package dev.inky.client.core;

import dev.inky.client.InkyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Development aid, off unless launched with {@code -Dinky.testProbe=true} into any world. Runs the
 * depth probe on the world as sent, then blanks the lowest band of every nearby chunk in the
 * client's copy only (what a "hide everything below Y" anti-xray does) and probes again: the second
 * report must say that band is blanked. Logs with {@code [probetest]} and closes the game.
 */
public final class ProbeSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testProbe");
    private static int ticks;

    private ProbeSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        switch (++ticks) {
            case 60 -> DepthProbe.run(mc);
            case 70 -> {
                int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4, n = 0;
                for (int cx = pcx - 4; cx <= pcx + 4; cx++) for (int cz = pcz - 4; cz <= pcz + 4; cz++) {
                    var chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                    if (chunk == null) continue;
                    var s = chunk.getSections()[0];
                    // Straight into the palette: the section's own counters stay as the server sent them.
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        s.getStates().getAndSetUnchecked(x, y, z, Blocks.AIR.defaultBlockState());
                    }
                    n++;
                }
                InkyClient.LOG.info("[probetest] blanked the lowest band of {} chunks", n);
            }
            case 80 -> DepthProbe.run(mc);
            case 100 -> {
                InkyClient.LOG.info("[probetest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
