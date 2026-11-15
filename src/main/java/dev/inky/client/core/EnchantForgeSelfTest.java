package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.player.EnchantForge;
import dev.inky.client.util.EnchantPrediction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Development aid, off unless launched with {@code -Dinky.testForge=true} onto a server as an
 * operator in creative.
 *
 * <p>Proves that the offers really can be changed: it pins the seed down at full power, records
 * what slot 1 would give, then fills one gap under the bookshelves (which is all it takes to switch
 * those shelves off), and checks that the server's own hint for the new power matches what was
 * predicted for it, and that the offer is a different one. Logs with {@code [forgetest]} and closes
 * the game.
 */
public final class EnchantForgeSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testForge");
    private static int ticks;
    private static BlockPos table, gap;
    private static List<EnchantPrediction.Table> candidates = List.of();
    private static String before;
    private static int placed;
    /** The power the test forces the table down to. */
    private static final int WANTED_POWER = 12;

    private EnchantForgeSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                BlockPos at = mc.player.blockPosition();
                table = new BlockPos(at.getX() + 3, at.getY(), at.getZ());
                int x = table.getX(), y = table.getY(), z = table.getZ();
                connection.sendCommand("fill " + (x - 4) + " " + (y - 1) + " " + (z - 4) + " " + (x + 4) + " " + (y + 3) + " " + (z + 4) + " air");
                connection.sendCommand("fill " + (x - 4) + " " + (y - 1) + " " + (z - 4) + " " + (x + 4) + " " + (y - 1) + " " + (z + 4) + " stone");
                connection.sendCommand("fill " + (x - 2) + " " + y + " " + (z - 2) + " " + (x + 2) + " " + (y + 1) + " " + (z + 2) + " bookshelf hollow");
                connection.sendCommand("fill " + (x - 1) + " " + y + " " + (z - 1) + " " + (x + 1) + " " + (y + 1) + " " + (z + 1) + " air");
                connection.sendCommand("setblock " + x + " " + y + " " + z + " enchanting_table");
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:diamond_pickaxe");
                connection.sendCommand("item replace entity @s hotbar.1 with minecraft:lapis_lazuli 3");
                connection.sendCommand("item replace entity @s hotbar.2 with minecraft:diamond_sword");
                connection.sendCommand("item replace entity @s hotbar.3 with minecraft:iron_helmet");
                connection.sendCommand("xp set @s 30 levels");
                InkyClient.MODULE_MANAGER.getByName("EnchantOracle").enable();
                InkyClient.MODULE_MANAGER.getByName("EnchantForge").enable();
            }
            case 40 -> connection.sendCommand("tp @s " + (table.getX() + 0.5) + " " + table.getY() + " " + (table.getZ() + 2.5)
                + " facing " + (table.getX() + 0.5) + " " + (table.getY() + 0.5) + " " + (table.getZ() + 0.5));
            case 60, 65 -> open(mc);
            case 80 -> dev.inky.client.util.InventoryUtil.quickMove(29);   // pickaxe
            case 90 -> dev.inky.client.util.InventoryUtil.quickMove(30);   // lapis
            case 110 -> observe(mc, "diamond pickaxe");
            case 130 -> swap(mc, 31);                                      // sword
            case 160 -> observe(mc, "diamond sword");
            case 180 -> swap(mc, 32);                                      // helmet
            case 210 -> observe(mc, "iron helmet");
            case 230 -> {
                if (candidates.size() != 1) {
                    InkyClient.LOG.info("[forgetest] FAIL the seed was not pinned down ({} left)", candidates.size());
                    return;
                }
                before = describe(mc, 15);
                InkyClient.LOG.info("[forgetest] at full power the helmet would get: {}", before);
                InkyClient.LOG.info("[forgetest] at other powers: 14 -> {} | 12 -> {}", describe(mc, 14), describe(mc, 12));
                if (mc.gui.screen() != null) mc.gui.screen().onClose();
            }
            case 250 -> {
                connection.sendCommand("item replace entity @s hotbar.4 with minecraft:cobblestone 32");
                dev.inky.client.util.InventoryUtil.switchToSlot(4);
                EnchantForge forge = EnchantForge.INSTANCE;
                var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
                boolean aimed = forge.debugAim(stack, candidates.getFirst(), WANTED_POWER);
                InkyClient.LOG.info("[forgetest] aiming for power {} (currently {}): {}", WANTED_POWER, forge.debugPower(), aimed);
            }
            case 330 -> {
                EnchantForge forge = EnchantForge.INSTANCE;
                InkyClient.LOG.info("[forgetest] power after the module filled the gaps: {} (was 15), blocks placed: {}",
                    forge.debugPower(), placed);
                open(mc);
            }
            case 340 -> {
                connection.sendCommand("item replace entity @s hotbar.0 with minecraft:diamond_sword");
                connection.sendCommand("item replace entity @s hotbar.1 with minecraft:lapis_lazuli 3");
            }
            case 355 -> dev.inky.client.util.InventoryUtil.quickMove(29);
            case 365 -> dev.inky.client.util.InventoryUtil.quickMove(30);
            case 390 -> {
                if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) {
                    InkyClient.LOG.info("[forgetest] FAIL the table did not reopen");
                    return;
                }
                EnchantmentMenu menu = screen.getMenu();
                var stack = menu.getSlot(0).getItem();
                if (stack.isEmpty()) {
                    InkyClient.LOG.info("[forgetest] FAIL nothing is in the table to check");
                    return;
                }
                int power = power(mc);
                var access = mc.level.registryAccess();
                var holders = access.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).asHolderIdMap();
                int seed = candidates.getFirst().seed();
                String atFull = offersText(access, stack, seed, 15);
                String atNow = offersText(access, stack, seed, power);
                InkyClient.LOG.info("[forgetest] {} at power 15: {}", stack.getHoverName().getString(), atFull);
                InkyClient.LOG.info("[forgetest] {} at power {}: {}", stack.getHoverName().getString(), power, atNow);

                boolean allMatch = true;
                for (var offer : EnchantPrediction.offers(access, stack, seed, power)) {
                    int mineId = offer.clue() == null ? -1 : holders.getId(offer.clue().enchantment());
                    int mineLevel = offer.clue() == null ? -1 : offer.clue().level();
                    if (menu.enchantClue[offer.slot()] != mineId || menu.levelClue[offer.slot()] != mineLevel) {
                        allMatch = false;
                        InkyClient.LOG.info("[forgetest] slot {} MISMATCH: predicted {}:{}, server {}:{}",
                            offer.slot(), mineId, mineLevel, menu.enchantClue[offer.slot()], menu.levelClue[offer.slot()]);
                    }
                }
                InkyClient.LOG.info("[forgetest] {}", allMatch
                    ? "PASS the server's own hints match the prediction for the power the table now has"
                    : "FAIL the hints do not match the prediction for this power");
                if (power == 15) {
                    InkyClient.LOG.info("[forgetest] FAIL the power did not change, so nothing was forced");
                } else {
                    InkyClient.LOG.info("[forgetest] {}", atFull.equals(atNow)
                        ? "NOTE this item happens to get the same offers at both powers"
                        : "PASS filling one gap changed what the table offers");
                }
            }
            case 410 -> {
                InkyClient.LOG.info("[forgetest] done");
                mc.stop();
            }
            default -> {
                // Let the module do its own gap filling, one step every few ticks as it would in play.
                EnchantForge forge = EnchantForge.INSTANCE;
                if (ticks > 255 && ticks < 325 && mc.gui.screen() == null && forge != null) {
                    int before = forge.debugPower();
                    dev.inky.client.util.InventoryUtil.switchToSlot(4);
                    forge.step();
                    if (forge.debugPower() != before) placed++;
                }
            }
        }
    }

    private static void open(Minecraft mc) {
        if (mc.gui.screen() != null) return;
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(table).add(0, 0.4, 0), Direction.UP, table, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
    }

    /** Takes what is in the table out and shift-clicks the next item in. */
    private static void swap(Minecraft mc, int screenSlot) {
        dev.inky.client.util.InventoryUtil.quickMove(0);
        dev.inky.client.util.InventoryUtil.quickMove(screenSlot);
    }

    private static void observe(Minecraft mc, String what) {
        if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) {
            InkyClient.LOG.info("[forgetest] FAIL no enchanting screen for {}", what);
            return;
        }
        EnchantmentMenu menu = screen.getMenu();
        var stack = menu.getSlot(0).getItem();
        if (stack.isEmpty()) {
            InkyClient.LOG.info("[forgetest] FAIL the {} did not go in", what);
            return;
        }
        var access = mc.level.registryAccess();
        candidates = candidates.isEmpty()
            ? EnchantPrediction.recover(access, stack, menu.getEnchantmentSeed(), menu.costs, menu.enchantClue, menu.levelClue)
            : EnchantPrediction.narrow(access, stack, candidates, menu.costs, menu.enchantClue, menu.levelClue);
        InkyClient.LOG.info("[forgetest] after {}: {} seeds left", what, candidates.size());
    }

    /** The offers for a given item and power, as text. */
    private static String offersText(net.minecraft.core.RegistryAccess access, net.minecraft.world.item.ItemStack stack, int seed, int power) {
        StringBuilder out = new StringBuilder();
        for (var offer : EnchantPrediction.offers(access, stack, seed, power)) {
            out.append(out.isEmpty() ? "" : " | ").append("s").append(offer.slot() + 1).append(" ")
                .append(String.join(", ", offer.enchantments().stream()
                    .map(e -> Enchantment.getFullname(e.enchantment(), e.level()).getString()).toList()));
        }
        return out.toString();
    }

    /** What the item in the table would get at this power, as text. */
    private static String describe(Minecraft mc, int power) {
        if (!(mc.gui.screen() instanceof EnchantmentScreen screen)) return "?";
        var stack = screen.getMenu().getSlot(0).getItem();
        StringBuilder out = new StringBuilder();
        for (var offer : EnchantPrediction.offers(mc.level.registryAccess(), stack, candidates.getFirst().seed(), power)) {
            out.append(out.isEmpty() ? "" : " | ").append("s").append(offer.slot() + 1).append(" ")
                .append(String.join(", ", offer.enchantments().stream()
                    .map(e -> Enchantment.getFullname(e.enchantment(), e.level()).getString()).toList()));
        }
        return out.toString();
    }

    private static int power(Minecraft mc) {
        int power = 0;
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (EnchantingTableBlock.isValidBookShelf(mc.level, table, offset)) power++;
        }
        return Math.min(power, 15);
    }

    /** An open gap that still carries power to a bookshelf. */
    private static BlockPos firstGap(Minecraft mc) {
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (!EnchantingTableBlock.isValidBookShelf(mc.level, table, offset)) continue;
            BlockPos at = table.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2);
            if (mc.level.getBlockState(at).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER) && mc.level.getBlockState(at).isAir()) return at;
        }
        return null;
    }
}
