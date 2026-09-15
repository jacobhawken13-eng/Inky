package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.player.WaterBreathing;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testWaterServer=true} straight into a
 * local dedicated server (flat world, operator). Puts the player at the bottom of a pool with
 * doors and an axe and checks that WaterBreathing keeps them from drowning for over 35
 * seconds with door air pockets, then that it drinks a Water Breathing potion when there are no
 * doors. Logs with {@code [watertest]} and closes the game.
 */
public final class ServerWaterTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testWaterServer");

    private static int ticks;
    private static BlockPos base;
    private static Object connection;
    private static boolean stopped;
    private static float minHealth = 20f;

    private ServerWaterTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[watertest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                InkyClient.LOG.info("[watertest] refusing to run in singleplayer");
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        WaterBreathing module = WaterBreathing.INSTANCE;
        var p = mc.player;
        ++ticks;

        if (ticks > 140 && ticks <= 1400) {
            minHealth = Math.min(minHealth, p.getHealth());
            if (ticks % 60 == 0) {
                BlockPos eye = BlockPos.containing(p.getX(), p.getEyeY(), p.getZ());
                log(mc, "air " + p.getAirSupply() + ", health " + fmt(p.getHealth()) + ", phase " + module.getInfo()
                    + ", eye block " + mc.level.getBlockState(eye).getBlock().getName().getString()
                    + ", eyes in water " + p.isEyeInFluid(FluidTags.WATER) + ", doors " + count(mc, Items.OAK_DOOR)
                    + ", pockets placed " + WaterBreathing.debugPockets);
            }
        }

        switch (ticks) {
            case 100 -> {
                base = p.blockPosition();
                int x = base.getX(), y = base.getY(), z = base.getZ();
                command(mc, "gamemode survival");
                command(mc, "clear");
                command(mc, "effect clear @s");
                command(mc, f("fill %d %d %d %d %d %d minecraft:water", x - 3, y, z - 3, x + 3, y + 6, z + 3));
                command(mc, "give @s minecraft:oak_door 4");
                command(mc, "give @s minecraft:iron_axe");
                command(mc, f("tp @s %d.5 %d %d.5", x, y, z));
            }
            case 140 -> {
                module.enable();
                log(mc, "WaterBreathing on at the bottom of a 7-deep pool: air " + p.getAirSupply()
                    + ", eyes in water " + p.isEyeInFluid(FluidTags.WATER));
            }
            case 900 -> {
                log(mc, "after 38 s underwater with air pockets: lowest health " + fmt(minHealth) + " (expected 20.00), pockets placed "
                    + WaterBreathing.debugPockets + " (expected 2 or more), doors " + count(mc, Items.OAK_DOOR));
                minHealth = p.getHealth();
                module.airPocket.setValue(false);
                command(mc, "clear @s minecraft:oak_door");
                command(mc, "give @s minecraft:potion[potion_contents={potion:\"minecraft:water_breathing\"}]");
                log(mc, "Air Pocket off, doors removed, gave a Water Breathing potion");
            }
            case 1399 -> {
                StringBuilder hotbar = new StringBuilder();
                for (int i = 0; i < 9; i++) {
                    var s = p.getInventory().getItem(i);
                    if (!s.isEmpty()) hotbar.append(i).append('=').append(s.getHoverName().getString()).append(" x").append(s.getCount()).append("; ");
                }
                log(mc, "hotbar: " + hotbar);
            }
            case 1400 -> {
                int breathing = 0;
                for (int i = 0; i < 36; i++) if (WaterBreathing.isBreathingPotion(p.getInventory().getItem(i))) breathing++;
                log(mc, "potion test: Water Breathing effect " + p.hasEffect(MobEffects.WATER_BREATHING)
                    + " (expected true), lowest health " + fmt(minHealth) + " (expected 20.00, or 18.00 if air ran out before drinking), Water Breathing potions left "
                    + breathing + " (expected 0)");
            }
            case 1420 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    private static int count(Minecraft mc, Item item) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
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
        InkyClient.LOG.info("[watertest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
