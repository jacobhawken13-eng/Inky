package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.core.FishingTracker;
import dev.inky.client.module.modules.hud.FishingHud;
import dev.inky.client.module.modules.player.TreasureFishing;
import dev.inky.client.module.modules.player.AutoFish;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testFishingServer=true} straight into a
 * local dedicated server (flat world, operator). Builds an open pond and a 1x1 hole, fishes in
 * each with an enchanted rod, and checks that FishingInfo's open-water test matches where
 * treasure is actually possible, that its odds follow the rod's Luck of the Sea, and that catches
 * are counted. Logs with {@code [fishingtest]} and closes the game.
 */
public final class ServerFishingTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testFishingServer");

    private static int ticks;
    private static BlockPos base;
    private static Object connection;
    private static boolean stopped;
    private static int caughtBefore;

    private ServerFishingTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[fishingtest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                InkyClient.LOG.info("[fishingtest] refusing to run in singleplayer");
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        var p = mc.player;
        FishingHud hud = FishingHud.INSTANCE;
        ++ticks;

        switch (ticks) {
            // Start from a fixed spot, so a world left over from an earlier run cannot drift it.
            case 60 -> {
                command(mc, "gamemode survival");
                command(mc, "tp @s 0.5 -60 0.5 -90 40");
            }
            case 100 -> {
                base = p.blockPosition();
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, "gamemode survival");
                command(mc, "difficulty peaceful");
                command(mc, "time set noon");
                command(mc, "clear");
                // An open pond to the east, and a 1x1 hole to the west with stone all around it.
                command(mc, f("fill %d %d %d %d %d %d minecraft:air", x + 3, y, z - 4, x + 11, y + 3, z + 4));
                command(mc, f("fill %d %d %d %d %d %d minecraft:water", x + 3, y - 3, z - 4, x + 11, y - 1, z + 4));
                command(mc, f("fill %d %d %d %d %d %d minecraft:stone", x - 11, y - 3, z - 4, x - 3, y + 2, z + 4));
                command(mc, f("fill %d %d %d %d %d %d minecraft:water", x - 7, y - 2, z, x - 7, y - 1, z));
                command(mc, f("setblock %d %d %d minecraft:air", x - 7, y, z));
                command(mc, "item replace entity @s hotbar.0 with minecraft:fishing_rod[enchantments={levels:{\"minecraft:luck_of_the_sea\":3,\"minecraft:lure\":3}}]");
                hud.enable();
                // Also watch for the second client the test launches, to check PlayerAlert.
                var alert = (dev.inky.client.module.modules.misc.PlayerAlert) InkyClient.MODULE_MANAGER.getByName("PlayerAlert");
                alert.radius.setValueRaw(64);
                alert.chat.setValue(true);
                alert.enable();
            }
            case 180 -> dev.inky.client.util.InventoryUtil.switchToSlot(0);
            case 220 -> {
                // Stand at the pond edge looking down at the water; AutoFish casts and reels.
                command(mc, f("tp @s %d.5 %d %d.5 -90 40", base.getX() + 2, base.getY(), base.getZ()));
                log(mc, "at the open pond holding " + p.getMainHandItem().getHoverName().getString()
                    + ", luck " + fmt(hud.luck()) + " (expected 3.00)");
                AutoFish.INSTANCE.enable();
            }
            case 300 -> {
                int[] w = hud.weights(Boolean.TRUE.equals(hud.openWater()));
                log(mc, "pond: bobber out " + (p.fishing != null) + ", open water " + hud.openWater()
                    + " (expected true), weights fish/junk/treasure " + w[0] + "/" + w[1] + "/" + w[2]
                    + " (expected 82/4/11)");
            }
            case 320 -> {
                // The same check on two known spots: the middle of the pond, and the 1x1 hole.
                BlockPos pond = new BlockPos(base.getX() + 7, base.getY() - 1, base.getZ());
                BlockPos hole = new BlockPos(base.getX() - 7, base.getY() - 1, base.getZ());
                int[] closed = hud.weights(false);
                log(mc, "open water at the pond middle " + hud.openWaterAt(pond) + " (expected true), at the 1x1 hole "
                    + hud.openWaterAt(hole) + " (expected false); closed-water weights fish/junk/treasure "
                    + closed[0] + "/" + closed[1] + "/" + closed[2] + " (expected 82/4/0)");
            }
            // The speed line: clear sky, then rain, then a roof over the bobber.
            case 340 -> {
                BlockPos pond = new BlockPos(base.getX() + 7, base.getY() - 1, base.getZ());
                log(mc, "speed clear sky " + fmt(hud.speedAt(pond)) + " (expected 1.00)");
                command(mc, "weather rain");
            }
            case 420 -> {
                BlockPos pond = new BlockPos(base.getX() + 7, base.getY() - 1, base.getZ());
                log(mc, "speed raining " + fmt(hud.speedAt(pond)) + " (expected 1.25)");
                command(mc, f("setblock %d %d %d minecraft:stone", base.getX() + 7, base.getY() + 4, base.getZ()));
            }
            case 480 -> {
                BlockPos pond = new BlockPos(base.getX() + 7, base.getY() - 1, base.getZ());
                log(mc, "speed with a roof " + fmt(hud.speedAt(pond)) + " (expected 0.50)");
                command(mc, f("setblock %d %d %d minecraft:air", base.getX() + 7, base.getY() + 4, base.getZ()));
                command(mc, "weather clear");
            }
            case 1400 -> {
                log(mc, "after a minute at the pond: catches " + FishingTracker.catches() + " (expected 1 or more), fish "
                    + FishingTracker.fishCaught() + ", junk " + FishingTracker.junkCaught() + ", treasure "
                    + FishingTracker.treasureCaught() + ", non-treasure items held " + nonTreasureHeld(mc));
                var filter = (TreasureFishing) InkyClient.MODULE_MANAGER.getByName("TreasureFishing");
                filter.dropJunk.setValue(true);
                filter.dropFish.setValue(true);
                filter.enable();
                caughtBefore = FishingTracker.catches();
                log(mc, "TreasureFishing on: throwing back fish and junk from now on");
            }
            case 1500, 1560, 1700, 1760, 1900, 1960, 2100, 2160, 2300, 2360 -> {
                var filter = (TreasureFishing) InkyClient.MODULE_MANAGER.getByName("TreasureFishing");
                log(mc, "watch: thrown back " + filter.dropped() + ", non-treasure held " + nonTreasureHeld(mc)
                    + ", items on the floor nearby " + floorItems(mc));
            }
            case 2600 -> {
                var filter = (TreasureFishing) InkyClient.MODULE_MANAGER.getByName("TreasureFishing");
                log(mc, "another minute with the filter: catches " + (FishingTracker.catches() - caughtBefore)
                    + ", thrown back " + filter.dropped() + ", non-treasure items held " + nonTreasureHeld(mc)
                    + " (expected to match what was held before the filter, since only new catches are thrown), rod still held "
                    + p.getMainHandItem().getHoverName().getString());
            }
            case 2620 -> {
                AutoFish.INSTANCE.disable();
                if (p.fishing != null) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            }
            case 2660 -> {
                var alert = (dev.inky.client.module.modules.misc.PlayerAlert) InkyClient.MODULE_MANAGER.getByName("PlayerAlert");
                log(mc, "players the alert can see now: " + alert.getInfo() + " (expected 1 while the second client is on)");
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    /** Items in the inventory that did not come from the treasure pool, ignoring the rod in hand. */
    private static int nonTreasureHeld(Minecraft mc) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            var stack = inv.getItem(i);
            if (stack.isEmpty() || stack.is(net.minecraft.world.item.Items.FISHING_ROD)) continue;
            if (FishingTracker.classify(stack) != FishingTracker.Kind.TREASURE) n += stack.getCount();
        }
        return n;
    }

    /** Loose item entities within 6 blocks, to tell a failed drop from one that was picked back up. */
    private static int floorItems(Minecraft mc) {
        int n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.item.ItemEntity item && item.distanceTo(mc.player) < 6) {
                n += item.getItem().getCount();
            }
        }
        return n;
    }

    private static void command(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static String f(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[fishingtest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
