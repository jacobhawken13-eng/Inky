package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.player.MobFarm;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

import java.util.Locale;

/**
 * Development aid, off unless launched with {@code -Dinky.testMobFarmServer=true} straight into a
 * local dedicated server (flat world, operator). Summons motionless mobs around the player and
 * checks MobFarm against the real server: it kills zombies in reach but not the cow, the villager
 * or a zombie out of reach; Max Mob Health spares a full-health zombie; Return To Spot walks back
 * after a teleport; Collect Drops fetches a diamond; Save Weapon refuses a nearly broken sword.
 * Logs with {@code [mobfarmtest]} and closes the game.
 */
public final class ServerMobFarmTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testMobFarmServer");
    private static final String NBT = "{NoAI:1b,PersistenceRequired:1b}";

    private static int ticks;
    private static Object connection;
    private static boolean stopped;

    private ServerMobFarmTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || stopped) return;
        if (connection != null && mc.getConnection() != connection) {
            InkyClient.LOG.info("[mobfarmtest] UNEXPECTED disconnect at test tick {}; stopping", ticks);
            stopped = true;
            mc.stop();
            return;
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (connection == null) {
            if (mc.hasSingleplayerServer()) {
                InkyClient.LOG.info("[mobfarmtest] refusing to run in singleplayer");
                stopped = true;
                mc.stop();
                return;
            }
            connection = mc.getConnection();
        }
        MobFarm farm = MobFarm.INSTANCE;
        switch (++ticks) {
            case 100 -> {
                log(mc, "connected");
                command(mc, "gamemode survival");
                command(mc, "difficulty easy");
                command(mc, "time set midnight");
                command(mc, "clear");
                command(mc, "effect give @s resistance infinite 4 true");
                command(mc, "give @s minecraft:netherite_sword");
            }
            case 140 -> {
                farm.enable();
                command(mc, "summon minecraft:zombie ~2 ~ ~ " + NBT);
                command(mc, "summon minecraft:zombie ~-2 ~ ~ " + NBT);
                command(mc, "summon minecraft:zombie ~ ~ ~2 " + NBT);
                command(mc, "summon minecraft:zombie ~7 ~ ~ " + NBT);
                command(mc, "summon minecraft:cow ~ ~ ~-2 " + NBT);
                command(mc, "summon minecraft:villager ~-2 ~ ~2 " + NBT);
                log(mc, "MobFarm on, summoned 3 zombies in reach, 1 zombie 7 blocks away, a cow and a villager");
            }
            case 400 -> log(mc, "after 13 s: kills " + farm.kills() + " (expected 3), zombies within 4 " + count(mc, "zombie", 4)
                    + " (expected 0), zombies within 10 " + count(mc, "zombie", 10) + " (expected 1), cows " + count(mc, "cow", 6)
                    + " (expected 1), villagers " + count(mc, "villager", 6) + " (expected 1), holding "
                    + mc.player.getMainHandItem().getHoverName().getString());
            case 410 -> {
                farm.maxHealth.setValueRaw(5);
                command(mc, "summon minecraft:zombie ~2 ~ ~ " + NBT);
                command(mc, "summon minecraft:zombie ~-2 ~ ~ {NoAI:1b,PersistenceRequired:1b,Health:3f}");
                log(mc, "Max Mob Health 5: summoned a full-health zombie and a 3-health zombie");
            }
            case 520 -> {
                log(mc, "kills " + farm.kills() + " (expected 4), zombies within 4 " + count(mc, "zombie", 4) + " (expected 1, the full-health one)");
                farm.maxHealth.setValueRaw(0);
            }
            case 640 -> log(mc, "Max Mob Health 0: kills " + farm.kills() + " (expected 5), zombies within 4 " + count(mc, "zombie", 4) + " (expected 0)");
            case 650 -> {
                command(mc, "tp @s ~2 ~ ~");
                log(mc, "teleported 2 blocks from the spot");
            }
            case 720 -> log(mc, "Return To Spot: " + fmt(distanceToAnchor(mc)) + " blocks from the spot (expected under 0.40)");
            case 730 -> {
                farm.collect.setValue(true);
                command(mc, "summon minecraft:item ~3 ~ ~ {Item:{id:\"minecraft:diamond\",count:1},PickupDelay:10s}");
                log(mc, "Collect Drops on: dropped a diamond 3 blocks away");
            }
            case 840 -> log(mc, "diamonds in inventory " + diamonds(mc) + " (expected 1), " + fmt(distanceToAnchor(mc))
                    + " blocks from the spot (expected under 0.40)");
            case 850 -> {
                farm.collect.setValue(false);
                farm.autoWeapon.setValue(false);
                command(mc, "clear");
                command(mc, "item replace entity @s hotbar.0 with minecraft:diamond_sword[damage=1555]");
                InventoryUtil.switchToSlot(0);
            }
            case 880 -> {
                command(mc, "summon minecraft:zombie ~2 ~ ~ " + NBT);
                log(mc, "holding a diamond sword with " + usesLeft(mc) + " uses left, summoned a zombie");
            }
            case 960 -> log(mc, "Save Weapon: MobFarm enabled " + farm.isEnabled() + " (expected false), zombies within 4 "
                    + count(mc, "zombie", 4) + " (expected 1), sword uses left " + usesLeft(mc) + " (expected 6)");
            case 980 -> {
                log(mc, "done");
                stopped = true;
                mc.stop();
            }
            default -> { }
        }
    }

    private static long count(Minecraft mc, String type, double radius) {
        long n = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof LivingEntity l && l.isAlive() && e.getType().toShortString().equals(type)
                    && e.distanceTo(mc.player) <= radius) n++;
        }
        return n;
    }

    private static double distanceToAnchor(Minecraft mc) {
        var a = MobFarm.INSTANCE.anchor();
        if (a == null) return -1;
        double dx = mc.player.getX() - a.x, dz = mc.player.getZ() - a.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static int diamonds(Minecraft mc) {
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(Items.DIAMOND)) n += inv.getItem(i).getCount();
        return n;
    }

    private static int usesLeft(Minecraft mc) {
        var s = mc.player.getMainHandItem();
        return s.isDamageableItem() ? s.getMaxDamage() - s.getDamageValue() : -1;
    }

    private static void command(Minecraft mc, String command) {
        mc.getConnection().sendCommand(command);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static void log(Minecraft mc, String msg) {
        InkyClient.LOG.info("[mobfarmtest] {} (pos {}, {}, {})", msg,
                fmt(mc.player.getX()), fmt(mc.player.getY()), fmt(mc.player.getZ()));
    }
}
