package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.schematic.StateMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Development aid, off unless launched with {@code -Dinky.testHologram=true} (and
 * {@code -Dinky.testSchematic=<name>}) onto a server as an operator in creative.
 *
 * <p>Places the schematic beside you, takes a screenshot of the hologram, checks the materials
 * list, then gives you the blocks it needs and lets the Printer build what is within reach, and
 * checks every block it placed against the schematic: kind and facing. Logs with
 * {@code [holotest]} and closes the game.
 */
public final class HologramSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testHologram");
    private static int ticks;
    private static BlockPos corner;

    private HologramSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        Hologram h = Hologram.INSTANCE;
        switch (++ticks) {
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                // Fresh flat ground, well away from anything earlier tests built.
                BlockPos at = new BlockPos(2000, mc.player.getBlockY(), 2000);
                corner = at.offset(3, 0, -4);
                connection.sendCommand("tp @s " + at.getX() + " " + at.getY() + " " + at.getZ() + " -60 20");
                connection.sendCommand("time set noon");
            }
            case 30 -> {
                BlockPos at = new BlockPos(2000, mc.player.getBlockY(), 2000);
                connection.sendCommand("fill " + (at.getX() - 2) + " " + at.getY() + " " + (at.getZ() - 8) + " " + (at.getX() + 24) + " " + (at.getY() + 20) + " " + (at.getZ() + 20) + " air");
            }
            case 40 -> {
                String name = System.getProperty("inky.testSchematic", "05kXMW");
                var file = SchematicLibrary.find(name);
                InkyClient.LOG.info("[holotest] schematic file: {}", file);
                String error = file == null ? "not found" : h.load(file, corner);
                InkyClient.LOG.info("[holotest] {}", error == null ? "PASS loaded and placed at " + corner.toShortString() : "FAIL " + error);
                h.printer.setValue(false);
                h.easyPlace.setValue(true);
                if (Boolean.getBoolean("inky.testCentre") && h.placement() != null) {
                    // A big build centred on you, so all of it is in loaded chunks.
                    var pl = h.placement();
                    h.setPlacement(pl.movedTo(mc.player.blockPosition().offset(-pl.placedSizeX() / 2, 0, -pl.placedSizeZ() / 2)));
                }
            }
            case 70 -> {
                var p = h.placement();
                if (p == null || Boolean.getBoolean("inky.testCentre")) return;
                // A clear view of the whole build from a corner, above and back a little.
                BlockPos c = p.origin().offset(p.placedSizeX() / 2, p.schematic().sizeY() / 3, p.placedSizeZ() / 2);
                BlockPos eye = p.origin().offset(-5, p.schematic().sizeY() / 2 + 3, -5);
                connection.sendCommand("weather clear");
                connection.sendCommand("tp @s " + eye.getX() + " " + eye.getY() + " " + eye.getZ() + " facing " + c.getX() + " " + c.getY() + " " + c.getZ());
            }
            case 90 -> {
                var p = h.placement();
                if (p == null) return;
                InkyClient.LOG.info("[holotest] {}: {}x{}x{}, {} blocks, {} unknown", p.schematic().name(),
                    p.schematic().sizeX(), p.schematic().sizeY(), p.schematic().sizeZ(), p.schematic().solidCount(), p.schematic().unknownBlocks().size());
                var materials = h.materials();
                InkyClient.LOG.info("[holotest] materials: {} kinds; top: {}", materials.size(),
                    materials.stream().limit(6).map(m -> m.stillToPlace() + " " + BuiltInRegistries.ITEM.getKey(m.item()).getPath()).toList());
                InkyClient.LOG.info("[holotest] {}", materials.isEmpty() ? "FAIL no materials" : "PASS the materials list is filled");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    msg -> InkyClient.LOG.info("[holotest] screenshot: {}", msg.getString()));
            }
            case 100 -> {
                // Everything the build needs, into the hotbar, for the printer.
                var materials = h.materials();
                for (int i = 0; i < Math.min(9, materials.size()); i++) {
                    String id = BuiltInRegistries.ITEM.getKey(materials.get(i).item()).toString();
                    connection.sendCommand("item replace entity @s hotbar." + i + " with " + id + " 64");
                }
                h.printer.setValue(true);
                h.printerDelay.setValue(1);
                h.printerMode.setValue(Hologram.PrintMode.valueOf(System.getProperty("inky.testPrinterMode", "NORMAL")));
                InkyClient.LOG.info("[holotest] printer mode {}", h.printerMode.getValue());
            }
            case 680 -> {
                var p = h.placement();
                if (Boolean.getBoolean("inky.testCentre")) return;
                BlockPos c = p.origin().offset(p.placedSizeX() / 2, p.schematic().sizeY() / 3, p.placedSizeZ() / 2);
                BlockPos eye = p.origin().offset(-5, p.schematic().sizeY() / 2 + 3, -5);
                connection.sendCommand("tp @s " + eye.getX() + " " + eye.getY() + " " + eye.getZ() + " facing " + c.getX() + " " + c.getY() + " " + c.getZ());
            }
            case 699 -> InkyClient.LOG.info("[holotest] paste: {}", h.debugPaste());
            case 700 -> {
                h.printer.setValue(false);
                InkyClient.LOG.info("[holotest] printer: tried {}, no item {}, no click {}, gave up {}, placed {}",
                    h.debugTried, h.debugNoItem, h.debugNoClick, h.debugGaveUp, h.debugPlaced);
                checkPlaced(mc, h);
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    msg -> InkyClient.LOG.info("[holotest] screenshot after printing: {}", msg.getString()));
            }
            case 710 -> mc.gui.setScreen(new dev.inky.client.ui.SchematicScreen());
            case 730 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> InkyClient.LOG.info("[holotest] screenshot of the Schematics menu: {}", msg.getString()));
            case 740 -> {
                InkyClient.LOG.info("[holotest] progress now {}%", Math.round(h.progress() * 100));
                InkyClient.LOG.info("[holotest] done");
                mc.stop();
            }
            default -> {
                // Walk slowly along the build so the printer has more in reach.
                if (ticks > 110 && ticks < 670 && ticks % 40 == 0 && h.placement() != null && h.printerMode.getValue() != Hologram.PrintMode.OP) {
                    var p = h.placement();
                    int step = (ticks - 110) / 40;
                    int sx = Math.max(1, p.placedSizeX()), sz = Math.max(1, p.placedSizeZ());
                    // Around the outside of the build, a few blocks at a time, at ground level.
                    int around = (step * 3) % (2 * (sx + sz));
                    BlockPos stand = around < sx ? p.origin().offset(around, 0, -1)
                        : around < sx + sz ? p.origin().offset(sx, 0, around - sx)
                        : around < 2 * sx + sz ? p.origin().offset(2 * sx + sz - around, 0, sz)
                        : p.origin().offset(-1, 0, 2 * (sx + sz) - around);
                    connection.sendCommand("tp @s " + stand.getX() + " " + stand.getY() + " " + stand.getZ());
                }
            }
        }
    }

    /** Every block in the build that is not air in the world: is it what the schematic wants? */
    private static void checkPlaced(Minecraft mc, Hologram h) {
        var p = h.placement();
        int placed = 0, right = 0, wrongFacing = 0, wrongKind = 0;
        java.util.List<String> examples = new java.util.ArrayList<>();
        for (int y = 0; y < p.schematic().sizeY(); y++)
            for (int z = 0; z < p.schematic().sizeZ(); z++)
                for (int x = 0; x < p.schematic().sizeX(); x++) {
                    BlockPos w = p.toWorld(x, y, z);
                    BlockState there = mc.level.getBlockState(w), wanted = p.stateAt(w);
                    if (there.isAir() || wanted.isAir()) continue;
                    placed++;
                    if (StateMatch.matches(there, wanted)) right++;
                    else if (there.getBlock() == wanted.getBlock()) {
                        wrongFacing++;
                        if (examples.size() < 5) examples.add(w.toShortString() + " got " + there + " wanted " + wanted);
                    } else {
                        wrongKind++;
                        if (examples.size() < 8) examples.add(w.toShortString() + " got " + there.getBlock() + " wanted " + wanted.getBlock());
                    }
                }
        InkyClient.LOG.info("[holotest] printer placed {} blocks: {} right, {} same block but wrong way, {} other block", placed, right, wrongFacing, wrongKind);
        examples.forEach(e -> InkyClient.LOG.info("[holotest]   {}", e));
        InkyClient.LOG.info("[holotest] {}", placed > 0 && right == placed ? "PASS every placed block is exactly right"
            : placed == 0 ? "FAIL nothing was placed" : "CHECK some placed blocks differ");
    }
}
