package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.module.modules.render.Reveal;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** What Reveal found: who is spectating and who is probably vanished. Needs Reveal on. */
public class HiddenPlayersHud extends HudModule {

    public HiddenPlayersHud() {
        super("Hidden Players", "Spectators and vanished players found by Reveal", Anchor.TOP_RIGHT, -4, 140);
    }

    @Override public int height() { return 16; }

    @Override
    public void renderHud(GuiGraphicsExtractor g, Font font) {
        Reveal reveal = Reveal.INSTANCE;
        if (reveal == null || !reveal.isEnabled()) return;
        int yy = y();
        for (String name : reveal.spectators()) yy = line(g, font, yy, "Spectating &f" + name, Palette.accent);
        for (Reveal.Suspect s : reveal.suspects()) {
            yy = line(g, font, yy, "Vanished? &f" + s.name() + (s.rank() != null ? " &c" + s.rank() : "") + " &7" + s.clues().size() + (s.clues().size() == 1 ? " clue" : " clues"), Palette.accent);
        }
        if (reveal.listNote() != null) line(g, font, yy, reveal.listNote(), Palette.accent);
    }
}
