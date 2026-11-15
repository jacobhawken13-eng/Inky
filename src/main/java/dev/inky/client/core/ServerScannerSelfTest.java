package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.misc.ServerScanner;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testScanner=true} onto a server. Turns
 * ServerScanner on, and as an operator gives you an item a plugin tagged, then logs what the scan
 * found ({@code [scantest]}) and closes the game. Run it as a player who is not an operator too:
 * then the server hides its plugin commands.
 */
public final class ServerScannerSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testScanner");
    private static int ticks;

    private ServerScannerSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        switch (++ticks) {
            case 20 -> {
                // Only works for an operator; a plain player's attempt is refused, as it should be.
                mc.getConnection().sendCommand("give @s minecraft:paper[minecraft:custom_data={PublicBukkitValues:{\"sometestplugin:marker\":1b}}]");
                InkyClient.MODULE_MANAGER.getByName("ServerScanner").enable();
            }
            case 320 -> {
                var scanner = ServerScanner.INSTANCE;
                InkyClient.LOG.info("[scantest] as {}: clues {}", mc.player.getName().getString(), scanner.debugClues());
                scanner.debugPlugins().forEach((name, sources) -> InkyClient.LOG.info("[scantest]   {} <- {}", name, sources));
            }
            case 340 -> {
                InkyClient.LOG.info("[scantest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
