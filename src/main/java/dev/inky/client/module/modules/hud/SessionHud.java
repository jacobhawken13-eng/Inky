package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.inky.client.core.SessionTracker;

public class SessionHud extends HudModule {

    public SessionHud() {
        super("Session", "Uptime and kills this session", Anchor.TOP_LEFT, 4, 146);
    }

    @Override public int height() { return 22; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        int yy = line(g, font, y(), "Uptime &f" + SessionTracker.uptimeString(), Palette.accent);
        line(g, font, yy, "Kills &f" + SessionTracker.getKills(), Palette.accent);
    }
}
