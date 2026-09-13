package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public class FpsHud extends HudModule {

    public FpsHud() {
        super("FPS", "Frames per second", Anchor.TOP_LEFT, 4, 90);
    }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        line(g, font, y(), "FPS &f" + mc.getFps(), Palette.accent);
    }
}
