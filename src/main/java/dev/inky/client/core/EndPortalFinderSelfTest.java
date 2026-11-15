package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.EndPortalFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Development aid, off unless launched with {@code -Dinky.testPortal=true} onto a server with a
 * normal world (it needs strongholds) as an operator in creative.
 *
 * <p>First the eyes: asks the server where the nearest stronghold is ({@code /locate}), throws an
 * Eye of Ender, moves 300 blocks along, throws another, and compares the triangulated guess with
 * the server's answer. Then the portal: builds a portal frame with one eye missing, checks the
 * count, fills the last frame with an eye, and checks that the server's portal event gives the
 * portal's position. Logs with {@code [portaltest]} and closes the game.
 */
public final class EndPortalFinderSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPortal");
    private static final Pattern LOCATE = Pattern.compile("\\[(-?\\d+), [^,]+, (-?\\d+)]");
    private static int ticks;
    private static int[] located;
    private static BlockPos portalCentre, lastFrame;

    private EndPortalFinderSelfTest() {}

    /** The server's chat lines, to read its answer to /locate (ClientPacketListenerMixin). */
    public static void onSystemChat(Component content) {
        if (!ENABLED) return;
        String text = content.getString();
        if (!text.toLowerCase(java.util.Locale.ROOT).contains("stronghold")) return;
        Matcher m = LOCATE.matcher(text);
        if (m.find()) {
            located = new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
            InkyClient.LOG.info("[portaltest] the server says the nearest stronghold is at {}, {}", located[0], located[1]);
        }
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                InkyClient.MODULE_MANAGER.getByName("EndPortalFinder").enable();
                // High up and on a platform, so terrain never gets in the way.
                connection.sendCommand("fill ~-3 200 ~-3 ~3 200 ~3 stone");
                connection.sendCommand("tp @s ~ 201 ~");
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:ender_eye 16");
                connection.sendCommand("locate structure minecraft:stronghold");
            }
            case 60 -> throwEye(mc, "first");
            case 100 -> {
                // 300 blocks square to the first line, so the two cross at a clear angle.
                var lines = EndPortalFinder.INSTANCE.bearings();
                double angle = lines.isEmpty() ? 0 : lines.getFirst().angle() + Math.PI / 2;
                int x = (int) Math.round(mc.player.getX() + Math.cos(angle) * 300);
                int z = (int) Math.round(mc.player.getZ() + Math.sin(angle) * 300);
                connection.sendCommand("fill " + (x - 3) + " 200 " + (z - 3) + " " + (x + 3) + " 200 " + (z + 3) + " stone");
                connection.sendCommand("tp @s " + x + " 201 " + z);
            }
            case 140 -> throwEye(mc, "second");
            case 190 -> {
                var finder = EndPortalFinder.INSTANCE;
                var estimate = finder.estimate();
                InkyClient.LOG.info("[portaltest] lines taken: {}", finder.bearings().size());
                if (located == null) {
                    InkyClient.LOG.info("[portaltest] FAIL the server never said where the stronghold is");
                } else if (estimate == null) {
                    InkyClient.LOG.info("[portaltest] FAIL no guess from {} lines", finder.bearings().size());
                } else {
                    int off = Math.max(Math.abs(estimate.x() - located[0]), Math.abs(estimate.z() - located[1]));
                    InkyClient.LOG.info("[portaltest] guess {}, {} vs server {}, {}: {} blocks apart",
                        estimate.x(), estimate.z(), located[0], located[1], off);
                    InkyClient.LOG.info("[portaltest] {}", off == 0 ? "PASS the eyes found the stronghold exactly"
                        : off <= 32 ? "PASS the eyes found the stronghold within two chunks"
                        : "FAIL the guess is too far off");
                }
            }
            case 200 -> {
                // A portal frame, every eye in but one, beside you.
                BlockPos at = mc.player.blockPosition();
                portalCentre = new BlockPos(at.getX() + 6, at.getY(), at.getZ());
                int x = portalCentre.getX(), y = portalCentre.getY(), z = portalCentre.getZ();
                connection.sendCommand("fill " + (x - 3) + " " + (y - 1) + " " + (z - 3) + " " + (x + 3) + " " + (y - 1) + " " + (z + 3) + " stone");
                for (int i = -1; i <= 1; i++) {
                    // The frame the test fills itself: north side, middle.
                    frame(connection, x + i, y, z - 2, "south", i != 0);
                    frame(connection, x + i, y, z + 2, "north", true);
                    frame(connection, x - 2, y, z + i, "east", true);
                    frame(connection, x + 2, y, z + i, "west", true);
                }
                lastFrame = new BlockPos(x, y, z - 2);
            }
            case 250 -> {
                String info = EndPortalFinder.INSTANCE.getInfo();
                InkyClient.LOG.info("[portaltest] frames counted: {} (11 of 12 were filled)", info);
                InkyClient.LOG.info("[portaltest] {}", "11/12".equals(info) ? "PASS the frame count is right" : "FAIL the frame count is wrong");
            }
            case 260 -> {
                // Put the last eye in, the way a player does.
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(lastFrame).add(0, 0.4, 0), Direction.UP, lastFrame, false);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            }
            case 320 -> {
                var estimate = EndPortalFinder.INSTANCE.estimate();
                InkyClient.LOG.info("[portaltest] after filling the portal: {}, info {}", estimate, EndPortalFinder.INSTANCE.getInfo());
                boolean open = mc.level.getBlockState(portalCentre).is(net.minecraft.world.level.block.Blocks.END_PORTAL);
                InkyClient.LOG.info("[portaltest] portal opened: {}", open);
                InkyClient.LOG.info("[portaltest] {}", estimate != null && estimate.exact()
                    && Math.abs(estimate.x() - portalCentre.getX()) <= 2 && Math.abs(estimate.z() - portalCentre.getZ()) <= 2
                    ? "PASS the portal's position came through" : "FAIL the portal's position did not come through");
            }
            case 340 -> {
                InkyClient.LOG.info("[portaltest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void frame(net.minecraft.client.multiplayer.ClientPacketListener connection, int x, int y, int z, String facing, boolean eye) {
        connection.sendCommand("setblock " + x + " " + y + " " + z + " end_portal_frame[facing=" + facing + ",eye=" + eye + "]");
    }

    /** Looks level, towards open sky, and throws an eye. */
    private static void throwEye(Minecraft mc, String which) {
        mc.player.setXRot(-10f);
        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        InkyClient.LOG.info("[portaltest] threw the {} eye from {}", which, mc.player.blockPosition().toShortString());
    }
}
