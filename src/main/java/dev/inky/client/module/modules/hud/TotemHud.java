package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.inky.client.ui.core.Draw;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class TotemHud extends HudModule {

    public TotemHud() {
        super("Totems", "Totem of undying counter", Anchor.BOTTOM_LEFT, 4, -60);
    }

    @Override public int width()  { return 40; }
    @Override public int height() { return 18; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        if (mc.player == null) return;

        int count = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(Items.TOTEM_OF_UNDYING)) count += s.getCount();
        }

        g.item(new ItemStack(Items.TOTEM_OF_UNDYING), x(), y());
        Draw.str(g, font, "x" + count, x() + 19, y() + 5, count > 0 ? 0xFFFFD700 : Palette.DANGER);
    }
}
