package dev.inky.client.module.modules.hud;

import dev.inky.client.module.HudModule;
import dev.inky.client.module.modules.render.Reveal;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * What Reveal found: who is spectating, who is probably hidden and why, and what someone you
 * cannot see did near you in the last minute. Each line says the reason in words, so a weak guess
 * never looks like a sure thing. Needs Reveal on.
 */
public class HiddenPlayersHud extends HudModule {

    private static final int MAX_SUSPECTS = 4, MAX_UNSEEN = 2;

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

        List<Reveal.Suspect> suspects = reveal.shownSuspects();
        for (int i = 0; i < Math.min(MAX_SUSPECTS, suspects.size()); i++) {
            Reveal.Suspect s = suspects.get(i);
            Reveal.Clue best = s.best();
            StringBuilder line = new StringBuilder("Hidden &f").append(s.name());
            if (s.rank() != null) line.append(" &c").append(s.rank());
            line.append(" &7").append(best.text());
            BlockPos at = s.lastPos();
            if (at != null) line.append(" &f").append(where(at));
            line.append(" &8").append(ago(best.time()));
            if (s.clues().size() > 1) line.append(" &8+").append(s.clues().size() - 1);
            yy = line(g, font, yy, line.toString(), Palette.accent);
        }
        if (suspects.size() > MAX_SUSPECTS) yy = line(g, font, yy, "&8and " + (suspects.size() - MAX_SUSPECTS) + " more", Palette.accent);

        List<Reveal.Ghost> unseen = reveal.recentGhosts();
        for (int i = 0; i < Math.min(MAX_UNSEEN, unseen.size()); i++) {
            Reveal.Ghost gh = unseen.get(i);
            String what = gh.what().startsWith("someone ") ? gh.what().substring(8) : gh.what();
            yy = line(g, font, yy, "Unseen &f" + what + " &7" + where(gh.pos()) + " &8" + ago(gh.time()), Palette.accent);
        }

        if (reveal.listNote() != null) yy = line(g, font, yy, "Count &f" + reveal.listNote(), Palette.accent);
        else if (reveal.networkNote() != null) line(g, font, yy, "&8" + reveal.networkNote(), Palette.accent);
    }

    /** Distance and compass direction from you, "12m NE". */
    private static String where(BlockPos pos) {
        var p = Minecraft.getInstance().player;
        if (p == null) return pos.getX() + " " + pos.getY() + " " + pos.getZ();
        double dx = pos.getX() + 0.5 - p.getX(), dz = pos.getZ() + 0.5 - p.getZ();
        int d = (int) Math.round(Math.sqrt(dx * dx + dz * dz + Math.pow(pos.getY() - p.getY(), 2)));
        String[] dirs = { "S", "SW", "W", "NW", "N", "NE", "E", "SE" };
        double angle = Math.toDegrees(Math.atan2(-dx, dz));
        int i = (int) Math.floorMod(Math.round(angle / 45.0), 8L);
        return d + "m " + dirs[i];
    }

    private static String ago(long time) {
        long s = Math.max(0, (System.currentTimeMillis() - time) / 1000);
        return s < 60 ? s + "s" : s < 3600 ? (s / 60) + "m" : (s / 3600) + "h";
    }
}
