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
 * Development aid, off unless launched with {@code -Dinky.testStop=true} onto a flat server as an
 * operator. At one command a tick: stops a paste part way, stops the undo of it part way, finishes
 * the undo, then redoes it all, checking the world at each step. Logs with {@code [stoptest]}.
 */
public final class StopSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testStop");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static final BlockPos AT = new BlockPos(8002, Y, 8002);
    private static int ticks, failures;
    private static final Map<Long, BlockState> before = new HashMap<>(), stopped = new HashMap<>(), check = new HashMap<>();

    private StopSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[stoptest] " + msg, args);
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
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                h.printer.setValue(false);
                h.clear();
                c.sendCommand("tp @s 8000 " + Y + " 8000");
            }
            case 40 -> {
                c.sendCommand("fill 8000 " + Y + " 8000 8030 " + (Y + 20) + " 8030 air");
                c.sendCommand("fill 8002 " + Y + " 8002 8022 " + Y + " 8022 stone");
                c.sendCommand("fill 8006 " + (Y + 1) + " 8004 8006 " + (Y + 6) + " 8016 glass");
            }
            case 60 -> {
                String error = h.load(SchematicLibrary.find("azure-fountain"), AT);
                check(error == null, "loaded");
                snapshot(mc, h, before);
                h.pasteAir.setValue(false);
                h.pasteLayers.setValue(0);
                h.opRate.setValue(1);
                h.paste();
            }
            case 130 -> {
                check(h.pasting(), "pasting, slowly");
                h.stopPaste();
                check(!h.pasting(), "the paste stopped");
            }
            case 150 -> snapshot(mc, h, stopped); // after the last commands' answers are in
            case 190 -> {
                int changedBy = diff(mc, before);
                check(changedBy > 0 && changedBy < 449, "part of it went in (" + changedBy + " blocks)");
                check(diff(mc, stopped) == 0, "nothing more went in after the stop");
                check(h.undoable() == 1, "it can be undone");
                h.undo();
            }
            case 199 -> {
                check(h.undoing(), "undoing, slowly");
                h.stopUndo();
                check(!h.undoing(), "the undo stopped");
            }
            case 235 -> snapshot(mc, h, check);
            case 265 -> {
                int left = diff(mc, before);
                check(left > 0 && left < 149 && diff(mc, check) == 0, "part undone (" + left + " still to undo), and nothing more after the stop");
                check(h.undoable() == 1 && h.redoable() == 1, "the rest can be undone and the part done can be redone (undo " + h.undoable() + ", redo " + h.redoable() + ")");
                h.opRate.setValue(100);
                h.undo();
            }
            case 330 -> {
                check(diff(mc, before) == 0, "undo again finished it: all as before the paste (" + diff(mc, before) + " different)");
                check(h.redoable() == 2, "two redos: the two parts of the undo (" + h.redoable() + ")");
                h.redo();
            }
            case 390 -> h.redo();
            case 450 -> {
                check(diff(mc, stopped) == 0, "both redos: all as when the paste was stopped (" + diff(mc, stopped) + " different)");
                h.undo(); // and leave it clean
            }
            case 520 -> {
                h.opRate.setValue(100);
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void snapshot(Minecraft mc, Hologram h, Map<Long, BlockState> into) {
        into.clear();
        var p = h.placement();
        for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) into.put(pos.asLong(), mc.level.getBlockState(pos));
    }

    private static int diff(Minecraft mc, Map<Long, BlockState> with) {
        int n = 0;
        for (var e : with.entrySet()) if (mc.level.getBlockState(BlockPos.of(e.getKey())) != e.getValue()) n++;
        return n;
    }
}
