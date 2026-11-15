package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.util.EnchantPrediction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Development aid, off unless launched with {@code -Dinky.testEnchant=true} onto a server as an
 * operator in creative. Builds a table with a full ring of bookshelves, puts a pickaxe and lapis
 * in it, and checks the prediction against the server: the bookshelf count read back from the
 * costs, and the hint the server sends for each slot, which is the last draw of the same random
 * the offers come from. Logs with {@code [enchtest]} and closes the game.
 */
public final class EnchantOracleSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testEnchant");
    private static int ticks;
    private static BlockPos table;

    private EnchantOracleSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                BlockPos at = mc.player.blockPosition();
                table = new BlockPos(at.getX() + 3, at.getY(), at.getZ());
                int x = table.getX(), y = table.getY(), z = table.getZ();
                // A clear platform, the table, and the fifteen bookshelves that surround it.
                connection.sendCommand("fill " + (x - 4) + " " + (y - 1) + " " + (z - 4) + " " + (x + 4) + " " + (y + 3) + " " + (z + 4) + " air");
                connection.sendCommand("fill " + (x - 4) + " " + (y - 1) + " " + (z - 4) + " " + (x + 4) + " " + (y - 1) + " " + (z + 4) + " stone");
                connection.sendCommand("setblock " + x + " " + y + " " + z + " enchanting_table");
                connection.sendCommand("fill " + (x - 2) + " " + y + " " + (z - 2) + " " + (x + 2) + " " + (y + 1) + " " + (z + 2) + " bookshelf hollow");
                connection.sendCommand("fill " + (x - 1) + " " + y + " " + (z - 1) + " " + (x + 1) + " " + (y + 1) + " " + (z + 1) + " air");
                connection.sendCommand("setblock " + x + " " + y + " " + z + " enchanting_table");
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:diamond_pickaxe");
                connection.sendCommand("item replace entity @s hotbar.1 with minecraft:lapis_lazuli 3");
                connection.sendCommand("xp set @s 30 levels");
                InkyClient.MODULE_MANAGER.getByName("EnchantOracle").enable();
            }
            case 40 -> {
                // Stand still in front of the table and look straight at it.
                connection.sendCommand("tp @s " + (table.getX() + 0.5) + " " + table.getY() + " " + (table.getZ() + 2.5)
                    + " facing " + (table.getX() + 0.5) + " " + (table.getY() + 0.5) + " " + (table.getZ() + 0.5));
            }
            case 60, 65, 70 -> {
                if (mc.gui.screen() != null) return;
                InkyClient.LOG.info("[enchtest] opening: player at {}, block at table is {}",
                    mc.player.blockPosition().toShortString(), mc.level.getBlockState(table).getBlock().getName().getString());
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(table).add(0, 0.4, 0), Direction.UP, table, false);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            }
            case 80 -> {
                if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) {
                    InkyClient.LOG.info("[enchtest] FAIL the table did not open");
                    return;
                }
                // Shift-click the pickaxe and the lapis in: hotbar slots sit at 29 and 30 here.
                dev.inky.client.util.InventoryUtil.quickMove(29);
                dev.inky.client.util.InventoryUtil.quickMove(30);
            }
            case 120 -> observe(mc, "diamond pickaxe");
            case 140 -> {
                // A different item draws different hints from the same seed, which narrows it.
                dev.inky.client.util.InventoryUtil.quickMove(0);
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:diamond_sword");
            }
            case 170 -> dev.inky.client.util.InventoryUtil.quickMove(29);
            case 200 -> observe(mc, "diamond sword");
            case 220 -> {
                dev.inky.client.util.InventoryUtil.quickMove(0);
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:iron_helmet");
            }
            case 250 -> dev.inky.client.util.InventoryUtil.quickMove(29);
            case 280 -> {
                observe(mc, "iron helmet");
                report(mc);
            }
            case 300 -> {
                InkyClient.LOG.info("[enchtest] done");
                mc.stop();
            }
            default -> { }
        }
    }

    /** The candidate seeds left, narrowed by whatever is in the table now. */
    private static java.util.List<EnchantPrediction.Table> candidates = java.util.List.of();
    private static int seenSeed = Integer.MIN_VALUE;

    private static void observe(Minecraft mc, String what) {
        if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) {
            InkyClient.LOG.info("[enchtest] FAIL no enchanting screen open");
            return;
        }
        EnchantmentMenu menu = screen.getMenu();
        var stack = menu.getSlot(0).getItem();
        if (stack.isEmpty()) {
            InkyClient.LOG.info("[enchtest] FAIL the {} did not go in", what);
            return;
        }
        var access = mc.level.registryAccess();
        long began = System.currentTimeMillis();
        if (menu.getEnchantmentSeed() != seenSeed || candidates.isEmpty()) {
            seenSeed = menu.getEnchantmentSeed();
            candidates = EnchantPrediction.recover(access, stack, seenSeed, menu.costs, menu.enchantClue, menu.levelClue);
        } else {
            candidates = EnchantPrediction.narrow(access, stack, candidates, menu.costs, menu.enchantClue, menu.levelClue);
        }
        InkyClient.LOG.info("[enchtest] after {} (seed low bits {}, costs {} {} {}): {} seeds left in {} ms",
            what, seenSeed, menu.costs[0], menu.costs[1], menu.costs[2], candidates.size(), System.currentTimeMillis() - began);
    }

    private static void report(Minecraft mc) {
        if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) {
            InkyClient.LOG.info("[enchtest] FAIL no enchanting screen open");
            return;
        }
        EnchantmentMenu menu = screen.getMenu();
        var stack = menu.getSlot(0).getItem();
        var access = mc.level.registryAccess();
        if (candidates.size() != 1) {
            InkyClient.LOG.info("[enchtest] FAIL {} seeds still fit after three items", candidates.size());
            return;
        }
        int seed = candidates.getFirst().seed();
        int shelves = candidates.getFirst().bookshelves();
        InkyClient.LOG.info("[enchtest] seed {} with {} bookshelves (15 were placed)", seed, shelves);
        if (shelves != 15) {
            InkyClient.LOG.info("[enchtest] FAIL bookshelf count does not match");
            return;
        }
        var holders = access.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).asHolderIdMap();
        boolean allMatch = true;
        for (var offer : EnchantPrediction.offers(access, stack, seed, shelves)) {
            StringBuilder all = new StringBuilder();
            offer.enchantments().forEach(e -> all.append(all.isEmpty() ? "" : ", ")
                .append(Enchantment.getFullname(e.enchantment(), e.level()).getString()));
            int serverId = menu.enchantClue[offer.slot()], serverLevel = menu.levelClue[offer.slot()];
            int mineId = offer.clue() == null ? -1 : holders.getId(offer.clue().enchantment());
            int mineLevel = offer.clue() == null ? -1 : offer.clue().level();
            boolean ok = serverId == mineId && serverLevel == mineLevel;
            allMatch &= ok;
            InkyClient.LOG.info("[enchtest] slot {} cost {}: predicted [{}]; hint {} vs server {} -> {}",
                offer.slot(), offer.cost(), all, mineId + ":" + mineLevel, serverId + ":" + serverLevel, ok ? "MATCH" : "MISMATCH");
        }
        InkyClient.LOG.info("[enchtest] {}", allMatch ? "PASS the seed is pinned down and every hint matches the server" : "FAIL a hint did not match");
    }
}
