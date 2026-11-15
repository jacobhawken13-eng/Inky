package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.LightLeak;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * Development aid, off unless launched with {@code -Dinky.testLightLeak=true} onto a server as an
 * operator in creative.
 *
 * <p>Checks both directions. First a plain lit area: torches, a lantern and glowstone left as they
 * are, where nothing should be reported, since every light has a source you can see. Then the
 * glowstone's block is swapped for stone in the chunk section alone, without telling the light
 * engine, which is exactly what a server's anti-xray does to your client: the block data says
 * stone, the light arrays still describe the glowstone. That one spot must then be reported.
 *
 * <p>Logs with {@code [lighttest]} and closes the game.
 */
public final class LightLeakSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testLightLeak");
    private static int ticks;
    private static BlockPos glowstone, torch;

    private LightLeakSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                BlockPos at = mc.player.blockPosition();
                int x = at.getX(), y = at.getY(), z = at.getZ();
                glowstone = new BlockPos(x + 6, y, z);
                torch = new BlockPos(x + 3, y, z + 3);
                connection.sendCommand("fill " + (x - 8) + " " + (y - 1) + " " + (z - 8) + " " + (x + 10) + " " + (y + 4) + " " + (z + 8) + " air");
                connection.sendCommand("fill " + (x - 8) + " " + (y - 1) + " " + (z - 8) + " " + (x + 10) + " " + (y - 1) + " " + (z + 8) + " stone");
                connection.sendCommand("setblock " + glowstone.getX() + " " + glowstone.getY() + " " + glowstone.getZ() + " glowstone");
                connection.sendCommand("setblock " + torch.getX() + " " + torch.getY() + " " + torch.getZ() + " torch");
                connection.sendCommand("setblock " + (x + 3) + " " + y + " " + (z - 3) + " lantern");
                connection.sendCommand("time set midnight");
                InkyClient.MODULE_MANAGER.getByName("LightLeak").enable();
            }
            case 80 -> {
                LightLeak leak = LightLeak.INSTANCE;
                leak.debugScanNow();
                InkyClient.LOG.info("[lighttest] lights everyone can see: {} finds {}",
                    leak.leaks().size(), leak.leaks().isEmpty() ? "PASS (nothing unexplained)" : "FAIL " + leak.leaks());
            }
            case 100 -> {
                // Hide the glowstone the way anti-xray does: block data only, light untouched.
                var chunk = mc.level.getChunkAt(glowstone);
                var section = chunk.getSection(chunk.getSectionIndex(glowstone.getY()));
                section.setBlockState(glowstone.getX() & 15, glowstone.getY() & 15, glowstone.getZ() & 15, Blocks.STONE.defaultBlockState());
                InkyClient.LOG.info("[lighttest] glowstone at {} now reads as {} with light {}",
                    glowstone.toShortString(), mc.level.getBlockState(glowstone).getBlock().getName().getString(),
                    mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, glowstone));
            }
            case 120 -> {
                LightLeak leak = LightLeak.INSTANCE;
                leak.debugScanNow();
                boolean found = leak.leaks().stream().anyMatch(l -> l.pos().equals(glowstone));
                InkyClient.LOG.info("[lighttest] hidden glowstone: {} finds {}", leak.leaks().size(), leak.leaks());
                InkyClient.LOG.info("[lighttest] {}", found
                    ? "PASS the hidden light was found at " + glowstone.toShortString()
                    : "FAIL the hidden light was missed");
            }
            case 140 -> {
                InkyClient.LOG.info("[lighttest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
