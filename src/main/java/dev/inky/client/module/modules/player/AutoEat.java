package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Set;

public class AutoEat extends Module {

    /** Foods that hurt more than they help. */
    private static final Set<Item> HARMFUL = Set.of(
        Items.PUFFERFISH, Items.SPIDER_EYE, Items.POISONOUS_POTATO,
        Items.ROTTEN_FLESH, Items.CHICKEN, Items.SUSPICIOUS_STEW, Items.CHORUS_FRUIT
    );

    public final NumberSetting<Integer> hungerThreshold = register(
        new NumberSetting<>("Hunger Threshold", "Eat when the food bar drops below this", 16, 1, 20)
    );
    public final BooleanSetting bestFood = register(
        new BooleanSetting("Best Food", "Prefer the highest nutrition and saturation", true)
    );
    public final BooleanSetting avoidHarmful = register(
        new BooleanSetting("Avoid Harmful", "Never eat poisonous food", true)
    );

    private boolean eating;
    private int     savedSlot;

    public AutoEat() {
        super("AutoEat", "Eats automatically when hungry", Category.PLAYER);
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.options == null) return;
        if (mc.gui.screen() != null) { stopEating(); return; }

        int hunger = mc.player.getFoodData().getFoodLevel();

        if (!eating) {
            if (hunger >= hungerThreshold.asInt()) return;
            int slot = findBestFood();
            if (slot == -1 || slot >= 9) return; // hotbar only
            savedSlot = mc.player.getInventory().getSelectedSlot();
            InventoryUtil.switchToSlot(slot);
            eating = true;
        }

        // Stop if the food ran out mid-meal. Without this the use key stayed held down forever
        // once the last item was consumed, so the player right-clicked everything in reach.
        if (findBestFood() == -1) { stopEating(); return; }

        mc.options.keyUse.setDown(true);

        if (!mc.player.isUsingItem() && hunger >= hungerThreshold.asInt()) stopEating();
    }

    @Override
    protected void onDisable() { stopEating(); }

    private void stopEating() {
        if (!eating) return;
        eating = false;
        if (mc.options != null) mc.options.keyUse.setDown(false);
        InventoryUtil.switchToSlot(savedSlot);
    }

    private int findBestFood() {
        if (mc.player == null) return -1;
        int    bestSlot  = -1;
        double bestScore = -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            FoodProperties food = stack.get(DataComponents.FOOD);
            if (food == null) continue;
            if (avoidHarmful.get() && HARMFUL.contains(stack.getItem())) continue;

            double score = food.nutrition() + food.saturation() * 2.0;
            if (!bestFood.get()) return i;
            if (score > bestScore) {
                bestScore = score;
                bestSlot  = i;
            }
        }
        return bestSlot;
    }
}
