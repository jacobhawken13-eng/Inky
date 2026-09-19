package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.core.streamproof.StreamProofOverlay;
import dev.inky.client.module.modules.misc.StreamProof;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/**
 * Development aid, off unless launched with {@code -Dinky.testStreamProof=true} straight into a
 * singleplayer world. With StreamProof, ChestESP and XRay on and a sword in hand in front of a row
 * of chests, saves the overlay alone (the hand must cut the boxes out), the overlay with the
 * inventory open (it must be empty), and the game frame right after XRay turns on (the world must
 * not blank). Logs with {@code [streamtest]} and closes the game.
 */
public final class StreamProofSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testStreamProof");
    private static int ticks;

    private StreamProofSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        switch (++ticks) {
            case 40 -> {
                run(mc, "gamemode creative @s");
                run(mc, "time set noon");
                run(mc, "tp @s 0.5 200 0.5 -35 35"); // turned so the chests pass behind the sword
                run(mc, "fill -6 199 -6 6 199 6 minecraft:stone");
                run(mc, "fill -6 200 -6 6 206 6 minecraft:air");
                run(mc, "fill -2 200 3 2 200 3 minecraft:chest");
                run(mc, "item replace entity @s weapon.mainhand with minecraft:diamond_sword");
                StreamProof.INSTANCE.enable();
                InkyClient.MODULE_MANAGER.getByName("ChestESP").enable();
                InkyClient.MODULE_MANAGER.getByName("XRay").enable();
            }
            // Late enough for the new area's chunks to be built, so the chests are in view.
            case 180 -> StreamProofOverlay.requestDump("streamtest-overlay-hand");
            case 190 -> grab(mc, "streamtest-frame-hand");
            case 200 -> mc.gui.setScreen(new InventoryScreen(mc.player));
            case 240 -> StreamProofOverlay.requestDump("streamtest-overlay-inventory");
            case 250 -> {
                mc.gui.setScreen(null);
                InkyClient.MODULE_MANAGER.getByName("XRay").disable();
            }
            case 290 -> {
                InkyClient.LOG.info("[streamtest] XRay on; the next frames must still show the world");
                InkyClient.MODULE_MANAGER.getByName("XRay").enable();
            }
            case 291 -> grab(mc, "streamtest-frame-xray-1");
            case 293 -> grab(mc, "streamtest-frame-xray-3");
            case 330 -> {
                InkyClient.LOG.info("[streamtest] done");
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

    private static void grab(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            msg -> InkyClient.LOG.info("[streamtest] saved {}: {}", name, msg.getString()));
    }
}
