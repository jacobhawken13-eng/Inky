package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.BrandSpoof;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * Development aid, off unless launched with {@code -Dinky.testBrandSpoof=true} onto any server.
 * Acts as a server probing for Fabric: hands the client a {@code c:version} request, as the
 * detection plugins do, and records what the client tries to send back. With Hide Channels off
 * Fabric answers (the probe works); with it on nothing but vanilla packets may leave.
 * Logs with {@code [spooftest]} and closes the game.
 */
public final class BrandSpoofSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testBrandSpoof");
    private static int ticks, failures;
    private static final List<String> sent = new ArrayList<>(), dropped = new ArrayList<>();

    private BrandSpoofSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[spooftest] " + msg, args);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    static {
        // From the start, so the join itself (where servers probe) is recorded.
        if (ENABLED) {
            BrandSpoof.debugSent = id -> { synchronized (sent) { sent.add(id); } };
            BrandSpoof.debugDropped = id -> { synchronized (dropped) { dropped.add(id); } };
        }
    }

    private static boolean prepared;

    public static void tick(Minecraft mc) {
        if (!ENABLED) return;
        BrandSpoof b = BrandSpoof.INSTANCE;
        boolean hide = !Boolean.getBoolean("inky.testSpoofOff");
        if (!prepared) {
            // Before joining: BrandSpoof on, hiding channels or (the control run) not.
            prepared = true;
            if (!b.isEnabled()) b.enable();
            b.channels.setValue(hide);
            log("before joining: Hide Channels {}", hide ? "on" : "off");
        }
        if (mc.player == null || mc.getConnection() == null) return;
        if (++ticks != 60) return;
        synchronized (sent) {
            log("server brand {}; sent while joining and since: {}; held back: {}", mc.getConnection().serverBrand(), sent, dropped);
            if (hide) {
                check(sent.stream().allMatch(id -> id.startsWith("minecraft:") && !id.endsWith("register")), "nothing but vanilla packets went out");
                check(sent.stream().noneMatch(id -> id.startsWith("c:") || id.startsWith("fabric")), "no c:version, c:register or fabric: answer went out");
                // Without the register list a Fabric server takes the client for vanilla and does not
                // even probe; a plugin that probes anyway gets its answers held back like these.
            } else {
                check(sent.stream().anyMatch(id -> id.equals("c:register")), "control: without hiding, the channel list goes out, as in the detector's log");
            }
        }
        b.channels.setValue(true);
        log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
        log("done");
        mc.stop();
    }
}
