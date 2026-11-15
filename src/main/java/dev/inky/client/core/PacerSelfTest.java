package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.Hologram;
import dev.inky.client.schematic.CommandPacer;
import dev.inky.client.schematic.SchematicLibrary;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.core.BlockPos;

import java.nio.file.Files;

/**
 * Development aid, off unless launched with {@code -Dinky.testPacer=true} onto a Paper server (which
 * kicks at 500 packets a second) as an operator. Logs with {@code [pacertest]} and closes the game.
 *
 * <ol>
 *   <li>A big paste at 16 layers a tick, speed on automatic: it must finish without a kick.</li>
 *   <li>With {@code -Dinky.testPacerKick=true}: the same at 3000 commands a second, which gets kicked;
 *       the kick must leave a lower rate learned for the server.</li>
 * </ol>
 */
public final class PacerSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPacer");
    private static final boolean KICK = Boolean.getBoolean("inky.testPacerKick");
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static int ticks, phase, waited, failures;
    private static long started;
    private static boolean kicking;

    private PacerSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[pacertest] " + msg, args);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED) return;
        // After the kick there is no player: the disconnect screen is where this ends.
        if (kicking && mc.player == null && mc.gui.screen() instanceof DisconnectedScreen) {
            var file = FabricLoader.getInstance().getGameDir().resolve("inky-paste-rates.properties");
            try {
                String learned = Files.exists(file) ? Files.readString(file) : "(no file)";
                log("kicked; learned rates: {}", learned.replaceAll("(?m)^#.*\\R", "").trim());
                check(learned.contains("=400"), "the kick left 400 a second learned for this server");
                Files.deleteIfExists(file); // leave no learned rate behind from a test
                Hologram.INSTANCE.maxCommandsPerSecond.setValue(0);
                InkyClient.CONFIG.markDirty();
            } catch (Exception e) {
                check(false, "reading the learned rates: " + e);
            }
            log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
            log("done");
            mc.stop();
            kicking = false;
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        Hologram h = Hologram.INSTANCE;
        ticks++;
        waited++;
        switch (phase) {
            case 0 -> {
                if (ticks < 40) return;
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                h.printer.setValue(false);
                h.clear();
                h.maxCommandsPerSecond.setValue(0);
                h.pasteLayers.setValue(16);
                h.pasteFar.setValue(true);
                c.sendCommand("tp @s 10000 " + Y + " 10000");
                log("server brand {}", c.serverBrand());
                next();
            }
            case 1 -> {
                if (waited < 60) return;
                h.load(SchematicLibrary.find("Tn7-Iv"), new BlockPos(10004, Y, 10004));
                h.paste();
                started = ticks;
                next();
            }
            case 2 -> {
                if (ticks % 100 == 0) log("  {} ticks: {}% at {}/s ({}), {} queued", ticks - started, Math.round(h.pasteProgress() * 100),
                    CommandPacer.rate(), CommandPacer.why(), CommandPacer.queued());
                if (h.pasting() && waited < 20 * 120) return;
                double seconds = (ticks - started) / 20.0;
                log("paste done in {} s: {}", seconds, h.debugPaste());
                check(!h.pasting(), "the big paste finished without a kick, at " + CommandPacer.rate() + " a second (" + CommandPacer.why() + ")");
                check(CommandPacer.rate() == CommandPacer.LIMITED, "Paper was taken as limiting packets");
                if (!KICK) {
                    log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                    log("done");
                    mc.stop();
                    return;
                }
                next();
            }
            case 3 -> {
                if (waited < 40) return;
                // Too fast on purpose: Paper kicks, and the kick has to teach a lower rate.
                h.maxCommandsPerSecond.setValue(3000);
                h.load(SchematicLibrary.find("Tn7-Iv"), new BlockPos(10004, Y, 10204));
                h.paste();
                kicking = true;
                next();
            }
            case 4 -> {
                if (waited > 20 * 60) {
                    check(false, "no kick at 3000 a second");
                    h.maxCommandsPerSecond.setValue(0);
                    mc.stop();
                }
            }
            default -> { }
        }
    }

    private static void next() {
        phase++;
        waited = 0;
    }
}
