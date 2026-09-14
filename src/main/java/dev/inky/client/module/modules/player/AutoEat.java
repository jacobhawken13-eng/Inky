package dev.inky.client.module.modules.player;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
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

/**
 * Eats automatically when hungry or hurt.
 *
 * <p>As in Meteor's AutoEat, it can trigger on hunger, health, either or both, ranks food by
 * saturation, hunger or both, keeps golden apples for emergencies, and pauses KillAura and
 * AutoCrystal while eating so they do not interrupt the meal.
 */
public class AutoEat extends Module {

    public static AutoEat INSTANCE;

    /** Foods that hurt more than they help. */
    private static final Set<Item> HARMFUL = Set.of(
        Items.PUFFERFISH, Items.SPIDER_EYE, Items.POISONOUS_POTATO,
        Items.ROTTEN_FLESH, Items.CHICKEN, Items.SUSPICIOUS_STEW, Items.CHORUS_FRUIT
    );
    private static final Set<Item> GOLDEN = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE);

    public enum Trigger { HUNGER, HEALTH, EITHER, BOTH }
    public enum Priority { SATURATION, HUNGER, COMBINED }

    public final EnumSetting<Trigger> trigger = register(new EnumSetting<>("Trigger",
        "Eat when hunger is low, health is low, either one, or both", Trigger.HUNGER));
    public final NumberSetting<Integer> hungerThreshold = register(
        new NumberSetting<>("Hunger Threshold", "Eat when the food bar drops below this", 16, 1, 20)
    );
    public final NumberSetting<Float> healthThreshold = register(
        new NumberSetting<>("Health Threshold", "Eat when health drops below this", 10f, 1f, 19f)
    );
    public final EnumSetting<Priority> priority = register(new EnumSetting<>("Food Priority",
        "Pick food with the most saturation, the most hunger, or the best of both", Priority.COMBINED));
    public final BooleanSetting avoidHarmful = register(
        new BooleanSetting("Avoid Harmful", "Never eat poisonous food", true)
    );
    public final BooleanSetting saveGoldenApples = register(
        new BooleanSetting("Save Golden Apples", "Do not eat golden apples", true)
    );
    public final BooleanSetting pauseCombat = register(
        new BooleanSetting("Pause Combat", "Pause KillAura and AutoCrystal while eating", true)
    );

    private boolean eating;
    private int     savedSlot;

    public AutoEat() {
        super("AutoEat", "Eats automatically when hungry or hurt", Category.PLAYER);
        INSTANCE = this;
        hungerThreshold.visibleWhen(() -> trigger.getValue() != Trigger.HEALTH);
        healthThreshold.visibleWhen(() -> trigger.getValue() != Trigger.HUNGER);
    }

    /** True while AutoEat is eating and combat modules should hold off. */
    public static boolean isEating() {
        return INSTANCE != null && INSTANCE.isEnabled() && INSTANCE.eating && INSTANCE.pauseCombat.get();
    }

    private boolean shouldEat() {
        boolean hungry = mc.player.getFoodData().getFoodLevel() < hungerThreshold.asInt();
        boolean hurt = mc.player.getHealth() < healthThreshold.asFloat();
        if (!mc.player.getFoodData().needsFood()) return false; // food cannot be eaten at a full bar
        return switch (trigger.getValue()) {
            case HUNGER -> hungry;
            case HEALTH -> hurt;
            case EITHER -> hungry || hurt;
            case BOTH   -> hungry && hurt;
        };
    }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.options == null) return;
        if (mc.gui.screen() != null) { stopEating(); return; }

        if (!eating) {
            if (!shouldEat()) return;
            int slot = findBestFood();
            if (slot == -1) return; // hotbar only
            savedSlot = mc.player.getInventory().getSelectedSlot();
            InventoryUtil.switchToSlot(slot);
            eating = true;
        }

        // Stop if the food ran out mid-meal. Without this the use key stayed held down forever
        // once the last item was consumed, so the player right-clicked everything in reach.
        if (findBestFood() == -1) { stopEating(); return; }

        mc.options.keyUse.setDown(true);

        if (!mc.player.isUsingItem() && !shouldEat()) stopEating();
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
            if (saveGoldenApples.get() && GOLDEN.contains(stack.getItem())) continue;

            double score = switch (priority.getValue()) {
                case SATURATION -> food.saturation();
                case HUNGER     -> food.nutrition();
                case COMBINED   -> food.nutrition() + food.saturation() * 2.0;
            };
            if (score > bestScore) {
                bestScore = score;
                bestSlot  = i;
            }
        }
        return bestSlot;
    }
}
