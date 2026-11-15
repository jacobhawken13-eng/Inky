package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.EnchantPrediction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows every enchantment an enchanting table would give, before you spend a level.
 *
 * <p>The table's menu sends your enchantment seed to the client, and the seed plus the item decides
 * the three offers completely, so they can be worked out here exactly (see {@link EnchantPrediction}).
 * Vanilla's screen only shows one enchantment per slot and nothing at all about items you have not
 * put in yet.
 *
 * <ul>
 *   <li>The full list for each of the three slots, for the item in the table.</li>
 *   <li>The same for whatever item you hold the mouse over, so you can see what each item in your
 *       inventory would get without putting it in.</li>
 *   <li>How many bookshelves the table counts, read back from the costs the server sent.</li>
 * </ul>
 * Nothing is sent to the server: this is the same arithmetic it does, run on numbers it already
 * gave you.
 */
public class EnchantOracle extends Module {

    public static EnchantOracle INSTANCE;

    public final BooleanSetting hovered = register(new BooleanSetting("Hovered Items",
        "Also predict for the item the mouse is over, so you can compare without putting it in", true));
    public final BooleanSetting showSeed = register(new BooleanSetting("Show Seed",
        "Show the enchantment seed and the bookshelf count the costs imply", false));

    private static final int PAD = 6, LINE = 10;

    public EnchantOracle() {
        super("EnchantOracle", "Shows the full enchantments an enchanting table would give, before you spend a level", Category.PLAYER);
        INSTANCE = this;
    }

    /** One line of the panel. */
    private record Line(String text, int colour) {}

    /** What the server has told us about the table, which is what the seed is worked out from. */
    private record Known(int seenSeed, int c0, int c1, int c2, int e0, int e1, int e2, int l0, int l1, int l2) {
        static Known of(EnchantmentMenu menu) {
            return new Known(menu.getEnchantmentSeed(), menu.costs[0], menu.costs[1], menu.costs[2],
                menu.enchantClue[0], menu.enchantClue[1], menu.enchantClue[2],
                menu.levelClue[0], menu.levelClue[1], menu.levelClue[2]);
        }
    }

    private static final java.util.concurrent.ExecutorService SEED_THREAD =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Inky EnchantOracle seed");
            t.setDaemon(true);
            return t;
        });

    private Known asked;
    private volatile List<EnchantPrediction.Table> tables = List.of();
    private volatile boolean working;

    /** The table once its seed is pinned down, or null while more than one seed still fits. */
    public EnchantPrediction.Table pinned() {
        List<EnchantPrediction.Table> known = tables;
        return known.size() == 1 ? known.getFirst() : null;
    }

    /** True while the seed is still being worked out. */
    public boolean working() {
        return working;
    }

    /**
     * Starts working the seed out when what the server shows has changed. The answer is kept until
     * it changes again, which is only when you enchant something.
     */
    private void update(EnchantmentMenu menu, ItemStack stack) {
        Known now = Known.of(menu);
        if (now.equals(asked)) return;
        // A new seed throws away what was known; the same seed with another item narrows it.
        boolean sameSeed = asked != null && asked.seenSeed() == now.seenSeed() && !tables.isEmpty();
        asked = now;
        if (stack.isEmpty() || !stack.isEnchantable()) return;
        working = true;
        ItemStack copy = stack.copy();
        var access = mc.level.registryAccess();
        List<EnchantPrediction.Table> known = sameSeed ? tables : List.of();
        int[] costs = {now.c0(), now.c1(), now.c2()};
        int[] clueIds = {now.e0(), now.e1(), now.e2()};
        int[] clueLevels = {now.l0(), now.l1(), now.l2()};
        SEED_THREAD.execute(() -> {
            tables = known.isEmpty()
                ? EnchantPrediction.recover(access, copy, now.seenSeed(), costs, clueIds, clueLevels)
                : EnchantPrediction.narrow(access, copy, known, costs, clueIds, clueLevels);
            working = false;
        });
    }

    /** Drawn after the enchanting screen (EnchantmentScreenMixin). */
    public void render(GuiGraphicsExtractor g, EnchantmentScreen screen, EnchantmentMenu menu, Slot hoveredSlot, int left, int top, int width) {
        if (!isEnabled() || mc.level == null) return;
        ItemStack inTable = menu.getSlot(0).getItem();
        update(menu, inTable);

        List<Line> lines = new ArrayList<>();
        if (inTable.isEmpty() || !inTable.isEnchantable()) {
            lines.add(new Line("Put something enchantable in to read the table", Palette.TEXT_MID));
        } else if (working) {
            lines.add(new Line("Working out the table's seed...", Palette.TEXT_MID));
        } else if (tables.isEmpty()) {
            lines.add(new Line("Could not read this table", Palette.WARN));
        } else {
            List<EnchantPrediction.Table> known = tables;
            if (known.size() > 1) {
                // Only what every possible seed agrees on, so nothing shown is ever wrong.
                lines.add(new Line("Swap the item to pin the seed down (" + known.size() + " left)", Palette.WARN));
            } else if (showSeed.get()) {
                lines.add(new Line("Seed " + known.getFirst().seed() + "  ·  " + known.getFirst().bookshelves() + " bookshelves", Palette.TEXT_LO));
            }
            addOffers(lines, inTable, known, inTable.getHoverName().getString());
            if (hovered.get() && hoveredSlot != null) {
                ItemStack stack = hoveredSlot.getItem();
                if (!stack.isEmpty() && stack != inTable && stack.isEnchantable()) {
                    lines.add(new Line("", Palette.TEXT_LO));
                    addOffers(lines, stack, known, stack.getHoverName().getString());
                }
            }
        }
        if (lines.isEmpty()) return;
        draw(g, mc.font, lines, left + width + 6, top, left);
    }

    /** The three offers for one item, as panel lines: only what every possible seed agrees on. */
    private void addOffers(List<Line> lines, ItemStack stack, List<EnchantPrediction.Table> known, String name) {
        if (stack.isEmpty() || !stack.isEnchantable()) {
            lines.add(new Line("Nothing to enchant in the table", Palette.TEXT_MID));
            return;
        }
        lines.add(new Line(name, Palette.TEXT_HI));
        var offers = EnchantPrediction.agreedOffers(mc.level.registryAccess(), stack, known);
        if (offers.isEmpty()) {
            lines.add(new Line(known.size() > 1 ? "  the possible seeds disagree here" : "  no offers at this table", Palette.TEXT_MID));
            return;
        }
        for (var offer : offers) {
            lines.add(new Line("  " + offer.cost() + " levels", Palette.WARN));
            if (offer.enchantments().isEmpty()) {
                lines.add(new Line("    nothing", Palette.TEXT_LO));
                continue;
            }
            for (EnchantmentInstance e : offer.enchantments()) {
                lines.add(new Line("    " + Enchantment.getFullname(e.enchantment(), e.level()).getString().replace(ChatFormatting.GRAY.toString(), ""),
                    e.level() >= e.enchantment().value().getMaxLevel() ? Palette.SUCCESS : Palette.TEXT_MID)); // green at its highest level
            }
        }
    }

    private void draw(GuiGraphicsExtractor g, Font font, List<Line> lines, int x, int y, int windowLeft) {
        int w = 0;
        for (Line l : lines) w = Math.max(w, Draw.width(font, l.text()));
        w += PAD * 2;
        int h = lines.size() * LINE + PAD * 2;
        // Beside the window, or on its other side when there is no room there.
        if (x + w > mc.getWindow().getGuiScaledWidth()) x = Math.max(2, windowLeft - w - 6);
        y = Math.max(2, Math.min(y, mc.getWindow().getGuiScaledHeight() - h - 2));
        Draw.shadow(g, x, y, w, h, 6, 5, 0x70000000);
        Draw.round(g, x, y, w, h, 6, 0x50FFFFFF);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 5, 0xF0121218);
        int ly = y + PAD;
        for (Line l : lines) {
            if (!l.text().isEmpty()) Draw.str(g, font, l.text(), x + PAD, ly, l.colour());
            ly += LINE;
        }
    }
}
