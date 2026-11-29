package dev.inky.client.ui;

import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.util.WorldToScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Labels pinned to places in the world that never pile up on each other.
 *
 * <p>Each tag is one compact card: a score chip, a title, the distance, and an optional second
 * line saying why. The most important tags are placed first at their anchor; a later tag that
 * would cover one already placed tries a slot above or below, and if those are taken it shrinks to
 * a small dot at its anchor instead of drawing over the others. A thin stem joins a moved tag to
 * the place it belongs to. Drawn from the HUD layer, in GUI units.
 */
public final class WorldTags {

    /** One tag. {@code priority} decides who keeps the best spot; {@code chip} may be null. */
    public record Tag(Vec3 anchor, String chip, int chipColor, String title, String detail, int accent, double priority) {}

    private static final int H1 = 14, H2 = 24, PAD = 5, GAP = 5;

    private WorldTags() {}

    /** Draws up to {@code max} tags. Call between nothing else: it sets and restores the UI scale. */
    public static void draw(GuiGraphicsExtractor g, List<Tag> tags, int max) {
        if (tags.isEmpty() || !WorldToScreen.begin()) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        Vec3 cam = WorldToScreen.cameraPos();

        record Placed(Tag tag, WorldToScreen.Point pt, double dist, float scale) {}
        List<Placed> todo = new ArrayList<>();
        for (Tag t : tags) {
            WorldToScreen.Point pt = WorldToScreen.project(t.anchor().x, t.anchor().y, t.anchor().z);
            if (pt == null) continue;
            double dist = Math.sqrt(cam.distanceToSqr(t.anchor()));
            float scale = 1f - 0.25f * (float) Math.max(0, Math.min(1, (dist - 16) / 96));
            todo.add(new Placed(t, pt, dist, scale));
        }
        // Most important first; among equals, nearer first.
        todo.sort(Comparator.comparingDouble((Placed p) -> -p.tag().priority()).thenComparingDouble(Placed::dist));

        float prevScale = Draw.currentPixelScale() / Draw.guiScale();
        List<float[]> taken = new ArrayList<>();
        List<Runnable> cards = new ArrayList<>(), dots = new ArrayList<>();
        int shown = 0;
        try {
            for (Placed p : todo) {
                Tag t = p.tag();
                int w = width(font, t, p.dist());
                int h = t.detail() == null ? H1 : H2;
                float sw = w * p.scale(), sh = h * p.scale();
                float ax = p.pt().x(), ay = p.pt().y();
                Float placedY = null;
                if (shown < max) {
                    float[] tries = { ay - sh - 4, ay - 2 * sh - 8, ay + 6, ay - 3 * sh - 12 };
                    for (float ty : tries) {
                        float tx = ax - sw / 2;
                        if (free(taken, tx, ty, sw, sh)) { placedY = ty; break; }
                    }
                }
                if (placedY == null) {
                    dots.add(() -> dot(g, ax, ay, t.accent()));
                    continue;
                }
                shown++;
                float tx = ax - sw / 2, ty = placedY;
                taken.add(new float[] { tx - 2, ty - 2, sw + 4, sh + 4 });
                boolean moved = Math.abs(ty - (ay - sh - 4)) > 0.5f;
                cards.add(() -> card(g, font, t, p.dist(), tx, ty, p.scale(), moved ? ax : Float.NaN, ay));
            }
            dots.forEach(Runnable::run);
            // Least important drawn first, so the best card ends up on top if anything still touches.
            for (int i = cards.size() - 1; i >= 0; i--) cards.get(i).run();
        } finally {
            Draw.setUiScale(prevScale);
        }
    }

    private static boolean free(List<float[]> taken, float x, float y, float w, float h) {
        for (float[] r : taken) {
            if (x < r[0] + r[2] && x + w > r[0] && y < r[1] + r[3] && y + h > r[1]) return false;
        }
        return true;
    }

    public static String distance(double d) {
        return d >= 1000 ? String.format(java.util.Locale.ROOT, "%.1fkm", d / 1000.0) : Math.round(d) + "m";
    }

    private static int chipW(Font font, Tag t) {
        return t.chip() == null ? 0 : Draw.width(font, t.chip(), Draw.Face.BOLD_SM) + 8 + GAP;
    }

    private static int width(Font font, Tag t, double dist) {
        int top = PAD * 2 + chipW(font, t) + Draw.width(font, t.title()) + GAP + Draw.width(font, distance(dist));
        int bottom = t.detail() == null ? 0 : PAD * 2 + Draw.width(font, t.detail(), Draw.Face.SM);
        return Math.max(top, bottom);
    }

    private static void dot(GuiGraphicsExtractor g, float x, float y, int accent) {
        Draw.setUiScale(1f);
        Draw.dot(g, Math.round(x) - 3, Math.round(y) - 3, 6, 0xC0000000);
        Draw.dot(g, Math.round(x) - 2, Math.round(y) - 2, 4, accent | 0xFF000000);
    }

    private static void card(GuiGraphicsExtractor g, Font font, Tag t, double dist, float x, float y, float scale, float stemX, float stemY) {
        int w = width(font, t, dist);
        int h = t.detail() == null ? H1 : H2;
        if (!Float.isNaN(stemX)) {
            // A moved card keeps a thin stem down (or up) to its place.
            Draw.setUiScale(1f);
            int sx = Math.round(stemX);
            int from = Math.round(y + (y < stemY ? h * scale : 0)), to = Math.round(stemY);
            Draw.fill(g, sx, Math.min(from, to), sx + 1, Math.max(from, to), Palette.alpha(t.accent(), 0.6f));
            Draw.dot(g, sx - 2, to - 2, 4, t.accent() | 0xFF000000);
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        Draw.setUiScale(scale);
        Draw.shadow(g, 0, 0, w, h, 5, 4, 0x70000000);
        Draw.round(g, 0, 0, w, h, 5, Palette.alpha(t.accent(), 0.7f));
        Draw.round(g, 1, 1, w - 2, h - 2, 4, 0xF0121216);
        int tx = PAD;
        if (t.chip() != null) {
            int cw = Draw.width(font, t.chip(), Draw.Face.BOLD_SM) + 8;
            Draw.round(g, tx, 3, cw, 8, 3, Palette.alpha(t.chipColor(), 0.28f));
            Draw.str(g, font, t.chip(), tx + 4, 4, t.chipColor(), Draw.Face.BOLD_SM);
            tx += cw + GAP;
        }
        Draw.str(g, font, t.title(), tx, 3, Palette.TEXT_HI);
        tx += Draw.width(font, t.title()) + GAP;
        Draw.str(g, font, distance(dist), tx, 3, Palette.TEXT_LO);
        if (t.detail() != null) Draw.str(g, font, t.detail(), PAD, 14, Palette.TEXT_MID, Draw.Face.SM);
        g.pose().popMatrix();
    }
}
