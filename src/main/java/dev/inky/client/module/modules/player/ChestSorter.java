package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Sorts the open chest, barrel, ender chest or shulker box when its Sort button is pressed.
 *
 * <p>Every tick the plan is recomputed from the menu's actual contents, and each move is a
 * complete pick-up/place sequence that finishes with an empty cursor. A lagging or rejected
 * click therefore can never leave the sort half-applied: the next tick just sees the real state
 * and continues from there.
 */
public class ChestSorter extends Module {

    public enum Order { NAME, ID, COUNT }

    public final EnumSetting<Order> order = register(
        new EnumSetting<>("Order", "How items are ordered", Order.NAME)
    );
    public final BooleanSetting mergeStacks = register(
        new BooleanSetting("Merge Stacks", "Combine partial stacks of the same item first", true)
    );
    public final NumberSetting<Integer> movesPerTick = register(
        new NumberSetting<>("Moves Per Tick", "Item moves per tick; lower is safer on strict servers", 2, 1, 20)
    );
    public final NumberSetting<Integer> delayTicks = register(
        new NumberSetting<>("Delay", "Ticks to wait between batches of moves", 0, 0, 10)
    );
    public final BooleanSetting autoSort = register(
        new BooleanSetting("Auto Sort", "Sort automatically whenever a container opens", false)
    );

    /** Container id being sorted, or -1 when idle. */
    private int sortingId = -1;
    private int wait;
    private int safety;

    public ChestSorter() {
        super("ChestSorter", "Adds a Sort button to chests, barrels and shulker boxes", Category.PLAYER);
        enable();
    }

    /** True for menus whose top section is a plain item container this can sort. */
    public static boolean isSortable(AbstractContainerMenu menu) {
        return menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu;
    }

    public boolean isSorting() {
        return sortingId != -1 && mc.player != null && mc.player.containerMenu.containerId == sortingId;
    }

    public void startSort() {
        if (mc.player == null || !isSortable(mc.player.containerMenu)) return;
        sortingId = mc.player.containerMenu.containerId;
        wait = 0;
        safety = 0;
    }

    @Override
    protected void onDisable() { sortingId = -1; }

    @Override
    public void onWorldChanged() { sortingId = -1; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.gameMode == null) return;
        AbstractContainerMenu menu = mc.player.containerMenu;
        if (sortingId == -1 || menu.containerId != sortingId || !isSortable(menu)) { sortingId = -1; return; }
        // Something the player is dragging would be dropped into the chest by our clicks.
        if (!menu.getCarried().isEmpty()) return;
        if (wait > 0) { wait--; return; }

        int size = containerSize(menu);
        for (int i = 0; i < movesPerTick.asInt(); i++) {
            if (!step(menu, size) || ++safety > size * 4) {
                sortingId = -1;
                return;
            }
        }
        wait = delayTicks.asInt();
    }

    private static int containerSize(AbstractContainerMenu menu) {
        return menu instanceof ChestMenu chest ? chest.getRowCount() * 9 : 27;
    }

    /** Performs one move toward the sorted layout. Returns false once nothing is left to do. */
    private boolean step(AbstractContainerMenu menu, int size) {
        List<ItemStack> current = new ArrayList<>(size);
        for (int i = 0; i < size; i++) current.add(menu.getSlot(i).getItem());

        if (mergeStacks.get()) {
            for (int target = 0; target < size; target++) {
                ItemStack t = current.get(target);
                if (t.isEmpty() || t.getCount() >= t.getMaxStackSize()) continue;
                for (int source = size - 1; source > target; source--) {
                    ItemStack s = current.get(source);
                    if (s.isEmpty() || !ItemStack.isSameItemSameComponents(t, s)) continue;
                    move(menu, source, target);
                    return true;
                }
            }
        }

        List<ItemStack> sorted = new ArrayList<>();
        for (ItemStack stack : current) if (!stack.isEmpty()) sorted.add(stack);
        sorted.sort(comparator());

        for (int p = 0; p < size; p++) {
            ItemStack want = p < sorted.size() ? sorted.get(p) : ItemStack.EMPTY;
            ItemStack have = current.get(p);
            if (matches(have, want)) continue;
            if (want.isEmpty()) return false; // only empty slots remain past the sorted items
            for (int q = p + 1; q < size; q++) {
                if (!matches(current.get(q), want) || matches(current.get(q), have)) continue;
                move(menu, q, p);
                return true;
            }
            return false; // no source found: contents changed under us, stop rather than thrash
        }
        return false;
    }

    /** Picks up {@code from}, places it on {@code to}, and returns whatever was displaced. */
    private void move(AbstractContainerMenu menu, int from, int to) {
        InventoryUtil.clickSlot(from);
        InventoryUtil.clickSlot(to);
        if (!menu.getCarried().isEmpty()) InventoryUtil.clickSlot(from);
    }

    private static boolean matches(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) return a.isEmpty() == b.isEmpty();
        return a.getCount() == b.getCount() && ItemStack.isSameItemSameComponents(a, b);
    }

    private Comparator<ItemStack> comparator() {
        Comparator<ItemStack> byId = Comparator.comparing(s -> String.valueOf(BuiltInRegistries.ITEM.getKey(s.getItem())));
        Comparator<ItemStack> byName = Comparator.comparing(s -> s.getHoverName().getString().toLowerCase(Locale.ROOT));
        Comparator<ItemStack> byCount = Comparator.comparingInt(ItemStack::getCount).reversed();
        Comparator<ItemStack> primary = switch (order.getValue()) {
            case NAME  -> byName.thenComparing(byId);
            case ID    -> byId.thenComparing(byName);
            case COUNT -> byCount.thenComparing(byName).thenComparing(byId);
        };
        // Larger stacks first within a kind, then a stable tiebreak on components so identical
        // items with different data (enchants, names) keep a deterministic order.
        return primary.thenComparing(byCount).thenComparing(s -> s.getComponentsPatch().toString());
    }
}
