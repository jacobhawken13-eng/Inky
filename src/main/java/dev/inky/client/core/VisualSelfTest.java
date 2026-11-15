package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.core.streamproof.StreamProofOverlay;
import dev.inky.client.module.modules.misc.StreamProof;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development aid, off unless launched with {@code -Dinky.testVisuals=true} straight into a
 * singleplayer world. Builds a double chest, a single chest, a 3x2 diamond vein and an L of gold,
 * then saves a screenshot with ChestESP and XRay on (one box around the double chest, one outline
 * around each vein), and at midnight the StreamProof overlay with Private Brightness. Logs with
 * {@code [vistest]} and closes the game.
 */
public final class VisualSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testVisuals");
    private static int ticks;

    private VisualSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        switch (++ticks) {
            case 40 -> {
                run(mc, "gamemode creative @s");
                run(mc, "time set noon");
                run(mc, "fill -8 199 -2 8 199 12 minecraft:stone");
                run(mc, "fill -8 200 -2 8 206 12 minecraft:air");
                run(mc, "setblock -3 200 5 minecraft:chest[facing=south,type=right]");
                run(mc, "setblock -2 200 5 minecraft:chest[facing=south,type=left]");
                run(mc, "setblock 0 200 5 minecraft:chest[facing=south]");
                run(mc, "fill 2 200 5 4 201 5 minecraft:diamond_ore");
                run(mc, "fill -6 200 7 -6 202 7 minecraft:gold_ore");
                run(mc, "setblock -5 200 7 minecraft:gold_ore");
                // Common ores and a dark-coloured one, for their labels.
                run(mc, "fill 6 200 9 7 200 9 minecraft:iron_ore");
                run(mc, "fill -8 200 10 -7 201 10 minecraft:coal_ore");
                run(mc, "setblock 5 202 11 minecraft:lapis_ore");
                run(mc, "setblock -1 200 11 minecraft:spawner");
                run(mc, "tp @s -0.5 200 -1.5 0 25");
                run(mc, "item replace entity @s weapon.mainhand with minecraft:air");
                InkyClient.MODULE_MANAGER.getByName("ChestESP").enable();
                dev.inky.client.module.modules.render.XRay.INSTANCE.outline.setValue(true);
                InkyClient.MODULE_MANAGER.getByName("XRay").enable();
            }
            case 160 -> {
                grab(mc, "boxes and veins");
                InkyClient.LOG.info("[vistest] xray {}", dev.inky.client.module.modules.render.XRay.INSTANCE.debugOutlines());
            }
            case 170 -> {
                // A map region changed, saved and dropped from memory (as walking far off does) must
                // keep its version when read back, or its tile is never redrawn.
                var store = dev.inky.client.module.modules.render.WorldMap.INSTANCE.store();
                store.set(100 * 512 + 5, 100 * 512 + 5, (byte) 5);
                store.set(100 * 512 + 6, 100 * 512 + 5, (byte) 9);
                int before = store.version(100, 100);
                store.saveDirty();
                store.trim(0, 0, 0);
                boolean dropped = !store.loaded(100, 100);
                var back = store.peek(100, 100);
                InkyClient.LOG.info("[vistest] map region version {} , dropped from memory {}, read back with version {} (expected the same)",
                    before, dropped, back == null ? "none" : back.version);
            }
            case 180 -> {
                run(mc, "time set midnight");
                StreamProof.INSTANCE.enable();
            }
            case 260 -> StreamProofOverlay.requestDump("vistest-brightness");
            case 300 -> {
                InkyClient.LOG.info("[vistest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void run(Minecraft mc, String command) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withEntity(server.getPlayerList().getPlayer(mc.player.getUUID())), command));
    }

    private static void grab(Minecraft mc, String label) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[vistest] {}: {}", label, msg.getString()));
    }
}
