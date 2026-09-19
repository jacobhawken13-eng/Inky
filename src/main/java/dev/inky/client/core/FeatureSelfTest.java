package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.StashFinder;
import dev.inky.client.ui.ClickGuiScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development aid, off unless launched with {@code -Dinky.testFeatures=true} straight into a
 * singleplayer world. StashFinder: builds a stash, a base and a village-like decoy and checks that
 * the first two are found and the decoy is not. ClickGUI: drags the window by its header, checks
 * the position survives closing and reopening, and that a double click puts it back in the middle.
 * Logs with {@code [feattest]} and closes the game.
 */
public final class FeatureSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testFeatures");
    private static int ticks;

    private FeatureSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        switch (++ticks) {
            case 40 -> {
                run(mc, "gamemode creative @s");
                run(mc, "time set noon");
                run(mc, "fill -70 99 -70 70 99 70 minecraft:stone");
                // A stash: five shulker boxes and three chests.
                run(mc, "fill 40 100 40 44 100 40 minecraft:shulker_box");
                run(mc, "fill 40 100 42 42 100 42 minecraft:chest");
                // A base: beacon, enchanting table, two anvils, brewing stand, crafting tables, furnaces.
                run(mc, "setblock -60 100 40 minecraft:beacon");
                run(mc, "setblock -58 100 40 minecraft:enchanting_table");
                run(mc, "fill -56 100 40 -55 100 40 minecraft:anvil");
                run(mc, "setblock -53 100 40 minecraft:brewing_stand");
                run(mc, "fill -60 100 43 -59 100 43 minecraft:crafting_table");
                run(mc, "fill -57 100 43 -55 100 43 minecraft:furnace");
                // A village-like decoy: a bell with furnaces, crafting tables and a few chests. Not a find.
                run(mc, "setblock 0 100 -60 minecraft:bell");
                run(mc, "fill 2 100 -60 7 100 -60 minecraft:furnace");
                run(mc, "fill 2 100 -58 5 100 -58 minecraft:crafting_table");
                run(mc, "fill 2 100 -56 4 100 -56 minecraft:chest");
                run(mc, "tp @s 0.5 101 0.5 0 20");
                InkyClient.MODULE_MANAGER.getByName("StashFinder").enable();
            }
            case 200 -> {
                var finds = StashFinder.INSTANCE.current();
                InkyClient.LOG.info("[feattest] finds {} (expected a stash near 42 41 and a base near -57 41, nothing near 3 -58)", finds.size());
                for (var f : finds) {
                    InkyClient.LOG.info("[feattest]   {} at {} (stash {}, base {})", f.kind(), f.centre().toShortString(), f.stash(), f.base());
                }
                var wps = WaypointManager.INSTANCE.current().stream().map(WaypointManager.Waypoint::name).toList();
                InkyClient.LOG.info("[feattest] waypoints {}", wps);
                run(mc, "tp @s 42.5 104 33.5 0 30");
            }
            case 240 -> grab(mc, "stash box");
            case 260 -> mc.gui.setScreen(new ClickGuiScreen());
            // A real drag: press, move and release on separate ticks, with frames drawn in between.
            case 290 -> {
                ClickGuiScreen gui = (ClickGuiScreen) mc.gui.screen();
                InkyClient.LOG.info("[feattest] gui before drag: {}", gui.debugLayout());
                gui.debugPressHeader();
            }
            case 293 -> ((ClickGuiScreen) mc.gui.screen()).debugMoveBy(-30, 10);
            case 296 -> ((ClickGuiScreen) mc.gui.screen()).debugMoveBy(-30, 15);
            case 299 -> InkyClient.LOG.info("[feattest] gui mid-drag, frames later: {} (expected 60 left and 25 down)",
                ((ClickGuiScreen) mc.gui.screen()).debugLayout());
            case 302 -> {
                ClickGuiScreen gui = (ClickGuiScreen) mc.gui.screen();
                gui.debugRelease();
                InkyClient.LOG.info("[feattest] gui after release: {}", gui.debugLayout());
            }
            case 310 -> grab(mc, "moved gui");
            case 320 -> mc.gui.setScreen(null);
            case 330 -> mc.gui.setScreen(new ClickGuiScreen());
            case 360 -> {
                ClickGuiScreen gui = (ClickGuiScreen) mc.gui.screen();
                InkyClient.LOG.info("[feattest] gui reopened: {} (expected where it was left)", gui.debugLayout());
                gui.debugDoubleClickHeader();
                InkyClient.LOG.info("[feattest] gui after a double click on the header: {} (expected the middle again)", gui.debugLayout());
            }
            case 380 -> {
                mc.gui.setScreen(null);
                InkyClient.LOG.info("[feattest] done");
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
            msg -> InkyClient.LOG.info("[feattest] {}: {}", label, msg.getString()));
    }
}
