package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.core.SessionTracker;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.Interface;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.ui.core.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The watermark bar (top left) and the enabled-module list (top right).
 *
 * <p>Both are panels drawn in HUD units, styled by the active {@link Theme}. The module list is
 * right-aligned, longest first, and comes in three shapes: separate glass rows with a category
 * colour bar, a joined strip with an accent bar on the right, or rows with a bar on the left.
 * Rows slide and fade in and out with frame-rate independent easing.
 */
public final class ArrayListHud {

    private static final int MARGIN = 6;

    private ArrayListHud() {}

    public static void render(GuiGraphicsExtractor g, Font font) {
        Interface ui = Interface.INSTANCE;
        if (ui == null || ui.watermark.get()) watermark(g, font, ui);
        if (ui == null || ui.moduleList.get()) moduleList(g, font, ui);
    }

    /** A themed panel: soft shadow, glass fill, and a hairline edge on square themes. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int r) {
        Draw.shadow(g, x, y, w, h, r, 6, Palette.HUD_SHADOW);
        Draw.round(g, x, y, w, h, r, Palette.GLASS);
        if (Palette.radiusScale < 0.6f) Draw.border(g, x, y, w, h, Palette.OUTLINE);
    }

    // -- Watermark -----------------------------------------------------------------

    private static void watermark(GuiGraphicsExtractor g, Font font, Interface ui) {
        Minecraft mc = Minecraft.getInstance();
        Theme.Spec th = Palette.theme.spec;

        List<String[]> stats = new ArrayList<>();
        if (ui == null || ui.showFps.get()) stats.add(new String[] { String.valueOf(mc.getFps()), "fps" });
        if (ui == null || ui.showPing.get()) {
            int ping = ping(mc);
            if (ping >= 0) stats.add(new String[] { String.valueOf(ping), "ms" });
        }
        if (ui == null || ui.showTime.get()) stats.add(new String[] { SessionTracker.uptimeString(), "" });

        String brandA = th.prompt ? "inky@client" : "INKY";
        String brandB = th.prompt ? ":~$" : "CLIENT";
        int brandGap = th.prompt ? 0 : 4;

        int h = 20, padX = 9;
        int brandW = Draw.width(font, brandA, Draw.Face.BOLD) + brandGap + Draw.width(font, brandB, Draw.Face.BOLD);
        int w = padX + 4 + brandW;
        int[] statW = new int[stats.size()];
        for (int i = 0; i < stats.size(); i++) {
            String[] s = stats.get(i);
            statW[i] = Draw.width(font, s[0]) + (s[1].isEmpty() ? 0 : 3 + Draw.width(font, s[1], Draw.Face.SM));
            w += 17 + statW[i];
        }
        w += padX;

        int x = MARGIN, y = MARGIN;
        panel(g, x, y, w, h, 7);
        if (th.header == Theme.Header.PLAIN) {
            Draw.round(g, x + 5, y + 6, 2, h - 12, 1, Palette.accent);
        } else {
            // Themed bars: a gradient underline, kept clear of the rounded corners.
            int inset = Math.max(1, Math.round(7 * Palette.radiusScale));
            Draw.hgradient(g, x + inset, y + h - 2, x + w - inset, y + h - 1, Palette.accent, Palette.accent2);
            Draw.round(g, x + 5, y + 6, 2, h - 12, 1, Palette.accent);
        }

        int ty = y + (h - 8) / 2;
        int cx = x + padX + 4;
        Draw.str(g, font, brandA, cx, ty, Palette.accent, Draw.Face.BOLD);
        cx += Draw.width(font, brandA, Draw.Face.BOLD) + brandGap;
        Draw.str(g, font, brandB, cx, ty, th.prompt ? Palette.TEXT_MID : Palette.TEXT_HI, Draw.Face.BOLD);
        cx += Draw.width(font, brandB, Draw.Face.BOLD);

        for (int i = 0; i < stats.size(); i++) {
            cx += 8;
            Draw.fill(g, cx, y + 6, cx + 1, y + h - 6, Palette.OUTLINE);
            cx += 9;
            String[] s = stats.get(i);
            Draw.str(g, font, s[0], cx, ty, Palette.TEXT_HI);
            if (!s[1].isEmpty()) {
                Draw.str(g, font, s[1], cx + Draw.width(font, s[0]) + 3, ty + 1, Palette.TEXT_LO, Draw.Face.SM);
            }
            cx += statW[i];
        }
    }

    private static int ping(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) return -1;
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
    }

    // -- Module list ---------------------------------------------------------------

    private record Row(Module module, String name, String info, int width, float t) {}

    private static void moduleList(GuiGraphicsExtractor g, Font font, Interface ui) {
        boolean showInfo = ui == null || ui.listInfo.get();
        Theme.Spec th = Palette.theme.spec;

        List<Row> rows = new ArrayList<>();
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) {
            if (m.getCategory() == Category.HUD || m instanceof Interface) continue;
            float t = Anim.to("hud" + m.getName(), m.isEnabled() ? 1f : 0f, Anim.MEDIUM);
            if (t < 0.01f) continue;
            String info = showInfo ? m.getInfo() : null;
            int w = Draw.width(font, m.getName()) + (info == null ? 0 : 5 + Draw.width(font, info, Draw.Face.SM));
            rows.add(new Row(m, m.getName(), info, w, Palette.clamp01(t)));
        }
        if (rows.isEmpty()) return;
        rows.sort(Comparator.comparingInt(Row::width).reversed());

        Theme.HudList style = th.hudList;
        int right = HudLayer.width() - MARGIN;
        int rowH = style == Theme.HudList.GLASS ? 16 : 14;
        int gap = switch (style) { case GLASS -> 2; case STRIP -> 0; case SIDEBAR -> 1; };
        float y = MARGIN;
        int n = rows.size();

        for (int i = 0; i < n; i++) {
            Row row = rows.get(i);
            float e = Anim.easeOutCubic(row.t());
            int w = row.width() + 18;
            int x = right - w + Math.round((1f - e) * (w + MARGIN + 4));
            int iy = Math.round(y);
            // Gradient themes shade the bars down the list; others use the category or accent colour.
            float pos = n <= 1 ? 0f : i / (float) (n - 1);
            int bar = th.gradient ? Palette.blend(Palette.accent, Palette.accent2, pos)
                    : (style == Theme.HudList.GLASS ? row.module().getCategory().getColor() : Palette.accent);

            float outer = Draw.opacity();
            Draw.setOpacity(outer * e);
            int tx;
            switch (style) {
                case GLASS -> {
                    Draw.round(g, x, iy, w, rowH, 5, Palette.GLASS);
                    Draw.round(g, x + w - 5, iy + 4, 2, rowH - 8, 1, bar);
                    tx = x + 8;
                }
                case STRIP -> {
                    Draw.fill(g, x, iy, x + w, iy + rowH, Palette.GLASS);
                    if (th.glow > 0f) Draw.shadow(g, x + w - 2, iy, 2, rowH, 0, 4, Palette.alpha(bar, 0.45f));
                    Draw.fill(g, x + w - 2, iy, x + w, iy + rowH, bar);
                    tx = x + 7;
                }
                default -> {
                    Draw.fill(g, x, iy, x + w, iy + rowH, Palette.GLASS);
                    Draw.fill(g, x, iy, x + 2, iy + rowH, bar);
                    tx = x + 8;
                }
            }

            int ty = iy + (rowH - 8) / 2;
            Draw.str(g, font, row.name(), tx, ty, Palette.TEXT_HI);
            if (row.info() != null) {
                Draw.str(g, font, row.info(), tx + Draw.width(font, row.name()) + 5, ty + 1, Palette.TEXT_LO, Draw.Face.SM);
            }
            Draw.setOpacity(outer);

            y += (rowH + gap) * e;
        }
    }
}
