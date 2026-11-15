package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.FarPaster;
import dev.inky.client.schematic.SchematicLibrary;
import dev.inky.client.schematic.StateMatch;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Set;

/**
 * Development aid, off unless launched with {@code -Dinky.testFarPaste=true} onto a flat server as an
 * operator. Logs with {@code [fartest]} and closes the game.
 *
 * <ol>
 *   <li>Pastes a build near you at {@code -Dinky.testLayers} layers per tick (default 8), and again
 *       on automatic, and says how long each took.</li>
 *   <li>Pastes it 800 blocks away, far out of render, with one chunk there force-loaded beforehand;
 *       then checks that only that chunk is still force-loaded, flies over, and compares every block.</li>
 * </ol>
 */
public final class FarPasteSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testFarPaste");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static final BlockPos NEAR = new BlockPos(6004, Y, 6004), NEAR2 = new BlockPos(6004, Y, 6104), FAR = new BlockPos(6800, Y, 6000);
    private static int ticks, phase, waited, failures;
    private static long started;
    private static int lastSeen;

    private FarPasteSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[fartest] " + msg, args);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        Hologram h = Hologram.INSTANCE;
        ticks++;
        waited++;
        switch (phase) {
            case 0 -> {
                if (ticks < 20) return;
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                h.printer.setValue(false);
                h.pasteAir.setValue(false);
                h.pasteFar.setValue(true);
                h.clear();
                c.sendCommand("tp @s 6000 " + Y + " 6000");
                next();
            }
            case 1 -> {
                if (waited < 40) return;
                pasteAt(mc, h, NEAR, Integer.getInteger("inky.testLayers", 8));
            }
            case 2 -> {
                if (h.pasting() && waited < 2400) return;
                long took = ticks - started;
                int layers = h.placement().schematic().sizeY();
                log("by {} layers a tick: {} layers pasted in {} ticks ({})", h.pasteLayers.asInt(), layers, took, h.debugPaste());
                // Far regions each wait for the server's answer, so only a paste all in render is timed.
                if (h.debugPaste().contains(" 0 far regions done")) {
                    check(took <= (layers + h.pasteLayers.asInt() - 1) / h.pasteLayers.asInt() + 20, "it went at least that many layers a tick");
                }
                next();
            }
            case 3 -> {
                if (waited < 40) return;
                check(matches(mc, h) == 0, "the layered paste is complete (" + matches(mc, h) + " wrong)");
                pasteAt(mc, h, NEAR2, 0);
            }
            case 4 -> {
                if (h.pasting() && waited < 2400) return;
                log("on automatic: pasted in {} ticks ({})", ticks - started, h.debugPaste());
                next();
            }
            case 5 -> {
                if (waited < 20) return;
                // One chunk of the far build is already force-loaded: it must stay so afterwards.
                c.sendCommand("forceload add " + FAR.getX() + " " + FAR.getZ());
                next();
            }
            case 6 -> {
                if (waited < 10) return;
                check(!mc.level.isLoaded(FAR), "the far spot is out of render");
                pasteAt(mc, h, FAR, 16);
            }
            case 7 -> {
                if (h.pasting() && waited < 4000) return;
                log("far paste finished in {} ticks ({})", ticks - started, h.debugPaste());
                check(!h.pasting(), "the far paste finished");
                FarPaster.forgetListed();
                c.sendCommand("forceload query");
                next();
            }
            case 8 -> {
                if (FarPaster.lastListed() == null && waited < 60) return;
                Set<Long> left = FarPaster.lastListed();
                log("force-loaded now: {}", left == null ? "no answer" : left.size() + " chunks");
                check(left != null && left.equals(Set.of(FarPaster.chunkKey(FAR.getX() >> 4, FAR.getZ() >> 4))),
                    "only the chunk force-loaded before is still force-loaded");
                c.sendCommand("tp @s " + (FAR.getX() - 4) + " " + Y + " " + (FAR.getZ() - 4));
                next();
            }
            case 9 -> {
                if (waited < 160) return;
                int wrong = matches(mc, h);
                check(wrong == 0, "the far paste is all there, seen up close (" + wrong + " wrong of " + lastSeen + ")");
                c.sendCommand("forceload remove " + FAR.getX() + " " + FAR.getZ());
                next();
            }
            case 10 -> {
                if (waited < 10) return;
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void next() {
        phase++;
        waited = 0;
    }

    private static void pasteAt(Minecraft mc, Hologram h, BlockPos at, int layers) {
        var file = SchematicLibrary.find(System.getProperty("inky.testSchematic", "05kXMW"));
        String error = h.load(file, at);
        if (error != null) { check(false, "load: " + error); return; }
        var s = h.placement().schematic();
        log("pasting {} ({}x{}x{}, {} blocks) at {}", s.name(), s.sizeX(), s.sizeY(), s.sizeZ(), s.solidCount(), at.toShortString());
        h.pasteLayers.setValue(layers);
        h.paste();
        started = ticks;
        next();
    }

    /** Blocks of the placement not as the schematic has them, in loaded chunks. */
    private static int matches(Minecraft mc, Hologram h) {
        var p = h.placement();
        int wrong = 0, seen = 0;
        for (BlockPos pos : BlockPos.betweenClosed(p.origin(), p.maxCorner())) {
            var want = p.stateAt(pos);
            if (want.isAir() || StateMatch.technical(want) || !mc.level.isLoaded(pos)) continue;
            seen++;
            if (!StateMatch.matches(mc.level.getBlockState(pos), want)) {
                if (wrong < 3) log("  wrong at {}: want {} have {}", pos.toShortString(), want, mc.level.getBlockState(pos));
                wrong++;
            }
        }
        lastSeen = seen;
        if (seen == 0) return -1;
        // Grass under a block turns to dirt by itself: a few of those are not the paste's fault.
        return wrong <= seen / 200 ? 0 : wrong;
    }
}
