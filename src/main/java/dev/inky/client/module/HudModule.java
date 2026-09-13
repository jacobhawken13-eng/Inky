package dev.inky.client.module;

import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.ui.ArrayListHud;
import dev.inky.client.ui.HudLayer;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Base class for on-screen HUD elements.
 *
 * <p>Positions are an {@link Anchor} plus an offset, in HUD units against the HUD's virtual
 * screen, so layouts survive resolution and GUI-scale changes.
 *
 * <p>Elements that draw through {@link #line} have their bounds measured every frame, so the HUD
 * editor's drag box and right or bottom anchoring always match what is actually drawn. Elements
 * that draw freely declare their size with {@link #width()} and {@link #height()}.
 */
public abstract class HudModule extends Module {

    public enum Anchor {
        TOP_LEFT,    TOP_CENTER,    TOP_RIGHT,
        MIDDLE_LEFT, MIDDLE_CENTER, MIDDLE_RIGHT,
        BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT;

        public boolean isRight()   { return this == TOP_RIGHT   || this == MIDDLE_RIGHT  || this == BOTTOM_RIGHT; }
        public boolean isCenterX() { return this == TOP_CENTER  || this == MIDDLE_CENTER || this == BOTTOM_CENTER; }
        public boolean isBottom()  { return this == BOTTOM_LEFT || this == BOTTOM_CENTER || this == BOTTOM_RIGHT; }
        public boolean isMiddleY() { return this == MIDDLE_LEFT || this == MIDDLE_CENTER || this == MIDDLE_RIGHT; }
    }

    public final EnumSetting<Anchor>    anchor;
    public final NumberSetting<Integer> offsetX;
    public final NumberSetting<Integer> offsetY;

    /** Bounds measured during the last frame; 0 when the element does not use {@link #line}. */
    private int measuredW, measuredH;
    private int measuringW, measuringH;

    public HudModule(String name, String description, Anchor defaultAnchor, int dx, int dy) {
        super(name, description, Category.HUD);
        anchor  = register(new EnumSetting<>("Anchor", "Screen edge this element is pinned to", defaultAnchor));
        offsetX = register(new NumberSetting<>("Offset X", "Horizontal offset from the anchor", dx, -4096, 4096));
        offsetY = register(new NumberSetting<>("Offset Y", "Vertical offset from the anchor", dy, -4096, 4096));
    }

    public abstract void renderHud(GuiGraphicsExtractor g, Font font);

    @Override
    public String getInfo() { return null; } // the HUD list never shows HUD elements anyway

    // -- Measurement ----------------------------------------------------------------

    public void beginMeasure() { measuringW = 0; measuringH = 0; }

    public void endMeasure() {
        if (measuringW > 0 && measuringH > 0) { measuredW = measuringW; measuredH = measuringH; }
    }

    /** Extends the measured bounds to cover a rectangle relative to the element origin. */
    protected void measure(int relRight, int relBottom) {
        measuringW = Math.max(measuringW, relRight);
        measuringH = Math.max(measuringH, relBottom);
    }

    /** Actual drawn width: measured when available, otherwise the declared size. */
    public int boundsW() { return measuredW > 0 ? measuredW : width(); }
    public int boundsH() { return measuredH > 0 ? measuredH : height(); }

    // -- Placement --------------------------------------------------------------------

    private int baseX() {
        Anchor a = anchor.getValue();
        int sw = HudLayer.width(), w = boundsW();
        return a.isRight() ? sw - w : (a.isCenterX() ? (sw - w) / 2 : 0);
    }

    private int baseY() {
        Anchor a = anchor.getValue();
        int sh = HudLayer.height(), h = boundsH();
        return a.isBottom() ? sh - h : (a.isMiddleY() ? (sh - h) / 2 : 0);
    }

    public int x() { return clamp(baseX() + offsetX.asInt(), HudLayer.width() - boundsW()); }
    public int y() { return clamp(baseY() + offsetY.asInt(), HudLayer.height() - boundsH()); }

    private static int clamp(int v, int max) { return Math.max(0, Math.min(v, Math.max(0, max))); }

    public void moveTo(int hudX, int hudY) {
        offsetX.setValueRaw(hudX - baseX());
        offsetY.setValueRaw(hudY - baseY());
    }

    public int width()  { return 92; }
    public int height() { return 16; }

    /**
     * Draws one glass chip. Colour codes in {@code text} (ampersand or section sign) still work;
     * text before the first code is the label and is dimmed, the rest keeps its codes. Returns the
     * Y for the next chip.
     */
    protected int line(GuiGraphicsExtractor g, Font font, int yy, String text, int color) {
        int h = 16;
        int w = Draw.legacyWidth(font, text) + 16;
        int x = x();
        ArrayListHud.panel(g, x, yy, w, h, 6);
        Draw.legacy(g, font, text, x + 8, yy + (h - 8) / 2, Palette.TEXT_MID);
        measure(w, yy - y() + h);
        return yy + h + 3;
    }
}
