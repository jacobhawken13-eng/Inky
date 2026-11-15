package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.ContainerMemory;
import dev.inky.client.schematic.Schematic;
import dev.inky.client.schematic.SchematicReader;
import dev.inky.client.schematic.WorldSaver;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Development aid, off unless launched with {@code -Dinky.testBuildTools=true} onto a flat server as
 * an operator. Logs with {@code [buildtest]} and closes the game.
 *
 * <ol>
 *   <li><b>Save from world:</b> builds a small house, saves it, reads the file back and compares
 *       every block with the world; screenshots of the selection, the Save screen and the preview.</li>
 *   <li><b>Undo and redo:</b> pastes it over other blocks, then undo, redo, undo, checking the world
 *       each time against how it was before and after the paste.</li>
 *   <li><b>Refill:</b> an empty hotbar, planks in the inventory and stone in a chest opened once;
 *       the printer has to get both itself and finish the build.</li>
 * </ol>
 */
public final class BuildToolsSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBuildTools");
    private static int ticks, y;
    private static BlockPos house, pasteAt, refillAt, chest;
    private static Path saved, refillFile;
    private static final Map<Long, BlockState> before = new HashMap<>(), after = new HashMap<>();
    private static int failures;

    private BuildToolsSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[buildtest] " + msg, args);
    }

    private static void shot(Minecraft mc, String what) {
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
            m -> log("screenshot of {}: {}", what, m.getString()));
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        Hologram h = Hologram.INSTANCE;
        switch (++ticks) {
            // -- Save from world ----------------------------------------------------------------------
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                h.printer.setValue(false);
                h.clear();
                y = Integer.getInteger("inky.testGroundY", -60); // the flat test world: grass top at -61
                house = new BlockPos(4002, y, 4002);
                c.sendCommand("tp @s 4000 " + y + " 4000");
            }
            case 30 -> {
                int x = house.getX(), z = house.getZ();
                c.sendCommand(fill(x - 2, y, z - 2, x + 14, y + 10, z + 14, "air"));
                c.sendCommand(fill(x, y, z, x + 11, y, z + 11, "stone_bricks"));
                c.sendCommand(fill(x, y + 1, z, x + 11, y + 4, z, "oak_planks"));
                c.sendCommand(fill(x, y + 1, z + 11, x + 11, y + 4, z + 11, "oak_planks"));
                c.sendCommand(fill(x, y + 1, z, x, y + 4, z + 11, "spruce_log[axis=y]"));
                c.sendCommand(fill(x + 11, y + 1, z, x + 11, y + 4, z + 11, "spruce_log[axis=y]"));
                c.sendCommand(fill(x + 3, y + 2, z, x + 8, y + 3, z, "glass_pane"));
                c.sendCommand(fill(x, y + 5, z, x + 11, y + 5, z + 11, "oak_stairs[facing=north]"));
                c.sendCommand(fill(x + 2, y + 6, z + 2, x + 9, y + 6, z + 9, "red_wool"));
                c.sendCommand("setblock " + (x + 5) + " " + (y + 1) + " " + (z + 11) + " oak_door[half=lower,facing=south] strict");
                c.sendCommand("setblock " + (x + 5) + " " + (y + 2) + " " + (z + 11) + " oak_door[half=upper,facing=south] strict");
                c.sendCommand("setblock " + (x + 4) + " " + (y + 1) + " " + (z + 5) + " red_bed[part=foot,facing=east] strict");
                c.sendCommand("setblock " + (x + 5) + " " + (y + 1) + " " + (z + 5) + " red_bed[part=head,facing=east] strict");
                c.sendCommand("setblock " + (x + 8) + " " + (y + 1) + " " + (z + 8) + " lantern");
            }
            case 60 -> {
                WorldSaver.setCorner(1, house);
                WorldSaver.setCorner(2, house.offset(11, 6, 11));
                h.showSelection();
                c.sendCommand("tp @s 3995 " + (y + 9) + " 3995 facing " + (house.getX() + 6) + " " + (y + 2) + " " + (house.getZ() + 6));
            }
            case 90 -> shot(mc, "the selection");
            case 95 -> {
                String error = WorldSaver.save("selftest-house");
                check(error == null, "save started" + (error == null ? "" : ": " + error));
            }
            case 140 -> {
                saved = WorldSaver.lastSaved();
                check(saved != null && !WorldSaver.saving(), "saved to " + saved);
                try {
                    Schematic s = SchematicReader.read(saved);
                    int same = 0, differ = 0;
                    for (int dy = 0; dy < s.sizeY(); dy++)
                        for (int dz = 0; dz < s.sizeZ(); dz++)
                            for (int dx = 0; dx < s.sizeX(); dx++) {
                                if (s.get(dx, dy, dz) == mc.level.getBlockState(house.offset(dx, dy, dz))) same++;
                                else {
                                    if (differ < 5) log("  differs at {} {} {}: file {} world {}", dx, dy, dz, s.get(dx, dy, dz), mc.level.getBlockState(house.offset(dx, dy, dz)));
                                    differ++;
                                }
                            }
                    log("file {}x{}x{}, {} blocks; {} same as the world, {} different", s.sizeX(), s.sizeY(), s.sizeZ(), s.solidCount(), same, differ);
                    check(differ == 0 && s.sizeX() == 12 && s.sizeY() == 7 && s.sizeZ() == 12, "the saved file matches the world block for block");
                } catch (Exception e) {
                    check(false, "reading it back: " + e);
                }
            }
            case 150 -> mc.gui.setScreen(new dev.inky.client.ui.SchematicSaveScreen(null));
            case 165 -> shot(mc, "the Save screen");
            case 175 -> {
                var screen = new dev.inky.client.ui.SchematicScreen();
                mc.gui.setScreen(screen);
                screen.debugHover(saved);
            }
            case 230 -> shot(mc, "the preview");
            case 250 -> {
                mc.gui.setScreen(null);
                WorldSaver.clearSelection();
            }

            // -- Undo and redo ------------------------------------------------------------------------
            case 260 -> {
                pasteAt = new BlockPos(4042, y, 4002);
                c.sendCommand("tp @s 4040 " + y + " 4000");
            }
            case 270 -> {
                int x = pasteAt.getX(), z = pasteAt.getZ();
                c.sendCommand(fill(x - 2, y, z - 2, x + 14, y + 10, z + 14, "air"));
                c.sendCommand(fill(x, y, z, x + 13, y, z + 13, "sandstone"));
                for (int i = 0; i < 6; i++) c.sendCommand(fill(x + 1 + i * 2, y + 1, z + 3, x + 1 + i * 2, y + 2 + i, z + 3, "blue_wool"));
                c.sendCommand(fill(x + 2, y + 1, z + 7, x + 10, y + 3, z + 7, "glass"));
            }
            case 290 -> {
                String error = h.load(saved, pasteAt);
                check(error == null, "loaded the saved house as a hologram");
            }
            case 300 -> {
                snapshot(mc, h, before);
                h.pasteAir.setValue(false);
                h.paste();
            }
            case 400 -> {
                snapshot(mc, h, after);
                log("the paste changed {} blocks", differences(mc, before) );
                check(differences(mc, before) > 100, "the paste went in");
                h.undo();
            }
            case 520 -> {
                check(differences(mc, before) == 0, "undo: every block as before the paste (" + differences(mc, before) + " different)");
                check(h.redoable() == 1, "one redo available");
                h.redo();
            }
            case 640 -> {
                check(differences(mc, after) == 0, "redo: every block as after the paste (" + differences(mc, after) + " different)");
                check(h.undoable() >= 1, "the redo can be undone");
                h.undo();
            }
            case 760 -> check(differences(mc, before) == 0, "undo after redo: every block as before (" + differences(mc, before) + " different)");

            // -- Refill -------------------------------------------------------------------------------
            case 780 -> {
                h.clear();
                refillAt = new BlockPos(4080, y, 4000);
                chest = new BlockPos(4084, y, 4003);
                c.sendCommand("tp @s 4081.5 " + y + " 4004.5");
                int x = refillAt.getX(), z = refillAt.getZ();
                c.sendCommand(fill(x - 2, y, z - 2, x + 6, y + 4, z + 7, "air"));
                c.sendCommand(fill(x, y, z, x + 1, y, z + 2, "stone"));
                c.sendCommand(fill(x + 2, y, z, x + 2, y, z + 2, "oak_planks"));
            }
            case 800 -> {
                WorldSaver.setCorner(1, refillAt);
                WorldSaver.setCorner(2, refillAt.offset(2, 0, 2));
                WorldSaver.save("selftest-refill");
            }
            case 830 -> {
                refillFile = WorldSaver.lastSaved();
                check(refillFile != null && refillFile.getFileName().toString().startsWith("selftest-refill"), "saved the small build");
                WorldSaver.clearSelection();
                int x = refillAt.getX(), z = refillAt.getZ();
                c.sendCommand(fill(x, y, z, x + 2, y, z + 2, "air"));
                c.sendCommand("clear @s");
                c.sendCommand("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ()
                    + " chest{Items:[{Slot:0b,id:\"minecraft:stone\",count:64},{Slot:1b,id:\"minecraft:dirt\",count:64}]}");
                c.sendCommand("item replace entity @s inventory.5 with oak_planks 20");
                // Stand on a pillar beside it, looking down into the build as a builder would.
                c.sendCommand(fill(x + 1, y, z + 3, x + 1, y + 1, z + 3, "cobblestone"));
                c.sendCommand("tp @s " + (x + 1.5) + " " + (y + 2) + " " + (z + 3.5));
            }
            case 850 -> {
                h.load(refillFile, refillAt);
                // Opened once by hand, so it is remembered.
                ContainerMemory.expect(chest);
                var hit = new BlockHitResult(Vec3.atCenterOf(chest).add(0, 0.4, 0), Direction.UP, chest, false);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            }
            case 865 -> {
                var near = ContainerMemory.near(mc, 10);
                check(!near.isEmpty() && near.get(0).count(net.minecraft.world.item.Items.STONE) == 64, "the chest is remembered with 64 stone");
                mc.player.closeContainer();
            }
            case 875 -> {
                var m = h.materials();
                m.forEach(x -> log("  material {}: to place {}, carried {}, in chests {}, short {}", x.item(), x.stillToPlace(), x.carried(), x.inChests(), x.toFind()));
                h.antiCheatSafe.setValue(true);
                h.refill.setValue(true);
                h.printerMode.setValue(Hologram.PrintMode.valueOf(System.getProperty("inky.testPrinterMode", "NORMAL")));
                h.printer.setValue(true);
            }
            case 1300 -> {
                h.printer.setValue(false);
                int right = 0;
                for (BlockPos p : BlockPos.betweenClosed(refillAt, refillAt.offset(2, 0, 2))) {
                    if (h.placement().stateAt(p) == mc.level.getBlockState(p)) right++;
                    else log("  missing at {}: want {} have {}", p.toShortString(), h.placement().stateAt(p), mc.level.getBlockState(p));
                }
                log("printer: tried {} no item {} no click {} gave up {} placed {}", h.debugTried, h.debugNoItem, h.debugNoClick, h.debugGaveUp, h.debugPlaced);
                var r = h.refiller();
                log("refill: {} swaps from the inventory, {} chest opens, {} items taken", r.debugSwaps, r.debugOpened, r.debugTaken);
                check(r.debugSwaps > 0, "planks moved from the inventory to the hotbar");
                check(r.debugOpened > 0 && r.debugTaken >= 6, "stone taken from the chest");
                check(right == 9, "the printer finished the build with refills (" + right + "/9)");
                shot(mc, "the refilled build");
            }
            case 1320 -> {
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static String fill(int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        return "fill " + x0 + " " + y0 + " " + z0 + " " + x1 + " " + y1 + " " + z1 + " " + block;
    }

    private static void snapshot(Minecraft mc, Hologram h, Map<Long, BlockState> into) {
        into.clear();
        var p = h.placement();
        for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) into.put(pos.asLong(), mc.level.getBlockState(pos));
    }

    private static int differences(Minecraft mc, Map<Long, BlockState> with) {
        int n = 0;
        for (var e : with.entrySet()) if (mc.level.getBlockState(BlockPos.of(e.getKey())) != e.getValue()) n++;
        return n;
    }
}
