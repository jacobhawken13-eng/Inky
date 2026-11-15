package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.ClearPlanner;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.schematic.StateMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * Development aid, off unless launched with {@code -Dinky.testClear=true} onto a flat server as an
 * operator: grows trees and puts grass, flowers, snow, a stone pillar and water in a hologram's box,
 * pastes with Clear First on Plants, and checks the plants went, the rest stayed, the build is all
 * there, and an undo brings the trees back. Logs with {@code [cleartest]}.
 */
public final class ClearSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testClear");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static final BlockPos AT = new BlockPos(11002, Y, 11002);
    private static int ticks, failures;
    private static final Map<Long, BlockState> before = new HashMap<>();

    private ClearSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[cleartest] " + msg, args);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    private static boolean plant(BlockState s) {
        for (var f : ClearPlanner.NATURE) if (f.test().test(s)) return true;
        return false;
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
                c.sendCommand("tp @s 11000 " + (Y + 14) + " 10994 facing 11009 " + Y + " 11009");
            }
            case 40 -> {
                c.sendCommand("fill 10995 " + Y + " 10995 11025 " + (Y + 25) + " 11025 air");
                c.sendCommand("fill 10995 " + (Y - 1) + " 10995 11025 " + (Y - 1) + " 11025 grass_block");
            }
            case 45 -> {
                // Nature in the box: trees, grass, flowers, snow; and what must stay: stone and water.
                c.sendCommand("place feature minecraft:oak 11005 " + Y + " 11005");
                c.sendCommand("place feature minecraft:birch 11012 " + Y + " 11012");
                c.sendCommand("place feature minecraft:oak 11004 " + Y + " 11013");
                c.sendCommand("fill 11002 " + Y + " 11002 11016 " + Y + " 11003 short_grass replace air");
                c.sendCommand("fill 11010 " + Y + " 11004 11016 " + Y + " 11006 poppy replace air");
                c.sendCommand("fill 11002 " + Y + " 11015 11009 " + Y + " 11016 snow replace air");
                c.sendCommand("fill 11015 " + Y + " 11015 11015 " + (Y + 4) + " 11015 stone");
                c.sendCommand("fill 11002 " + (Y + 6) + " 11016 11003 " + (Y + 6) + " 11016 water");
            }
            case 70 -> {
                check(h.load(SchematicLibrary.find("azure-fountain"), AT) == null, "loaded");
                var p = h.placement();
                int plants = 0;
                for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) {
                    BlockState s = mc.level.getBlockState(pos);
                    before.put(pos.asLong(), s);
                    if (plant(s)) plants++;
                }
                log("in the box before: {} plant and tree blocks", plants);
                check(plants > 30, "there are trees and plants to clear");
                h.clearFirst.setValue(Hologram.ClearFirst.PLANTS);
                h.pasteAir.setValue(false);
                h.pasteLayers.setValue(0);
                h.maxCommandsPerSecond.setValue(0);
                h.opRate.setValue(100);
                h.paste();
            }
            case 170 -> {
                var p = h.placement();
                int plantsLeft = 0, stoneKept = 0, waterKept = 0, wrong = 0;
                for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) {
                    BlockState want = p.stateAt(pos), now = mc.level.getBlockState(pos), was = before.get(pos.asLong());
                    if (!want.isAir() && !StateMatch.technical(want)) {
                        if (!StateMatch.matches(now, want)) wrong++;
                        continue;
                    }
                    if (plant(now)) {
                        plantsLeft++;
                        if (plantsLeft <= 3) log("  still there at {}: {}", pos.toShortString(), now);
                    }
                    if (was.is(Blocks.STONE) && now.is(Blocks.STONE)) stoneKept++;
                    if (was.getFluidState().isSource() && now.getFluidState().isSource()) waterKept++;
                }
                log("after the paste: {} plants left, {} stone kept, {} water kept, {} of the build not right", plantsLeft, stoneKept, waterKept, wrong);
                check(plantsLeft == 0, "every tree and plant in the box is gone");
                check(stoneKept > 0 && waterKept > 0, "stone and water stayed");
                check(wrong == 0, "the build is all there");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    m -> log("screenshot after the paste: {}", m.getString()));
                h.undo();
            }
            case 260 -> {
                int differ = 0;
                for (var e : before.entrySet()) {
                    BlockState now = mc.level.getBlockState(BlockPos.of(e.getKey()));
                    // Water the test put there flows by itself afterwards: not the paste's doing.
                    if (now != e.getValue() && now.getFluidState().isEmpty() && e.getValue().getFluidState().isEmpty()) {
                        if (differ < 3) log("  differs at {}: was {} now {}", BlockPos.of(e.getKey()).toShortString(), e.getValue(), now);
                        differ++;
                    }
                }
                check(differ == 0, "undo put the trees and plants back (" + differ + " different)");
            }
            case 270 -> {
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }
}
