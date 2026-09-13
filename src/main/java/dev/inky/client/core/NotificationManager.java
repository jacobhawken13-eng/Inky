package dev.inky.client.core;

import dev.inky.client.ui.ArrayListHud;
import dev.inky.client.ui.HudLayer;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Toast notifications, bottom right, drawn in HUD units as glass cards that slide in, stack,
 * and fade out with a thin lifetime bar.
 */
public class NotificationManager {

    public static NotificationManager INSTANCE;

    private static final long LIFETIME = 2600;
    private static final int  MAX      = 5;

    private record Note(String text, int accent, long born) {}

    private final List<Note> notes = new ArrayList<>();

    public NotificationManager() {
        INSTANCE = this;
    }

    public void push(String text, boolean positive) {
        notes.add(new Note(text, positive ? Palette.accent : Palette.DANGER, System.currentTimeMillis()));
        while (notes.size() > MAX) notes.remove(0);
    }

    public void render(GuiGraphicsExtractor g, Font font) {
        if (notes.isEmpty()) return;
        long now = System.currentTimeMillis();

        int right = HudLayer.width() - 6;
        float y = HudLayer.height() - 44;

        for (int i = notes.size() - 1; i >= 0; i--) {
            Note n = notes.get(i);
            long age = now - n.born();
            if (age > LIFETIME) { notes.remove(i); continue; }

            float in  = Anim.easeOutCubic(Math.min(1f, age / 220f));
            float out = age > LIFETIME - 300 ? (LIFETIME - age) / 300f : 1f;
            float vis = Palette.clamp01(Math.min(in, out));

            int h = 22;
            int w = Draw.width(font, n.text()) + 30;
            int x = right - w + Math.round((1f - in) * (w + 12));
            y -= h + 4;
            int iy = Math.round(y);

            float outer = Draw.opacity();
            Draw.setOpacity(outer * vis);
            ArrayListHud.panel(g, x, iy, w, h, 7);
            Draw.dot(g, x + 9, iy + (h - 6) / 2, 6, n.accent());
            Draw.str(g, font, n.text(), x + 21, iy + (h - 8) / 2, Palette.TEXT_HI);

            float life = Palette.clamp01(1f - (float) age / LIFETIME);
            int barW = Math.round((w - 16) * life);
            if (barW > 2) Draw.round(g, x + 8, iy + h - 3, barW, 2, 1, Palette.alpha(n.accent(), 0.7f));
            Draw.setOpacity(outer);
        }
    }
}
