package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.module.HudModule;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Drag-to-place editor for HUD elements, working in the same scaled HUD units as the HUD itself.
 * Drag boxes use each element's measured bounds. Dragging snaps to screen edges, centre lines and
 * other elements, and on release the element is re-anchored to the screen third it sits in.
 */
public class HudEditorScreen extends Screen {

    private static final int SNAP = 4;

    private HudModule dragging;
    private int grabX, grabY;
    private final List<Integer> guidesX = new ArrayList<>();
    private final List<Integer> guidesY = new ArrayList<>();

    public HudEditorScreen() {
        super(Component.literal("HUD Editor"));
    }

    private List<HudModule> huds() {
        List<HudModule> list = new ArrayList<>();
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) if (m instanceof HudModule h && h.isEnabled()) list.add(h);
        return list;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
        g.fillGradient(0, 0, this.width, this.height, 0x55060609, 0x88060609);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
        Anim.beginFrame();
        HudLayer.prepare();
        float s = HudLayer.scale();
        double mx = mouseX / s, my = mouseY / s;
        Font font = this.font;
        int vw = HudLayer.width(), vh = HudLayer.height();

        g.pose().pushMatrix();
        g.pose().scale(s, s);
        Draw.setUiScale(s);
        try {
            // Centre guides, faint, always visible while editing.
            Draw.fill(g, vw / 2, 0, vw / 2 + 1, vh, Palette.alpha(0xFFFFFFFF, 0.05f));
            Draw.fill(g, 0, vh / 2, vw, vh / 2 + 1, Palette.alpha(0xFFFFFFFF, 0.05f));

            String title = "HUD EDITOR";
            String hint = "Drag elements to move them  \u00b7  Esc to finish";
            int pw = Draw.width(font, title, Draw.Face.BOLD) + Draw.width(font, hint, Draw.Face.SM) + 34;
            int px = (vw - pw) / 2;
            ArrayListHud.panel(g, px, 8, pw, 22, 8);
            Draw.str(g, font, title, px + 12, 15, Palette.accent, Draw.Face.BOLD);
            Draw.str(g, font, hint, px + 22 + Draw.width(font, title, Draw.Face.BOLD), 16, Palette.TEXT_MID, Draw.Face.SM);

            for (HudModule h : huds()) {
                try {
                    h.beginMeasure();
                    h.renderHud(g, font);
                    h.endMeasure();
                } catch (Exception ignored) {
                    // a failing element must not take the editor down with it
                }
                int x = h.x(), y = h.y(), w = h.boundsW(), ht = h.boundsH();
                boolean active = dragging == h || (mx >= x - 3 && mx < x + w + 3 && my >= y - 3 && my < y + ht + 3);
                float t = Anim.on(h, active);
                Draw.border(g, x - 3, y - 3, w + 6, ht + 6, Palette.blend(Palette.alpha(0xFFFFFFFF, 0.18f), Palette.accent, t));
                if (t > 0.01f) {
                    String label = h.getName() + "  " + h.anchor.getValue().name().toLowerCase().replace('_', ' ');
                    int lw = Draw.width(font, label, Draw.Face.SM) + 12;
                    int ly = y - 18 < 34 ? y + ht + 5 : y - 18;
                    Draw.setOpacity(t);
                    ArrayListHud.panel(g, x - 3, ly, lw, 14, 5);
                    Draw.str(g, font, label, x + 3, ly + 4, Palette.TEXT_HI, Draw.Face.SM);
                    Draw.setOpacity(1f);
                }
            }

            for (int gx : guidesX) Draw.fill(g, gx, 0, gx + 1, vh, Palette.alpha(Palette.accent, 0.6f));
            for (int gy : guidesY) Draw.fill(g, 0, gy, vw, gy + 1, Palette.alpha(Palette.accent, 0.6f));
        } finally {
            Draw.setUiScale(1f);
            g.pose().popMatrix();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            float s = HudLayer.scale();
            double mx = event.x() / s, my = event.y() / s;
            List<HudModule> huds = huds();
            for (int i = huds.size() - 1; i >= 0; i--) {
                HudModule h = huds.get(i);
                int x = h.x(), y = h.y(), w = h.boundsW(), ht = h.boundsH();
                if (mx >= x - 3 && mx < x + w + 3 && my >= y - 3 && my < y + ht + 3) {
                    dragging = h;
                    grabX = (int) mx - x;
                    grabY = (int) my - y;
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging == null) return super.mouseDragged(event, dx, dy);
        float s = HudLayer.scale();
        int vw = HudLayer.width(), vh = HudLayer.height();
        guidesX.clear();
        guidesY.clear();

        int w = dragging.boundsW(), h = dragging.boundsH();
        int tx = (int) (event.x() / s) - grabX;
        int ty = (int) (event.y() / s) - grabY;

        tx = snap(tx, 6, guidesX, 6);
        tx = snap(tx, vw - w - 6, guidesX, vw - 6);
        tx = snap(tx, (vw - w) / 2, guidesX, vw / 2);
        ty = snap(ty, 6, guidesY, 6);
        ty = snap(ty, vh - h - 6, guidesY, vh - 6);
        ty = snap(ty, (vh - h) / 2, guidesY, vh / 2);
        for (HudModule other : huds()) {
            if (other == dragging) continue;
            tx = snap(tx, other.x(), guidesX, other.x());
            ty = snap(ty, other.y() + other.boundsH() + 3, guidesY, other.y() + other.boundsH() + 3);
        }

        dragging.moveTo(tx, ty);
        return true;
    }

    private static int snap(int value, int candidate, List<Integer> guides, int guideAt) {
        if (Math.abs(value - candidate) <= SNAP) {
            guides.add(guideAt);
            return candidate;
        }
        return value;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging != null) {
            reanchor(dragging);
            InkyClient.CONFIG.save();
            dragging = null;
            guidesX.clear();
            guidesY.clear();
        }
        return super.mouseReleased(event);
    }

    private void reanchor(HudModule h) {
        int vw = HudLayer.width(), vh = HudLayer.height();
        int cx = h.x() + h.boundsW() / 2, cy = h.y() + h.boundsH() / 2;
        int col = cx < vw / 3 ? 0 : (cx < vw * 2 / 3 ? 1 : 2);
        int row = cy < vh / 3 ? 0 : (cy < vh * 2 / 3 ? 1 : 2);
        HudModule.Anchor[][] grid = {
            { HudModule.Anchor.TOP_LEFT,    HudModule.Anchor.TOP_CENTER,    HudModule.Anchor.TOP_RIGHT },
            { HudModule.Anchor.MIDDLE_LEFT, HudModule.Anchor.MIDDLE_CENTER, HudModule.Anchor.MIDDLE_RIGHT },
            { HudModule.Anchor.BOTTOM_LEFT, HudModule.Anchor.BOTTOM_CENTER, HudModule.Anchor.BOTTOM_RIGHT }
        };
        int ax = h.x(), ay = h.y();
        h.anchor.setValue(grid[row][col]);
        h.moveTo(ax, ay);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        InkyClient.CONFIG.save();
        Anim.reset();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
