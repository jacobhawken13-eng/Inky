package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.BaseFinder;
import dev.inky.client.module.modules.render.BaseScoring;
import dev.inky.client.module.modules.render.Reveal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;

/**
 * Development aid, off unless launched with {@code -Dinky.testBaseFinder=true} onto a server as an
 * operator (the dev server's flat world).
 *
 * <p>Builds a small base east of you (chests, a bed, an enchanting table, an anvil, a lit
 * furnace, a sign, lights, an item frame and an armour stand), plays a piston sound in it, and
 * builds a village's worth of blocks around a bell to the west. BaseFinder must call the first a
 * likely base and the second a village. Reveal is on too: an eating sound played where nobody
 * stands must show as unseen activity on the Hidden Players HUD. Screenshots the base's label,
 * then the World Map. Logs with {@code [basetest]} and closes the game.
 */
public final class BaseFinderSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBaseFinder");
    private static int ticks;
    private static BlockPos at;

    private BaseFinderSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                at = mc.player.blockPosition();
                int x = at.getX(), y = at.getY(), z = at.getZ();
                c.sendCommand("time set noon");
                c.sendCommand("fill " + (x - 50) + " " + y + " " + (z - 12) + " " + (x + 40) + " " + (y + 6) + " " + (z + 12) + " air");
                // The base.
                for (int i = 0; i < 6; i++) set(c, x + 12 + i, y, z + 3, "chest");
                set(c, x + 13, y, z - 2, "red_bed");
                set(c, x + 15, y, z - 2, "crafting_table");
                set(c, x + 16, y, z - 2, "furnace[lit=true]");
                set(c, x + 14, y, z, "enchanting_table");
                set(c, x + 16, y, z, "anvil");
                set(c, x + 12, y, z, "oak_sign");
                set(c, x + 11, y, z - 3, "torch");
                set(c, x + 18, y, z - 3, "torch");
                set(c, x + 18, y, z + 1, "lantern");
                set(c, x + 12, y + 1, z + 5, "stone");
                c.sendCommand("summon item_frame " + (x + 12) + " " + (y + 1) + " " + (z + 4) + " {Facing:2b}");
                c.sendCommand("summon armor_stand " + (x + 17) + " " + y + " " + (z + 1));
                // The village.
                set(c, x - 35, y, z, "bell");
                set(c, x - 33, y, z, "red_bed");
                set(c, x - 37, y, z, "chest");
                set(c, x - 34, y, z + 2, "crafting_table");
                set(c, x - 36, y, z - 2, "torch");
                InkyClient.MODULE_MANAGER.getByName("BaseFinder").enable();
                InkyClient.MODULE_MANAGER.getByName("Reveal").enable();
                InkyClient.MODULE_MANAGER.getByName("World Map").enable();
            }
            case 60 -> {
                int x = at.getX(), y = at.getY(), z = at.getZ();
                c.sendCommand("playsound minecraft:block.piston.extend block @a " + (x + 15) + " " + y + " " + (z + 1));
                // Someone eating where nobody stands: Reveal's unseen activity.
                c.sendCommand("playsound minecraft:entity.generic.eat player @a " + (x + 9) + " " + y + " " + (z - 6));
            }
            case 90 -> {
                BaseFinder finder = BaseFinder.INSTANCE;
                finder.debugScanNow();
                for (var cand : finder.candidates()) {
                    InkyClient.LOG.info("[basetest] candidate {}% score {} {} at {} {} {} box {} {} {} to {} {} {}: {}",
                        cand.confidence(), Math.round(cand.score()), cand.structure(), cand.ax(), cand.ay(), cand.az(),
                        cand.minX(), cand.minY(), cand.minZ(), cand.maxX(), cand.maxY(), cand.maxZ(), cand.summary());
                }
                int x = at.getX(), z = at.getZ();
                var base = finder.candidates().stream()
                    .filter(k -> k.structure() == BaseScoring.Structure.NONE && Math.abs(k.ax() - (x + 15)) < 10 && Math.abs(k.az() - z) < 10)
                    .findFirst();
                var village = finder.candidates().stream()
                    .filter(k -> Math.abs(k.ax() - (x - 35)) < 10 && Math.abs(k.az() - z) < 10).findFirst();
                InkyClient.LOG.info("[basetest] {}", base.isPresent() && base.get().confidence() >= finder.minConfidence.asInt()
                    ? "PASS the base was found, " + base.get().confidence() + "% sure: " + base.get().summary()
                    : "FAIL the base " + base.map(k -> "only scored " + k.confidence() + "%").orElse("was not found"));
                InkyClient.LOG.info("[basetest] {}", village.isPresent() && village.get().structure() == BaseScoring.Structure.VILLAGE
                    && !finder.shown().contains(village.get())
                    ? "PASS the bell marks a village, which is not shown as a base"
                    : "FAIL the village " + village.map(Object::toString).orElse("was not seen"));
                boolean heard = base.isPresent() && base.get().summary().contains("piston");
                InkyClient.LOG.info("[basetest] {}", base.isPresent() && base.get().categories().size() >= 3
                    ? "PASS clues from " + base.get().categories() + (heard ? " (piston heard)" : "")
                    : "FAIL too few kinds of clues");
                var ghosts = Reveal.INSTANCE.recentGhosts();
                InkyClient.LOG.info("[basetest] {}", ghosts.stream().anyMatch(g -> g.what().contains("ate"))
                    ? "PASS Reveal heard someone unseen eating: " + ghosts
                    : "FAIL Reveal did not report the eating sound: " + ghosts);
                mc.player.setYRot(-90);
                mc.player.setXRot(18);
            }
            case 115 -> grab(mc, "base label");
            case 120 -> {
                var map = new dev.inky.client.ui.MapScreen();
                mc.gui.setScreen(map);
                map.debugZoom(4f);
                map.debugCenter(at.getX() - 10, at.getZ());
            }
            case 150 -> grab(mc, "map");
            case 160 -> {
                mc.gui.setScreen(null);
                InkyClient.LOG.info("[basetest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void set(net.minecraft.client.multiplayer.ClientPacketListener c, int x, int y, int z, String block) {
        c.sendCommand("setblock " + x + " " + y + " " + z + " " + block);
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[basetest] {}: {}", label, msg.getString()));
    }
}
