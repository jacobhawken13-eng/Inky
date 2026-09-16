package dev.inky.client.module.modules.player;

import dev.inky.client.InkyClient;
import dev.inky.client.core.FishingTracker;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.hud.FishingHud;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Keeps only the treasure from fishing.
 *
 * <p>Nothing can make a server hand out treasure every time. The catch is rolled from the loot
 * table as fish 85, junk 10 and treasure 5, each weight shifted by your luck
 * ({@code weight + quality * luck}). Junk disappears at luck 5, but fish only disappears at luck
 * 85, and luck comes from Luck of the Sea (3 at most) plus the Luck effect, which cannot be
 * brewed in survival. The server reads the rod and your attributes itself, so a client cannot
 * raise either.
 *
 * <p>What it can do is everything around the roll: throw the fish and junk back as they come up,
 * keep the best Luck of the Sea rod in your hand, and tell you when your bobber is somewhere
 * treasure cannot appear at all (see FishingInfo's open-water line).
 */
public class TreasureFishing extends Module {

    public static TreasureFishing INSTANCE;

    public final BooleanSetting dropJunk = register(new BooleanSetting("Drop Junk",
        "Throw back lily pads, bones, string, bowls and the rest as they are caught", true));
    public final BooleanSetting dropFish = register(new BooleanSetting("Drop Fish",
        "Throw back cod, salmon, pufferfish and tropical fish too", false));
    public final BooleanSetting bestRod = register(new BooleanSetting("Best Rod",
        "Hold the hotbar rod with the highest Luck of the Sea before casting", true));
    public final BooleanSetting warnClosedWater = register(new BooleanSetting("Open Water Warning",
        "Say so once when your bobber sits where treasure cannot appear", true));

    private int dropped;
    private boolean warned;

    public TreasureFishing() {
        super("TreasureFishing", "Throws back everything that is not fishing treasure and keeps your best rod in hand", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        dropped = 0;
        warned = false;
    }

    public int dropped() { return dropped; }

    @Override
    public String getInfo() {
        return dropped == 0 ? null : dropped + " thrown back";
    }

    public void onEvent(TickEvent event) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;

        // Give the catch a moment to reach your inventory before looking for it.
        if (FishingTracker.ticksSinceCatch() == 10) throwBack(p, FishingTracker.lastStack(), FishingTracker.lastKind());

        if (p.fishing == null && bestRod.get()) swapToBestRod(p);

        if (warnClosedWater.get() && p.fishing != null && FishingHud.INSTANCE != null) {
            Boolean open = FishingHud.INSTANCE.openWater();
            if (Boolean.FALSE.equals(open)) {
                if (!warned) {
                    warned = true;
                    InkyClient.NOTIFICATIONS.push("Not open water: no treasure can be caught here", false);
                }
            } else {
                warned = false;
            }
        }
    }

    /** Throws the stack that was just caught, when its kind is one you do not want. */
    private void throwBack(LocalPlayer p, ItemStack caught, FishingTracker.Kind kind) {
        if (caught.isEmpty() || kind == null) return;
        boolean unwanted = (kind == FishingTracker.Kind.JUNK && dropJunk.get())
                        || (kind == FishingTracker.Kind.FISH && dropFish.get());
        if (!unwanted) return;

        // Only as many as were just caught, so anything you were already carrying stays put.
        int left = Math.max(1, caught.getCount());
        var inv = p.getInventory();
        for (int slot = 0; slot < 36 && left > 0; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, caught)) continue;
            int take = Math.min(left, stack.getCount());
            for (int i = 0; i < take; i++) InventoryUtil.dropOne(InventoryUtil.toScreenSlot(slot));
            dropped += take;
            left -= take;
        }
    }

    private void swapToBestRod(LocalPlayer p) {
        var inv = p.getInventory();
        int selected = inv.getSelectedSlot();
        if (!inv.getItem(selected).is(Items.FISHING_ROD)) return; // only while you are actually fishing
        int best = selected, bestLuck = luckOf(inv.getItem(selected));
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(Items.FISHING_ROD)) continue;
            int luck = luckOf(stack);
            if (luck > bestLuck) { bestLuck = luck; best = i; }
        }
        if (best != selected) InventoryUtil.switchToSlot(best);
    }

    private int luckOf(ItemStack stack) {
        if (stack.isEmpty() || mc.level == null) return -1;
        return mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.LUCK_OF_THE_SEA)
            .map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack))
            .orElse(0);
    }
}
