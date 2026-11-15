package dev.inky.client.module.modules.player;

import dev.inky.client.InkyClient;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.BlockUtil;
import dev.inky.client.util.EnchantPrediction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Changes what an enchanting table offers, when you do not like what it has.
 *
 * <p>The three offers come from your seed, the item and the table's power, and the seed is the
 * server's ({@code XpSeed}, rerolled only when you actually enchant). The power, though, is yours:
 * a bookshelf only counts while the block halfway between it and the table is a power transmitter
 * ({@code EnchantingTableBlock.isValidBookShelf}), so dropping any block into that gap switches
 * that shelf off without breaking it.
 *
 * <p>With the seed known (EnchantOracle), every power from 0 to 15 can be worked out in advance,
 * which is up to 48 different outcomes to pick from for the same item and seed. This picks the one
 * that best fits the goal you set, says how many gaps to block to get there, and, with Auto
 * Bookshelves on, blocks and clears them for you at a human pace. You still click the enchant.
 */
public class EnchantForge extends Module {

    public static EnchantForge INSTANCE;

    public enum Goal { BEST_OVERALL, MOST_ENCHANTS, MAX_LEVELS, CHEAPEST }

    public final EnumSetting<Goal> goal = register(new EnumSetting<>("Goal",
        "Best Overall weighs level against rarity; Most Enchants counts them; Max Levels wants them at their highest; Cheapest wants the fewest levels spent", Goal.BEST_OVERALL));
    public final BooleanSetting autoShelves = register(new BooleanSetting("Auto Bookshelves",
        "Block and clear the gaps under the bookshelves for you, once the table is closed", true));
    public final NumberSetting<Integer> pace = register(new NumberSetting<>("Pace",
        "Ticks between block actions; lower is faster and less like a player", 6, 2, 40));
    public final BooleanSetting listAll = register(new BooleanSetting("List Every Power",
        "Show what each power would give, not only the best one", false));

    private static final int PAD = 6, LINE = 10;

    /** One outcome: a power, a slot, and what that would give. */
    public record Outcome(int power, int blocksToPlace, EnchantPrediction.Offer offer) {}

    private List<Outcome> plan = List.of();
    private Outcome target;
    private BlockPos table;
    /** Gaps this module filled in, so it knows which blocks are its own to clear again. */
    private final Set<BlockPos> ourBlocks = new LinkedHashSet<>();
    private int waited;

    public EnchantForge() {
        super("EnchantForge", "Forces a different enchantment offer by changing the table's power", Category.PLAYER);
        INSTANCE = this;
        pace.visibleWhen(autoShelves::get);
    }

    @Override protected void onDisable() { plan = List.of(); target = null; ourBlocks.clear(); }
    @Override public void onWorldChanged() { onDisable(); }

    // -- Planning ----------------------------------------------------------------------------------

    /** What the last plan was made from, so the panel does not redo it every frame. */
    private String plannedFor;

    /** Works out every outcome for this item, for every power the gaps can actually give. */
    private void replan(ItemStack stack, EnchantPrediction.Table known) {
        String key = stack.getItem() + "/" + known.seed() + "/" + shelvesReaching() + "/" + goal.getValue() + "/" + ourBlocks.size();
        if (key.equals(plannedFor)) return;
        plannedFor = key;
        List<Outcome> out = new ArrayList<>();
        int[] blocksFor = blocksNeededPerPower();
        for (int power = 0; power <= EnchantPrediction.MAX_BOOKSHELVES; power++) {
            if (blocksFor[power] < 0) continue; // that power cannot be reached from this table
            for (var offer : EnchantPrediction.offers(mc.level.registryAccess(), stack, known.seed(), power)) {
                if (offer.enchantments().isEmpty()) continue;
                out.add(new Outcome(power, blocksFor[power], offer));
            }
        }
        out.sort((a, b) -> Double.compare(score(b), score(a)));
        plan = out;
        target = out.isEmpty() ? null : out.getFirst();
    }

    /** How good an outcome is, by the goal in the settings. */
    private double score(Outcome outcome) {
        List<EnchantmentInstance> list = outcome.offer().enchantments();
        return switch (goal.getValue()) {
            case MOST_ENCHANTS -> list.size() * 100.0 - outcome.offer().cost();
            case CHEAPEST -> -outcome.offer().cost() * 10.0 + list.size();
            case MAX_LEVELS -> list.stream().filter(e -> e.level() >= e.enchantment().value().getMaxLevel()).count() * 100.0
                + list.size() - outcome.offer().cost() * 0.1;
            case BEST_OVERALL -> list.stream()
                // A level of a rare enchantment is worth more than a level of a common one.
                .mapToDouble(e -> e.level() * (10.0 / Math.max(1, e.enchantment().value().getWeight()))).sum() * 10
                + list.size();
        };
    }

    /**
     * The fewest gap blocks needed for each power, or -1 where that power cannot be reached.
     *
     * <p>Every bookshelf belongs to exactly one gap (its offset halved), so blocking a gap costs
     * all of its shelves at once. Trying every set of gaps gives the powers that are possible.
     */
    private int[] blocksNeededPerPower() {
        int[] best = new int[EnchantPrediction.MAX_BOOKSHELVES + 1];
        java.util.Arrays.fill(best, -1);
        if (table == null) return best;
        java.util.Map<BlockPos, Integer> shelvesPerGap = new java.util.LinkedHashMap<>();
        int total = 0;
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (!mc.level.getBlockState(table.offset(offset)).is(BlockTags.ENCHANTMENT_POWER_PROVIDER)) continue;
            BlockPos gap = table.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2);
            boolean open = mc.level.getBlockState(gap).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER);
            if (!open && !ourBlocks.contains(gap)) continue; // blocked by something that is not ours
            shelvesPerGap.merge(gap, 1, Integer::sum);
            total++;
        }
        List<Integer> counts = new ArrayList<>(shelvesPerGap.values());
        int n = counts.size();
        for (int mask = 0; mask < (1 << n); mask++) {
            int lost = 0, blocks = 0;
            for (int i = 0; i < n; i++) {
                if ((mask & (1 << i)) != 0) { lost += counts.get(i); blocks++; }
            }
            int power = Math.min(EnchantPrediction.MAX_BOOKSHELVES, total - lost);
            if (best[power] < 0 || blocks < best[power]) best[power] = blocks;
        }
        return best;
    }

    /**
     * How many bookshelves still reach the table. A full ring on both levels is about thirty, and
     * the power stops counting at fifteen, so this is what the gaps have to be worked out from:
     * blocking one gap of a double ring changes the power not at all until the count drops below
     * fifteen.
     */
    private int shelvesReaching() {
        if (table == null) return -1;
        int shelves = 0;
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (EnchantingTableBlock.isValidBookShelf(mc.level, table, offset)) shelves++;
        }
        return shelves;
    }

    /** The power the table has right now, which is the shelves reaching it, capped at fifteen. */
    private int currentPower() {
        int shelves = shelvesReaching();
        return shelves < 0 ? -1 : Math.min(shelves, EnchantPrediction.MAX_BOOKSHELVES);
    }

    /** The enchanting table you are using, or the nearest one. */
    private BlockPos findTable() {
        if (mc.player == null) return null;
        BlockPos at = mc.player.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-6, -4, -6), at.offset(6, 4, 6))) {
            if (!mc.level.getBlockState(pos).is(Blocks.ENCHANTING_TABLE)) continue;
            double d = pos.distSqr(at);
            if (d < bestDist) { bestDist = d; best = pos.immutable(); }
        }
        return best;
    }

    // -- Doing it ----------------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        BlockPos found = findTable();
        if (found != null && !found.equals(table)) {
            table = found;
            ourBlocks.clear();
        }
        if (!autoShelves.get() || target == null || table == null || mc.gui.screen() != null) return;
        // Tried every tick, because a placement only goes out once the server has the look that
        // aims at it; Pace holds back the next one after a block actually lands.
        if (waited > 0) { waited--; return; }
        if (step()) waited = pace.asInt();
    }

    /** One block placed or cleared towards the target power; true when one actually landed. */
    public boolean step() {
        int now = currentPower(), want = target.power();
        if (now == want) return false;
        if (now > want) {
            // Work in shelves, not power: above fifteen the power does not move until the count does.
            BlockPos gap = gapToBlock(shelvesReaching() - want);
            if (gap == null) return false;
            if (BlockUtil.findPlaceableBlock() < 0) {
                InkyClient.NOTIFICATIONS.push("EnchantForge: no block in your hotbar to fill the gaps with", false);
                return false;
            }
            if (!BlockUtil.placeLegit(gap, 70)) return false;
            ourBlocks.add(gap);
            InkyClient.NOTIFICATIONS.push("EnchantForge: power " + currentPower() + ", aiming for " + want, false);
            return true;
        }
        // Take one of ours back out to let its shelves count again.
        for (BlockPos gap : new ArrayList<>(ourBlocks)) {
            if (mc.level.getBlockState(gap).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER)) { ourBlocks.remove(gap); continue; }
            mc.gameMode.startDestroyBlock(gap, net.minecraft.core.Direction.UP);
            mc.gameMode.continueDestroyBlock(gap, net.minecraft.core.Direction.UP);
            if (mc.level.getBlockState(gap).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER)) {
                ourBlocks.remove(gap);
                return true;
            }
            return false;
        }
        return false;
    }

    /**
     * An open gap worth filling: the one that takes away as many shelves as possible without
     * dropping below what is wanted, so the fewest blocks are placed.
     */
    private BlockPos gapToBlock(int toLose) {
        java.util.Map<BlockPos, Integer> shelvesPerGap = new java.util.LinkedHashMap<>();
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (!EnchantingTableBlock.isValidBookShelf(mc.level, table, offset)) continue;
            shelvesPerGap.merge(table.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2), 1, Integer::sum);
        }
        BlockPos best = null;
        int bestValue = -1;
        for (var entry : shelvesPerGap.entrySet()) {
            if (!BlockUtil.isAir(entry.getKey())) continue;
            int shelves = entry.getValue();
            if (shelves > toLose) continue;              // would drop below what is wanted
            if (shelves > bestValue) { bestValue = shelves; best = entry.getKey(); }
        }
        // Nothing fits exactly: take the smallest bite available and let the next step judge again.
        if (best == null) {
            int fewest = Integer.MAX_VALUE;
            for (var entry : shelvesPerGap.entrySet()) {
                if (!BlockUtil.isAir(entry.getKey())) continue;
                if (entry.getValue() < fewest) { fewest = entry.getValue(); best = entry.getKey(); }
            }
        }
        return best;
    }

    /** For the self-test: aim at a particular power, whatever the goal would have picked. */
    public boolean debugAim(ItemStack stack, EnchantPrediction.Table known, int power) {
        table = findTable();
        replan(stack, known);
        for (Outcome outcome : plan) {
            if (outcome.power() == power) { target = outcome; return true; }
        }
        return false;
    }

    /** For the self-test: the power the table has now. */
    public int debugPower() {
        if (table == null) table = findTable();
        return currentPower();
    }

    // -- The panel ---------------------------------------------------------------------------------

    /** Drawn beside the enchanting window, on the other side from EnchantOracle's panel. */
    public void render(GuiGraphicsExtractor g, net.minecraft.world.inventory.EnchantmentMenu menu, int left, int top) {
        if (!isEnabled() || mc.level == null || mc.player == null) return;
        EnchantOracle oracle = EnchantOracle.INSTANCE;
        ItemStack stack = menu.getSlot(0).getItem();
        var known = oracle == null ? null : oracle.pinned();
        List<String> lines = new ArrayList<>();
        List<Integer> colours = new ArrayList<>();

        if (known == null || stack.isEmpty()) {
            add(lines, colours, known == null ? "Waiting for EnchantOracle to read the table" : "Put an item in", Palette.TEXT_MID);
        } else {
            if (table == null) table = findTable();
            replan(stack, known);
            int now = currentPower();
            add(lines, colours, "Power now " + now + " of " + (now + hiddenByUs()) + " · goal " + goal.getValue().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '), Palette.TEXT_LO);
            if (target == null) {
                add(lines, colours, "No power gives this item anything", Palette.WARN);
            } else {
                add(lines, colours, "Best: power " + target.power() + ", slot " + (target.offer().slot() + 1)
                    + ", " + target.offer().cost() + " levels", Palette.SUCCESS);
                for (EnchantmentInstance e : target.offer().enchantments()) add(lines, colours, "   " + name(e), Palette.TEXT_HI);
                if (target.power() == now) {
                    add(lines, colours, "Ready: click slot " + (target.offer().slot() + 1), Palette.SUCCESS);
                } else {
                    add(lines, colours, "Close this and " + (target.power() < now
                        ? "fill " + target.blocksToPlace() + " gap(s) under the shelves"
                        : "clear the gaps again"), Palette.WARN);
                    if (autoShelves.get()) add(lines, colours, "Auto Bookshelves will do it", Palette.TEXT_MID);
                }
            }
            if (listAll.get()) {
                add(lines, colours, "", Palette.TEXT_LO);
                for (Outcome outcome : plan.stream().limit(12).toList()) {
                    add(lines, colours, "P" + outcome.power() + " s" + (outcome.offer().slot() + 1) + " (" + outcome.offer().cost() + "L): "
                        + String.join(", ", outcome.offer().enchantments().stream().map(EnchantForge::name).toList()),
                        outcome == target ? Palette.SUCCESS : Palette.TEXT_MID);
                }
            }
        }
        draw(g, mc.font, lines, colours, left, top);
    }

    private int hiddenByUs() {
        return ourBlocks.size();
    }

    private static String name(EnchantmentInstance e) {
        return Enchantment.getFullname(e.enchantment(), e.level()).getString().replace(ChatFormatting.GRAY.toString(), "");
    }

    private static void add(List<String> lines, List<Integer> colours, String text, int colour) {
        lines.add(text);
        colours.add(colour);
    }

    private void draw(GuiGraphicsExtractor g, Font font, List<String> lines, List<Integer> colours, int windowLeft, int top) {
        if (lines.isEmpty()) return;
        int w = 0;
        for (String l : lines) w = Math.max(w, Draw.width(font, l));
        w += PAD * 2;
        int h = lines.size() * LINE + PAD * 2;
        int x = windowLeft - w - 6;
        if (x < 2) x = 2;
        int y = Math.max(2, Math.min(top, mc.getWindow().getGuiScaledHeight() - h - 2));
        Draw.shadow(g, x, y, w, h, 6, 5, 0x70000000);
        Draw.round(g, x, y, w, h, 6, 0x50FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 5, 0xF0121218);
        int ly = y + PAD;
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isEmpty()) Draw.str(g, font, lines.get(i), x + PAD, ly, colours.get(i));
            ly += LINE;
        }
    }
}
