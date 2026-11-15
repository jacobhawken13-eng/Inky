package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.mixin.KeyMappingAccessor;
import dev.inky.client.module.modules.movement.ClickTP;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testClickTP=true} into a singleplayer
 * world or onto a server as an operator. Builds a platform 40 blocks away and 6 up, with a wall in
 * the way at head height, looks at the platform and middle clicks. The player must end up on the
 * platform, having gone over the wall, without damage. Logs with {@code [tptest]} and closes the game.
 */
public final class ClickTPSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testClickTP");
    private static int ticks;
    private static float healthBefore;

    private ClickTPSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        switch (++ticks) {
            case 40 -> {
                cmd(mc, "gamemode survival @s");
                cmd(mc, "fill -3 119 -3 3 119 3 minecraft:stone");            // where you start
                cmd(mc, "fill -10 120 -10 10 140 60 minecraft:air");
                cmd(mc, "fill -3 119 4 3 119 45 minecraft:air");
                cmd(mc, "fill -3 120 12 3 121 12 minecraft:stone");           // a wall in the way at head height
                cmd(mc, "fill -2 125 38 2 125 42 minecraft:stone");           // the platform, 6 up
                cmd(mc, "tp @s 0.5 120 0.5 0 0");
                cmd(mc, "effect give @s minecraft:instant_health 1 5 true");
            }
            case 80 -> {
                // Look at the middle of the platform's top.
                double dx = 0.5 - mc.player.getX(), dy = 126.0 - mc.player.getEyeY(), dz = 40.5 - mc.player.getZ();
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                mc.player.setYRot(yaw);
                mc.player.setXRot(pitch);
                InkyClient.MODULE_MANAGER.getByName("ClickTP").enable();
            }
            case 85 -> {
                healthBefore = mc.player.getHealth();
                InkyClient.LOG.info("[tptest] aiming at {}; on {}", ClickTP.INSTANCE.debugTarget(),
                    mc.hasSingleplayerServer() ? "singleplayer" : "a server");
                KeyMapping pick = mc.options.keyPickItem;
                KeyMapping.click(((KeyMappingAccessor) pick).inky$getKey());
            }
            case 160 -> {
                InkyClient.LOG.info(String.format(Locale.ROOT,
                    "[tptest] now at %.1f %.1f %.1f (expected on the platform: y 126.0, z 38 to 43), health %.0f -> %.0f, still travelling %s",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(), healthBefore, mc.player.getHealth(),
                    ClickTP.INSTANCE.travelling()));
                InkyClient.MODULE_MANAGER.getByName("ClickTP").disable();
            }
            case 200 -> {
                InkyClient.LOG.info("[tptest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    private static void cmd(Minecraft mc, String command) {
        var server = mc.getSingleplayerServer();
        if (server == null) {
            mc.getConnection().sendCommand(command);
            return;
        }
        server.execute(() -> server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withEntity(server.getPlayerList().getPlayer(mc.player.getUUID())), command));
    }
}
