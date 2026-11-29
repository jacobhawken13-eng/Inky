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
    private static BlockPos glowstone, torch, origin;

    private LightLeakSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                BlockPos at = mc.player.blockPosition();
                origin = at;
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
                    leak.shown().size(), leak.shown().isEmpty() ? "PASS (nothing unexplained)" : "FAIL " + leak.shown());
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
                boolean found = leak.shown().stream().anyMatch(l -> l.contains(glowstone.getX(), glowstone.getY(), glowstone.getZ()));
                InkyClient.LOG.info("[lighttest] hidden glowstone: {} findings {}", leak.shown().size(), leak.shown());
                InkyClient.LOG.info("[lighttest] {}", found
                    ? "PASS the hidden light was found at " + glowstone.toShortString()
                    : "FAIL the hidden light was missed");
            }
            case 130 -> {
                // A lit room behind stone walls (torch, lantern, lit furnace) and, beside it, an
                // amethyst geode: anti-xray hides both, only one is a build.
                int x = origin.getX(), y = origin.getY(), z = origin.getZ();
                connection.sendCommand("fill " + (x + 14) + " " + (y - 1) + " " + (z - 4) + " " + (x + 24) + " " + (y + 4) + " " + (z + 18) + " air");
                connection.sendCommand("fill " + (x + 16) + " " + (y - 1) + " " + (z - 3) + " " + (x + 22) + " " + (y + 3) + " " + (z + 3) + " stone hollow");
                connection.sendCommand("setblock " + (x + 18) + " " + y + " " + (z - 1) + " torch");
                connection.sendCommand("setblock " + (x + 20) + " " + y + " " + (z + 1) + " furnace[lit=true]");
                connection.sendCommand("setblock " + (x + 19) + " " + y + " " + (z - 2) + " lantern");
                connection.sendCommand("fill " + (x + 16) + " " + (y - 1) + " " + (z + 9) + " " + (x + 22) + " " + (y + 3) + " " + (z + 16) + " stone hollow");
                for (int i = 0; i < 6; i++) {
                    connection.sendCommand("setblock " + (x + 17 + (i % 3) * 2) + " " + y + " " + (z + 10 + (i / 3) * 4) + " large_amethyst_bud[facing=up]");
                }
            }
            case 180 -> {
                // Hide both the way anti-xray does: every block inside becomes stone in the client's
                // copy only, while the light the server sent stays.
                int x = origin.getX(), y = origin.getY(), z = origin.getZ();
                int hidden = hide(mc, new BlockPos(x + 17, y, z - 2), new BlockPos(x + 21, y + 2, z + 2))
                    + hide(mc, new BlockPos(x + 17, y, z + 10), new BlockPos(x + 21, y + 2, z + 15));
                InkyClient.LOG.info("[lighttest] hid {} blocks of the room and the geode", hidden);
            }
            case 190 -> {
                LightLeak leak = LightLeak.INSTANCE;
                leak.debugScanNow();
                for (var f : leak.findings()) InkyClient.LOG.info("[lighttest] finding {}% {} natural={} spots={} light={} at {} {} {}",
                    f.score(), f.reason(), f.natural(), f.spots(), f.maxLight(), f.ax(), f.ay(), f.az());
                int x = origin.getX(), z = origin.getZ();
                var room = leak.shown().stream().filter(f -> f.contains(x + 19, origin.getY(), z)).findFirst();
                var geode = leak.findings().stream().filter(f -> f.contains(x + 19, origin.getY(), z + 12)).findFirst();
                InkyClient.LOG.info("[lighttest] {}", room.isPresent() && room.get().score() >= 75
                    ? "PASS the hidden room is shown as likely built: " + room.get().reason()
                    : "FAIL the hidden room " + room.map(f -> "scored " + f.score()).orElse("was not shown"));
                InkyClient.LOG.info("[lighttest] {}", geode.isPresent() && geode.get().natural() && !leak.shown().contains(geode.get())
                    ? "PASS the geode is one natural finding, not shown"
                    : "FAIL the geode " + geode.map(Object::toString).orElse("was not found at all"));
                InkyClient.LOG.info("[lighttest] {} findings in all, {} shown (was one label per spot before)", leak.findings().size(), leak.shown().size());
                mc.player.setYRot(-75);
                mc.player.setXRot(12);
            }
            case 215 -> grab(mc, "labels");
            case 220 -> {
                LightLeak.INSTANCE.natural.setValue(true);
                mc.player.setYRot(-55);
            }
            case 245 -> grab(mc, "labels with natural");
            case 260 -> {
                LightLeak.INSTANCE.natural.setValue(false);
                InkyClient.LOG.info("[lighttest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    /** Turns every block in the box into stone in the client's chunk data only. */
    private static int hide(Minecraft mc, BlockPos from, BlockPos to) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(from, to)) {
            var chunk = mc.level.getChunkAt(p);
            var section = chunk.getSection(chunk.getSectionIndex(p.getY()));
            section.setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15, Blocks.STONE.defaultBlockState());
            n++;
        }
        return n;
    }

    private static void grab(Minecraft mc, String label) {
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[lighttest] {}: {}", label, msg.getString()));
    }
}
