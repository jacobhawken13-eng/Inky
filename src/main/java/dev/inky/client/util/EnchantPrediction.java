package dev.inky.client.util;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

import java.util.List;

/**
 * What an enchanting table will offer, worked out before you enchant.
 *
 * <p>Every offer comes from one number: your enchantment seed, which the table's menu sends to
 * your client along with the three level costs (EnchantmentMenu, a plain data slot). The server
 * seeds its own random with it, so the same seed and the same item give the same three offers
 * everywhere. Running the game's own code here with that seed therefore gives exactly what
 * clicking would give, including the enchantments vanilla hides: its screen shows one per slot.
 *
 * <p>The seed only changes when you actually enchant something, and the server sends the new one
 * at once, so the predictions stay right.
 */
public final class EnchantPrediction {

    /**
     * What one of the three slots would give: its level cost, everything it would put on, and the
     * one the vanilla screen shows as its hint, which is how a prediction can be checked against
     * the server.
     */
    public record Offer(int slot, int cost, List<EnchantmentInstance> enchantments, EnchantmentInstance clue) {}

    /** Bookshelves are capped at 15 by the game. */
    public static final int MAX_BOOKSHELVES = 15;

    /** A table read for real: the whole seed behind it and how many bookshelves it counts. */
    public record Table(int seed, int bookshelves) {}

    /**
     * The seed the server is using, and the table's bookshelves.
     *
     * <p>Container values travel as a short ({@code ClientboundContainerSetDataPacket}), so only
     * the bottom sixteen bits of the seed ever reach the client; the rest have to be worked out.
     * Every one of the 65536 possibilities is tried against what the server already told us: the
     * three level costs, and the hint enchantment and level for each slot. Only the real seed
     * reproduces all of them, so the answer is the server's own, not a guess.
     *
     * <p>Worth doing once per seed, off the render thread: it is about a million cost draws. One
     * table full of clues is not always enough to leave a single answer, because three costs and
     * three hints do not carry thirty-two bits; {@link #narrow} cuts the survivors down as the
     * item in the table changes, since a different item draws different hints from the same seed.
     */
    public static List<Table> recover(RegistryAccess access, ItemStack stack, int seenSeed,
                                      int[] serverCosts, int[] clueIds, int[] clueLevels) {
        List<Table> found = new java.util.ArrayList<>();
        if (stack.isEmpty() || !stack.isEnchantable()) return found;
        if (serverCosts[0] == 0 && serverCosts[1] == 0 && serverCosts[2] == 0) return found;
        int low = seenSeed & 0xFFFF;
        for (int high = 0; high < 0x10000 && found.size() < CANDIDATE_LIMIT; high++) {
            int seed = (high << 16) | low;
            for (int shelves = 0; shelves <= MAX_BOOKSHELVES; shelves++) {
                int[] mine = costs(seed, shelves, stack);
                if (mine[0] != serverCosts[0] || mine[1] != serverCosts[1] || mine[2] != serverCosts[2]) continue;
                if (cluesMatch(access, stack, seed, mine, clueIds, clueLevels)) {
                    found.add(new Table(seed, shelves));
                    break;
                }
            }
        }
        return found;
    }

    /** As many seeds as are worth carrying around while the clues narrow them down. */
    public static final int CANDIDATE_LIMIT = 4096;

    /** Keeps the seeds that also explain this item's costs and hints. */
    public static List<Table> narrow(RegistryAccess access, ItemStack stack, List<Table> candidates,
                                     int[] serverCosts, int[] clueIds, int[] clueLevels) {
        if (stack.isEmpty() || !stack.isEnchantable()) return candidates;
        if (serverCosts[0] == 0 && serverCosts[1] == 0 && serverCosts[2] == 0) return candidates;
        List<Table> kept = new java.util.ArrayList<>(candidates.size());
        for (Table table : candidates) {
            int[] mine = costs(table.seed(), table.bookshelves(), stack);
            if (mine[0] != serverCosts[0] || mine[1] != serverCosts[1] || mine[2] != serverCosts[2]) continue;
            if (cluesMatch(access, stack, table.seed(), mine, clueIds, clueLevels)) kept.add(table);
        }
        return kept;
    }

    /**
     * What every one of these seeds agrees this item would get, slot by slot. Where they disagree
     * the slot is left out, so what is shown is always right even before the seed is pinned down.
     */
    public static List<Offer> agreedOffers(RegistryAccess access, ItemStack stack, List<Table> candidates) {
        if (candidates.isEmpty()) return List.of();
        List<Offer> first = offers(access, stack, candidates.getFirst().seed(), candidates.getFirst().bookshelves());
        if (candidates.size() == 1) return first;
        List<Offer> agreed = new java.util.ArrayList<>(first);
        for (Table other : candidates.subList(1, candidates.size())) {
            List<Offer> theirs = offers(access, stack, other.seed(), other.bookshelves());
            agreed.removeIf(offer -> theirs.stream().noneMatch(t -> t.slot() == offer.slot()
                && t.cost() == offer.cost() && t.enchantments().equals(offer.enchantments())));
            if (agreed.isEmpty()) break;
        }
        return agreed;
    }

    /** True when this seed also gives the hint the server showed for every slot. */
    private static boolean cluesMatch(RegistryAccess access, ItemStack stack, int seed, int[] costs, int[] clueIds, int[] clueLevels) {
        var holders = access.lookupOrThrow(Registries.ENCHANTMENT).asHolderIdMap();
        for (int slot = 0; slot < 3; slot++) {
            if (costs[slot] <= 0) continue;
            Offer offer = offerFor(access, stack, seed, slot, costs[slot]);
            int id = offer == null || offer.clue() == null ? -1 : holders.getId(offer.clue().enchantment());
            int level = offer == null || offer.clue() == null ? -1 : offer.clue().level();
            if (id != clueIds[slot] || level != clueLevels[slot]) return false;
        }
        return true;
    }

    private EnchantPrediction() {}

    /**
     * The level cost of each of the three slots, as {@code EnchantmentMenu.slotsChanged} works
     * them out: three draws in a row from the seed, with a slot costing less than its own number
     * counting as empty. The costs depend on the bookshelves and the seed, not on the item.
     */
    public static int[] costs(int seed, int bookshelves, ItemStack stack) {
        RandomSource random = RandomSource.create();
        random.setSeed(seed);
        int[] costs = new int[3];
        for (int slot = 0; slot < 3; slot++) {
            costs[slot] = EnchantmentHelper.getEnchantmentCost(random, slot, bookshelves, stack);
            if (costs[slot] < slot + 1) costs[slot] = 0;
        }
        return costs;
    }

    /**
     * Everything this item would get in each slot. The list for a slot is what the button would
     * apply ({@code EnchantmentMenu.clickMenuButton} takes the same list), so this is the result,
     * not a guess.
     */
    public static List<Offer> offers(RegistryAccess access, ItemStack stack, int seed, int bookshelves) {
        if (stack.isEmpty() || !stack.isEnchantable()) return List.of();
        int[] costs = costs(seed, bookshelves, stack);
        List<Offer> out = new java.util.ArrayList<>(3);
        for (int slot = 0; slot < 3; slot++) {
            if (costs[slot] <= 0) continue;
            Offer offer = offerFor(access, stack, seed, slot, costs[slot]);
            if (offer != null) out.add(offer);
        }
        return out;
    }

    /**
     * One slot, exactly as {@code EnchantmentMenu.getEnchantmentList} builds it: the same random,
     * seeded the same way, drawing in the same order. The hint the vanilla screen shows is the last
     * draw, so comparing it against the one the server sent proves the rest of the list right too.
     */
    private static Offer offerFor(RegistryAccess access, ItemStack stack, int seed, int slot, int cost) {
        var tag = access.lookupOrThrow(Registries.ENCHANTMENT).get(EnchantmentTags.IN_ENCHANTING_TABLE);
        if (tag.isEmpty()) return null;
        RandomSource random = RandomSource.create();
        random.setSeed(seed + slot);
        List<EnchantmentInstance> list = EnchantmentHelper.selectEnchantment(random, stack, cost, tag.get().stream());
        // A book always loses one of its enchantments, which is part of the draw.
        if (stack.is(Items.BOOK) && list.size() > 1) list.remove(random.nextInt(list.size()));
        EnchantmentInstance clue = list.isEmpty() ? null : list.get(random.nextInt(list.size()));
        return new Offer(slot, cost, List.copyOf(list), clue);
    }
}
