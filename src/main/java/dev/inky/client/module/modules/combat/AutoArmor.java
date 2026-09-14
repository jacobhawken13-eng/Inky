package dev.inky.client.module.modules.combat;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.util.InventoryUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Equips the best armour available.
 *
 * <p>Shift-clicking only moves armour into an empty slot, so upgrading a worn piece takes two
 * steps: take the old piece off, then put the new one on.
 *
 * <p>Scoring follows Meteor's AutoArmor: armour and toughness first, then enchantments, with your
 * preferred protection type weighted highest, Blast Protection optionally preferred on leggings,
 * and Curse of Binding avoided. It can leave a worn elytra alone and take off pieces that are about
 * to break.
 */
public class AutoArmor extends Module {

    private static final EquipmentSlot[] SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };
    /** Player inventory menu indices of the armour slots, matching {@link #SLOTS}. */
    private static final int[] ARMOR_MENU_SLOTS = { 5, 6, 7, 8 };

    public enum Protection { PROTECTION, BLAST_PROTECTION, FIRE_PROTECTION, PROJECTILE_PROTECTION }

    public final NumberSetting<Integer> delay = register(
        new NumberSetting<>("Delay", "Ticks between equip actions", 4, 1, 20));
    public final EnumSetting<Protection> preferred = register(new EnumSetting<>("Preferred Protection",
        "The protection enchantment that counts most", Protection.PROTECTION));
    public final BooleanSetting blastLeggings = register(new BooleanSetting("Blast Leggings",
        "Prefer Blast Protection on leggings whatever the preferred protection", true));
    public final BooleanSetting ignoreElytra = register(new BooleanSetting("Ignore Elytra",
        "Never swap out an elytra you are wearing", true));
    public final BooleanSetting avoidBinding = register(new BooleanSetting("Avoid Binding",
        "Never put on armour with Curse of Binding", true));
    public final BooleanSetting antiBreak = register(new BooleanSetting("Anti Break",
        "Take armour off before it breaks", false));
    public final NumberSetting<Integer> breakDurability = register(new NumberSetting<>("Break Durability",
        "Uses left at which Anti Break takes a piece off", 10, 1, 50));

    private int cooldown;

    public AutoArmor() {
        super("AutoArmor", "Equips the best armour available", Category.COMBAT);
        breakDurability.visibleWhen(antiBreak::get);
    }

    @Override protected void onEnable() { cooldown = 0; }

    public void onEvent(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gui.screen() != null) return;
        if (cooldown > 0) { cooldown--; return; }

        var inv = mc.player.getInventory();

        for (int i = 0; i < SLOTS.length; i++) {
            EquipmentSlot slot = SLOTS[i];
            ItemStack current = mc.player.getItemBySlot(slot);
            if (slot == EquipmentSlot.CHEST && ignoreElytra.get() && current.is(Items.ELYTRA)) continue;
            // Curse of Binding cannot be taken off, so there is nothing to do for that slot.
            if (!current.isEmpty() && level(current, Enchantments.BINDING_CURSE) > 0) continue;

            if (antiBreak.get() && nearlyBroken(current) && hasFreeSlot()) {
                InventoryUtil.quickMove(ARMOR_MENU_SLOTS[i]);
                cooldown = delay.asInt();
                return;
            }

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

    private boolean nearlyBroken(ItemStack stack) {
        return !stack.isEmpty() && stack.isDamageableItem()
            && stack.getMaxDamage() - stack.getDamageValue() <= breakDurability.asInt();
    }

    private int level(ItemStack stack, ResourceKey<Enchantment> key) {
        return mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
            .map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack))
            .orElse(0);
    }

    private double armorValue(ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty()) return -1;
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.slot() != slot) return -1;
        if (avoidBinding.get() && level(stack, Enchantments.BINDING_CURSE) > 0) return -1;
        if (antiBreak.get() && nearlyBroken(stack)) return -1;

        double value = 0;
        ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers != null) {
            for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().equals(Attributes.ARMOR)) value += entry.modifier().amount() * 10;
                else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)) value += entry.modifier().amount() * 5;
            }
        }

        Protection prefer = slot == EquipmentSlot.LEGS && blastLeggings.get() ? Protection.BLAST_PROTECTION : preferred.getValue();
        value += level(stack, Enchantments.PROTECTION) * (prefer == Protection.PROTECTION ? 3 : 1);
        value += level(stack, Enchantments.BLAST_PROTECTION) * (prefer == Protection.BLAST_PROTECTION ? 3 : 1);
        value += level(stack, Enchantments.FIRE_PROTECTION) * (prefer == Protection.FIRE_PROTECTION ? 3 : 1);
        value += level(stack, Enchantments.PROJECTILE_PROTECTION) * (prefer == Protection.PROJECTILE_PROTECTION ? 3 : 1);
        value += level(stack, Enchantments.UNBREAKING);
        value += level(stack, Enchantments.MENDING) * 2;
        return value;
    }
}
