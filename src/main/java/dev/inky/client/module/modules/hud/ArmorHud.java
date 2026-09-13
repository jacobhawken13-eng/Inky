package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public class ArmorHud extends HudModule {

    public ArmorHud() {
        super("ArmorHUD", "Equipped armour and durability", Anchor.BOTTOM_CENTER, 0, -60);
    }

    @Override public int width()  { return 76; }
    @Override public int height() { return 18; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;
        // Boots to helmet, left to right.
        EquipmentSlot[] slots = { EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD };
        int i = 0;
        for (EquipmentSlot slot : slots) {
            ItemStack stack = mc.player.getItemBySlot(slot);
            int ix = x() + i * 18;
            if (!stack.isEmpty()) {
                g.item(stack, ix, y());
                g.itemDecorations(font, stack, ix, y());
            }
            i++;
        }
    }
}
