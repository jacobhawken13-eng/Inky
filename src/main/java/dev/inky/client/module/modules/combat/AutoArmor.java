package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Equips the best armour available.
 *
 * <p>Shift-clicking only moves armour into an empty slot, so upgrading a worn piece takes two
 * steps: take the old piece off, then put the new one on. The previous version only did the
 * second step and could therefore never replace anything you were already wearing.
 */
public class AutoArmor extends Module {

    private static final EquipmentSlot[] SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
    /** Player inventory menu indices of the armour slots, matching {@link #SLOTS}. */
    private static final int[] ARMOR_MENU_SLOTS = { 5, 6, 7, 8 };

    public final NumberSetting<Integer> delay = register(
        new NumberSetting<>("Delay", "Ticks between equip actions", 4, 1, 20));

    private int cooldown;

    public AutoArmor() {
        super("AutoArmor", "Equips the best armour available", Category.COMBAT);
    }

    @Override protected void onEnable() { cooldown = 0; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.gui.screen() != null) return;
        if (cooldown > 0) { cooldown--; return; }

        var inv = mc.player.getInventory();

        for (int i = 0; i < SLOTS.length; i++) {
            EquipmentSlot slot = SLOTS[i];
            ItemStack current = mc.player.getItemBySlot(slot);
            double currentValue = armorValue(current, slot);

            int bestSlot = -1;
            double bestValue = currentValue;
            for (int s = 0; s < 36; s++) {
                double value = armorValue(inv.getItem(s), slot);
                if (value > bestValue) {
                    bestValue = value;
                    bestSlot = s;
                }
            }
            if (bestSlot == -1) continue;

            if (!current.isEmpty()) {
                if (!hasFreeSlot()) continue; // nowhere to put the old piece
                InventoryUtil.quickMove(ARMOR_MENU_SLOTS[i]);
            } else {
                InventoryUtil.quickMove(InventoryUtil.toScreenSlot(bestSlot));
            }
            cooldown = delay.asInt();
            return; // one inventory action per cycle
        }
    }

    private boolean hasFreeSlot() {
        var inv = mc.player.getInventory();
        for (int s = 0; s < 36; s++) if (inv.getItem(s).isEmpty()) return true;
        return false;
    }

    private static double armorValue(ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty()) return -1;
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.slot() != slot) return -1;

        ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) return 0;
        double value = 0;
        for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
            if (entry.attribute().equals(Attributes.ARMOR)) value += entry.modifier().amount();
            else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)) value += entry.modifier().amount() * 0.5;
        }
        return value;
    }
}
