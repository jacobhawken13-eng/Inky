package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.SchematicLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * Development aid, off unless launched with {@code -Dinky.testUndo=true} (and
 * {@code -Dinky.testSchematic=<name>}) onto a server as an operator.
 *
 * <p>Builds a patch of mixed blocks, remembers every block in the schematic's box, pastes the
 * schematic over it, undoes the paste, and compares every block with how it was. Logs with
 * {@code [undotest]} and closes the game.
 */
public final class UndoSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testUndo");
    private static int ticks;
    private static BlockPos corner;
    private static final Map<Long, BlockState> before = new HashMap<>();

    private UndoSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        Hologram h = Hologram.INSTANCE;
        switch (++ticks) {
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                BlockPos at = new BlockPos(3000, mc.player.getBlockY(), 3000);
                corner = at.offset(2, 0, 2);
                connection.sendCommand("tp @s " + at.getX() + " " + at.getY() + " " + at.getZ());
            }
            case 30 -> {
                // Mixed ground to paste over: a stone floor, a glass wall, wool pillars, and air.
                int x = corner.getX(), y = corner.getY(), z = corner.getZ();
                connection.sendCommand("fill " + x + " " + y + " " + z + " " + (x + 20) + " " + (y + 15) + " " + (z + 20) + " air");
                connection.sendCommand("fill " + x + " " + y + " " + z + " " + (x + 20) + " " + y + " " + (z + 20) + " stone");
                connection.sendCommand("fill " + (x + 3) + " " + (y + 1) + " " + (z + 1) + " " + (x + 3) + " " + (y + 5) + " " + (z + 15) + " glass");
                for (int i = 0; i < 6; i++) {
                    connection.sendCommand("fill " + (x + 5 + i * 2) + " " + (y + 1) + " " + (z + 4) + " " + (x + 5 + i * 2) + " " + (y + 3 + i) + " " + (z + 4)
                        + " " + (i % 2 == 0 ? "red_wool" : "oak_log[axis=x]"));
                }
            }
            case 60 -> {
                var file = SchematicLibrary.find(System.getProperty("inky.testSchematic", "plains_small_house_1"));
                String error = file == null ? "not found" : h.load(file, corner);
                InkyClient.LOG.info("[undotest] {}", error == null ? "loaded " + file.getFileName() + " at " + corner.toShortString() : "FAIL " + error);
            }
            case 70 -> {
                // Everything in the build's box, as it is before the paste.
                var p = h.placement();
                BlockPos max = p.maxCorner();
                for (BlockPos pos : BlockPos.betweenClosed(p.origin(), max)) before.put(pos.asLong(), mc.level.getBlockState(pos));
                InkyClient.LOG.info("[undotest] remembered {} blocks in the box", before.size());
                h.pasteAir.setValue(Boolean.getBoolean("inky.testUndoAir"));
                h.paste();
            }
            case 170 -> {
                var p = h.placement();
                int changed = 0;
                for (var e : before.entrySet()) if (mc.level.getBlockState(BlockPos.of(e.getKey())) != e.getValue()) changed++;
                InkyClient.LOG.info("[undotest] after the paste: {} blocks changed, {}% built; undo available: {}", changed,
                    Math.round(h.progress() * 100), h.undoable());
                h.undo();
            }
            case 300 -> {
                int same = 0, differ = 0;
                java.util.List<String> examples = new java.util.ArrayList<>();
                for (var e : before.entrySet()) {
                    BlockPos pos = BlockPos.of(e.getKey());
                    BlockState now = mc.level.getBlockState(pos);
                    if (now == e.getValue()) same++;
                    else {
                        differ++;
                        if (examples.size() < 5) examples.add(pos.toShortString() + " was " + e.getValue() + " now " + now);
                    }
                }
                InkyClient.LOG.info("[undotest] after the undo: {} blocks as they were, {} different", same, differ);
                examples.forEach(e -> InkyClient.LOG.info("[undotest]   {}", e));
                InkyClient.LOG.info("[undotest] {}", differ == 0 ? "PASS the undo put every block back" : "FAIL some blocks did not come back");
            }
            case 320 -> {
                InkyClient.LOG.info("[undotest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
