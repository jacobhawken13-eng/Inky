package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.inky.client.core.CpsTracker;

public class CpsHud extends HudModule {

    public CpsHud() {
        super("CPS", "Clicks per second, left and right", Anchor.TOP_LEFT, 4, 118);
    }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        line(g, font, y(), "CPS &f" + CpsTracker.cps(true) + " &7| &f" + CpsTracker.cps(false), Palette.accent);
    }
}
