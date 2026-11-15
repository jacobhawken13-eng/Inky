package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.schematic.StateMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * Development aid, off unless launched with {@code -Dinky.testRescan=true} onto a flat server as an
 * operator: pastes a build, takes 5 blocks away and swaps 3 for dirt, rescans, and checks it finds
 * exactly those; then puts one back and checks its mark goes. Logs with {@code [rescantest]}.
 */
public final class RescanSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testRescan");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static final BlockPos AT = new BlockPos(9002, Y, 9002);
    private static int ticks, failures;
    private static final List<BlockPos> removed = new ArrayList<>(), swapped = new ArrayList<>();

    private RescanSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[rescantest] " + msg, args);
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
                c.sendCommand("tp @s 9000 " + (Y + 12) + " 8994 facing 9010 " + Y + " 9010");
            }
            case 40 -> c.sendCommand("fill 9000 " + Y + " 9000 9030 " + (Y + 20) + " 9030 air");
            case 50 -> {
                h.load(SchematicLibrary.find("azure-fountain"), AT);
                h.opRate.setValue(100);
                h.pasteLayers.setValue(0);
                h.paste();
            }
            case 120 -> {
                // Take away five blocks and swap three for dirt, with commands, as if the world changed.
                var p = h.placement();
                for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) {
                    var want = p.stateAt(pos);
                    if (want.isAir() || StateMatch.placedWithOtherHalf(want) || !want.isCollisionShapeFullBlock(mc.level, pos)) continue;
                    if (removed.size() < 5) removed.add(pos.immutable());
                    else if (swapped.size() < 3 && want.getBlock() != Blocks.DIRT) swapped.add(pos.immutable());
                    else if (swapped.size() >= 3) break;
                }
                for (BlockPos pos : removed) c.sendCommand("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " air");
                for (BlockPos pos : swapped) c.sendCommand("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " dirt");
            }
            case 140 -> h.rescan();
            case 145 -> check(h.rescanning() || h.rescanResult() != null, "rescan started");
            case 170 -> {
                var r = h.rescanResult();
                check(!h.rescanning() && r != null, "rescan finished");
                if (r == null) return;
                log("found {} missing, {} wrong, {} not loaded; reasons {}", r.missing(), r.wrong(), r.notLoaded(), r.reasons());
                check(r.missing() == 5 && r.wrong() == 3 && r.notLoaded() == 0, "it found exactly the 5 taken away and the 3 swapped");
                check(h.missingMarks() == 8, "8 spots marked (" + h.missingMarks() + ")");
                check(r.reasons().stream().anyMatch(s -> s.contains(" is Dirt")) && r.reasons().stream().anyMatch(s -> s.contains(" is gone")),
                    "it says why: gone, and turned into dirt");
                mc.gui.setScreen(new dev.inky.client.ui.SchematicScreen());
            }
            case 185 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the menu: {}", m.getString()));
            case 190 -> {
                mc.gui.setScreen(null);
                // Put one back as it should be: its mark has to go.
                BlockPos fix = removed.get(0);
                c.sendCommand("setblock " + fix.getX() + " " + fix.getY() + " " + fix.getZ() + " "
                    + net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(h.placement().stateAt(fix)));
            }
            case 200 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the marks: {}", m.getString()));
            case 230 -> {
                check(h.missingMarks() == 7, "the fixed one is no longer marked (" + h.missingMarks() + " left)");
                mc.gui.setScreen(new dev.inky.client.ui.SchematicScreen());
            }
            case 240 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the menu before Fix: {}", m.getString()));
            case 242 -> { if (mc.gui.screen() instanceof dev.inky.client.ui.SchematicScreen sc) sc.debugTab(1); }
            case 244 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the materials tab before Fix: {}", m.getString()));
            case 246 -> h.fixMarked();
            case 330 -> {
                var r = h.rescanResult();
                check(!h.fixing() && !h.rescanning(), "the fix and its check are done");
                check(r != null && r.missing() == 0 && r.wrong() == 0, "after Fix, the rescan finds nothing wrong (" + (r == null ? "none" : r.missing() + " missing, " + r.wrong() + " wrong") + ")");
                check(h.missingMarks() == 0, "no marks left");
                for (BlockPos pos : swapped) check(StateMatch.matches(mc.level.getBlockState(pos), h.placement().stateAt(pos)), "the dirt at " + pos.toShortString() + " is back as it should be");
            }
            case 335 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the menu after Fix: {}", m.getString()));
            case 340 -> {
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }
}
