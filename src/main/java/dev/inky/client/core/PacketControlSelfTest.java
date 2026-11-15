package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.PacketControl;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Development aid, off unless launched with {@code -Dinky.testPackets=true} onto a server as an
 * operator (a real server: single player skips the checks this is about). Builds a strip to run
 * along and puts PacketControl through its paces, asking the server each time where it has you
 * ({@code /data get entity @s Pos}):
 * <ol>
 *   <li>a 6 second hold while sprinting, let go at the Release Rate: no correction, same place;</li>
 *   <li>the same let go in one burst, which the server throws back;</li>
 *   <li>a hold thrown away: back where it began;</li>
 *   <li>a delay both ways;</li>
 *   <li>a hold of everything coming in;</li>
 *   <li>Start On Ground, switched on in mid-air;</li>
 *   <li>one listed packet dropped and nothing else;</li>
 *   <li>a 35 second hold, which outlasts two keep-alives.</li>
 * </ol>
 * Logs with {@code [pctest]} and closes the game.
 */
public final class PacketControlSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPackets");
    private static final Pattern POS = Pattern.compile("\\[(-?[\\d.]+)d, (-?[\\d.]+)d, (-?[\\d.]+)d]");

    private static int ticks;
    private static boolean walking, listening;
    private static volatile Vec3 serverSays;
    private static int correctionsBefore, drainTicks;
    private static Vec3 before;

    private PacketControlSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (!listening) {
            listening = true;
            net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
                Matcher m = POS.matcher(message.getString());
                if (m.find()) serverSays = new Vec3(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)));
            });
            mc.options.pauseOnLostFocus = false;
        }
        PacketControl pc = PacketControl.INSTANCE;
        if (walking) {
            if (mc.gui.screen() != null) mc.gui.setScreen(null);
            mc.player.setYRot(0);
            mc.player.setXRot(0);
            mc.options.keyUp.setDown(true);
            mc.options.keySprint.setDown(true);
        }
        if (pc.draining()) drainTicks++;
        switch (++ticks) {
            case 40 -> {
                InkyClient.LOG.info("[pctest] on {}, brand {}", mc.hasSingleplayerServer() ? "singleplayer (checks are skipped there)" : "a server",
                    mc.getConnection().serverBrand());
                cmd(mc, "gamemode survival @s");
            }
            case 60 -> {
                cmd(mc, "fill -2 119 -2 2 119 120 minecraft:stone");
                cmd(mc, "fill -2 120 -2 2 123 120 minecraft:air");
            }

            // 1. Hold while sprinting for 6 seconds, let go at the Release Rate.
            case 80 -> home(mc);
            case 120 -> { defaults(pc); pc.releaseRate.setValue(20); begin(mc, pc); }
            case 240 -> { stop(mc); InkyClient.LOG.info("[pctest] 1 held {} out over 6 s, ran to {}", pc.heldOut(), at(mc.player.position())); pc.disable(); }
            case 300 -> ask(mc);
            case 320 -> report(mc, pc, "1 paced release (expected: no correction, server where you are)");

            // 2. The same, let go in one burst.
            case 330 -> home(mc);
            case 370 -> { defaults(pc); pc.releaseRate.setValue(0); begin(mc, pc); }
            case 490 -> { stop(mc); InkyClient.LOG.info("[pctest] 2 held {} out over 6 s, ran to {}", pc.heldOut(), at(mc.player.position())); pc.disable(); }
            case 530 -> ask(mc);
            case 550 -> report(mc, pc, "2 burst release (expected: the server throws it back, so a correction and a shorter run)");

            // 3. A hold thrown away.
            case 560 -> home(mc);
            case 600 -> { defaults(pc); begin(mc, pc); }
            case 640 -> { stop(mc); InkyClient.LOG.info("[pctest] 3 ran to {} then cancelled", at(mc.player.position())); pc.cancel(); }
            case 670 -> ask(mc);
            case 690 -> report(mc, pc, "3 discard (expected: back at 0.5 120 0.5, no correction)");

            // 4. Delay, both ways.
            case 700 -> home(mc);
            case 740 -> {
                defaults(pc);
                pc.action.setValue(PacketControl.Action.DELAY);
                pc.delay.setValue(500);
                pc.inEntities.setValue(true);
                pc.inOther.setValue(true);
                begin(mc, pc);
            }
            case 800 -> { stop(mc); InkyClient.LOG.info("[pctest] 4 delaying 500 ms: {} out and {} in waiting, at {}", pc.heldOut(), pc.heldIn(), at(mc.player.position())); }
            case 830 -> pc.disable();
            case 850 -> ask(mc);
            case 870 -> report(mc, pc, "4 delay both ways (expected: no correction, nothing left waiting)");

            // 5. Everything coming in, held for 2 seconds.
            case 880 -> {
                defaults(pc);
                for (var s : java.util.List.of(pc.outMovement, pc.outActions, pc.outInventory, pc.outOther)) s.setValue(false);
                for (var s : java.util.List.of(pc.inEntities, pc.inKnockback, pc.inCorrections, pc.inOther)) s.setValue(true);
                pc.enable();
            }
            case 920 -> { InkyClient.LOG.info("[pctest] 5 holding incoming: {} in waiting, {} out (expected some in, 0 out)", pc.heldIn(), pc.heldOut()); pc.disable(); }
            case 940 -> InkyClient.LOG.info("[pctest] 5 let go: {} in waiting (expected 0), still connected {}", pc.heldIn(), mc.getConnection() != null);

            // 6. Start On Ground, switched on in mid-air.
            case 950 -> home(mc);
            case 990 -> { defaults(pc); mc.player.jumpFromGround(); }
            case 993 -> { pc.enable(); InkyClient.LOG.info("[pctest] 6 on in mid-air (on ground {}): {} (expected: waiting)", mc.player.onGround(), pc.status()); }
            case 1020 -> { InkyClient.LOG.info("[pctest] 6 after landing: {} (expected: holding, some waiting)", pc.status()); pc.disable(); }

            // 7. One listed packet dropped, and nothing else touched.
            case 1040 -> {
                defaults(pc);
                pc.onlyListed.setValue(true);
                pc.clearListed();
                PacketControl.allPackets().stream().filter(t -> PacketControl.key(t).equals("out:swing")).forEach(pc::addListed);
                pc.action.setValue(PacketControl.Action.DROP);
                pc.enable();
            }
            case 1045 -> mc.player.swing(InteractionHand.MAIN_HAND);
            case 1060 -> {
                InkyClient.LOG.info("[pctest] 7 listed {}: dropped {} (expected 1), {} out waiting (expected 0)", pc.listed(), pc.droppedCount(), pc.heldOut());
                pc.disable();
                pc.clearListed();
            }

            // 8. A hold that outlasts two keep-alives.
            case 1080 -> { defaults(pc); correctionsBefore = PacketControl.serverCorrections; before = mc.player.position(); drainTicks = 0; pc.enable(); }
            case 1780 -> { InkyClient.LOG.info("[pctest] 8 after 35 s: {} out waiting, still connected {}", pc.heldOut(), mc.getConnection() != null); pc.disable(); }
            case 1840 -> ask(mc);
            case 1860 -> report(mc, pc, "8 long hold (expected: still connected, no correction)");

            case 1880 -> {
                InkyClient.LOG.info("[pctest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    /** The settings as they come, whatever the last test or the saved config left. */
    private static void defaults(PacketControl pc) {
        pc.action.setValue(PacketControl.Action.HOLD);
        pc.holdTime.setValue(0f);
        pc.pulse.setValue(false);
        pc.onRelease.setValue(PacketControl.OnRelease.SEND);
        pc.releaseRate.setValue(20);
        pc.startOnGround.setValue(true);
        pc.onlyListed.setValue(false);
        pc.keepAlive.setValue(true);
        for (var s : java.util.List.of(pc.outMovement, pc.outActions, pc.outInventory, pc.outOther)) s.setValue(true);
        for (var s : java.util.List.of(pc.inEntities, pc.inKnockback, pc.inCorrections, pc.inOther)) s.setValue(false);
    }

    private static void home(Minecraft mc) {
        cmd(mc, "tp @s 0.5 120 0.5 0 0");
    }

    private static void begin(Minecraft mc, PacketControl pc) {
        correctionsBefore = PacketControl.serverCorrections;
        before = mc.player.position();
        drainTicks = 0;
        pc.enable();
        walking = true;
    }

    private static void stop(Minecraft mc) {
        walking = false;
        mc.options.keyUp.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    private static void ask(Minecraft mc) {
        serverSays = null;
        cmd(mc, "data get entity @s Pos");
    }

    private static void report(Minecraft mc, PacketControl pc, String what) {
        Vec3 client = mc.player.position(), server = serverSays;
        InkyClient.LOG.info("[pctest] {}: began {}, you are at {}, server has you at {}, corrections {}, took {} ticks to let go, left waiting {} out {} in",
            what, at(before), at(client), server == null ? "(no answer)" : at(server),
            PacketControl.serverCorrections - correctionsBefore, drainTicks, pc.heldOut(), pc.heldIn());
    }

    private static String at(Vec3 v) {
        return String.format(Locale.ROOT, "%.2f %.2f %.2f", v.x, v.y, v.z);
    }

    private static void cmd(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }
}
