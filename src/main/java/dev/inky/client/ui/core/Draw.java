package dev.inky.client.ui.core;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Inky drawing toolkit.
 *
 * <p><b>Rounded rectangles are textured.</b> In 26.2 every {@code fill} becomes its own element in
 * the retained GUI render state. The previous implementation painted each anti-aliased corner as
 * rows of individual pixel fills at native resolution, which is several hundred elements per
 * rounded rectangle; with a full ClickGUI on screen that was tens of thousands of elements per
 * frame and is what took the game from 120 fps to 20. Now each radius is rasterised once into a
 * small white coverage texture, and a rounded rectangle is four tinted corner blits plus three
 * solid fills: seven elements, with the same anti-aliasing.
 *
 * <p><b>Text styles and components are cached.</b> Building a styled component allocated an
 * identifier and a component on every draw and every width measurement.
 */
public final class Draw {

    private Draw() {}

    // -- Typography -------------------------------------------------------------

    public enum Face {
        SM     ("inter_sm",      "inter.ttf",      7f),
        BASE   ("inter",         "inter.ttf",      8f),
        LG     ("inter_lg",      "inter.ttf",      10f),
        BOLD   ("inter_bold",    "inter_bold.ttf", 8f),
        BOLD_LG("inter_bold_lg", "inter_bold.ttf", 10f),
        /** Group headings, keycaps and value readouts. */
        BOLD_SM("inter_bold_sm", "inter_bold.ttf", 7f),
        /** The one large title: the module name on the ClickGUI's settings sheet. */
        DISPLAY("inter_display", "inter_bold.ttf", 13f);

        /** Vanilla font provider base name, used only by the fallback path. */
        private final String base;
        /** TrueType file and size in drawing units for the smooth renderer. */
        final String file;
        final float size;
        Face(String base, String file, float size) { this.base = base; this.file = file; this.size = size; }
    }

    private static final Style[][] STYLES = new Style[Face.values().length][5];

    private static Style styleFor(Face f, int scale) {
        Style cached = STYLES[f.ordinal()][scale];
        if (cached == null) {
            Identifier id = Identifier.fromNamespaceAndPath("inky-client", f.base + "_" + scale);
            cached = Style.EMPTY.withFont(new FontDescription.Resource(id));
            STYLES[f.ordinal()][scale] = cached;
        }
        return cached;
    }

    /**
     * Extra scale applied by a screen that lays itself out in design units (the ClickGUI).
     * Text faces and rounded shapes rasterise at the combined GUI and UI scale so they stay
     * one texel per screen pixel instead of being resampled.
     */
    private static float uiScale = 1f;

    /**
     * Global opacity multiplier for everything drawn through this class, so a whole screen can
     * fade in or out as one. 1 means untouched.
     */
    private static float opacity = 1f;

    public static void setOpacity(float o) { opacity = o < 0 ? 0 : (o > 1 ? 1 : o); }
    public static float opacity() { return opacity; }

    /** Applies the global opacity to an ARGB colour. */
    public static int fade(int argb) {
        if (opacity >= 0.999f) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * opacity);
        return (a << 24) | (argb & 0xFFFFFF);
    }

    public static void fill(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        int c = fade(color);
        if ((c >>> 24) == 0) return;
        g.fill(x0, y0, x1, y1, c);
    }

    public static void gradient(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int top, int bottom) {
        g.fillGradient(x0, y0, x1, y1, fade(top), fade(bottom));
    }

    public static void setUiScale(float s) { uiScale = s <= 0 ? 1f : s; }

    /** Screen pixels per drawing unit right now. */
    private static float pixelScale() { return guiScale() * uiScale; }

    /** Screen pixels per drawing unit, for other toolkit classes. */
    public static float currentPixelScale() { return pixelScale(); }

    private static int fontScale() { return Math.max(1, Math.min(4, Math.round(pixelScale()))); }

    /** Effective GUI scale, derived from the framebuffer-to-GUI ratio. */
    public static int guiScale() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return 1;
        int scaled = mc.getWindow().getGuiScaledWidth();
        if (scaled <= 0) return 1;
        int g = Math.round((float) mc.getWindow().getWidth() / scaled);
        return Math.max(1, Math.min(4, g));
    }

    /** Small bounded cache of styled components, keyed by face, scale and text. */
    private static final int COMPONENT_CACHE = 1024;
    private static final Map<String, Component> COMPONENTS = new LinkedHashMap<>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Component> e) { return size() > COMPONENT_CACHE; }
    };

    public static Component text(String s)         { return text(s, Face.BASE); }
    public static Component bold(String s)         { return text(s, Face.BOLD); }

    public static Component text(String s, Face f) {
        int scale = fontScale();
        String key = f.ordinal() + ":" + scale + ":" + s;
        Component c = COMPONENTS.get(key);
        if (c == null) {
            c = Component.literal(s).setStyle(styleFor(f, scale));
            COMPONENTS.put(key, c);
        }
        return c;
    }

    public static int width(Font font, String s)         { return width(font, s, Face.BASE); }
    public static int width(Font font, String s, Face f) {
        if (SmoothText.available()) return Math.round(SmoothText.width(s, f.file, f.size, pixelScale()));
        return font.width(text(s, f));
    }
    public static int widthBold(Font font, String s)     { return width(font, s, Face.BOLD); }

    public static void str(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
        str(g, font, s, x, y, color, Face.BASE);
    }

    public static void str(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color, Face f) {
        int c = fade(color);
        if (((c >>> 24) & 0xFF) < 5 || s.isEmpty()) return;
        if (SmoothText.available()) {
            SmoothText.draw(g, s, x, y, c, f.file, f.size, pixelScale());
            if (SmoothText.available()) return; // fell through only if initialisation just failed
        }
        g.text(font, text(s, f), x, y, c, false);
    }

    public static void strRight(GuiGraphicsExtractor g, Font font, String s, int rightX, int y, int color) {
        str(g, font, s, rightX - width(font, s), y, color);
    }

    public static void strRight(GuiGraphicsExtractor g, Font font, String s, int rightX, int y, int color, Face f) {
        str(g, font, s, rightX - width(font, s, f), y, color, f);
    }

    public static void strCentered(GuiGraphicsExtractor g, Font font, String s, int cx, int y, int color) {
        str(g, font, s, cx - width(font, s) / 2, y, color);
    }

    // -- Legacy section-sign colour codes ---------------------------------------

    private static final char SECTION = '\u00A7';

    private static final int[] LEGACY = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
    };

    public static String strip(String s) {
        if (s.indexOf(SECTION) < 0 && s.indexOf('&') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == SECTION || c == '&') && i + 1 < s.length() && isCode(s.charAt(i + 1))) { i++; continue; }
            b.append(c);
        }
        return b.toString();
    }

    private static boolean isCode(char c) {
        return "0123456789abcdefr".indexOf(Character.toLowerCase(c)) >= 0;
    }

    public static int legacyWidth(Font font, String s) { return width(font, strip(s)); }

    /** Draws a string honouring legacy colour codes (section sign or ampersand); returns width. */
    public static int legacy(GuiGraphicsExtractor g, Font font, String s, int x, int y, int defColor) {
        int color = defColor, cx = x;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == SECTION || c == '&') && i + 1 < s.length() && isCode(s.charAt(i + 1))) {
                if (!run.isEmpty()) {
                    String piece = run.toString();
                    str(g, font, piece, cx, y, color);
                    cx += width(font, piece);
                    run.setLength(0);
                }
                char code = Character.toLowerCase(s.charAt(++i));
                int idx = "0123456789abcdef".indexOf(code);
                if (idx >= 0)         color = 0xFF000000 | LEGACY[idx];
                else if (code == 'r') color = defColor;
                continue;
            }
            run.append(c);
        }
        if (!run.isEmpty()) {
            String piece = run.toString();
            str(g, font, piece, cx, y, color);
            cx += width(font, piece);
        }
        return cx - x;
    }

    // -- Rounded rectangles -----------------------------------------------------

    /** Exponent applied to partial edge coverage of shapes and icons. */
    static final double SHAPE_GAMMA = Double.parseDouble(System.getProperty("inky.shapeGamma", "0.8"));

    /** Coverage lookup per radius: fraction of each top-left corner pixel inside the arc. */
    private static final Map<Integer, float[]> COVERAGE = new HashMap<>();

    private static float[] coverageTable(int r) {
        float[] table = COVERAGE.get(r);
        if (table != null) return table;
        table = new float[r * r];
        final int S = 8;
        for (int py = 0; py < r; py++) {
            for (int px = 0; px < r; px++) {
                int hits = 0;
                for (int sy = 0; sy < S; sy++) {
                    for (int sx = 0; sx < S; sx++) {
                        double fx = px + (sx + 0.5) / S - r;
                        double fy = py + (sy + 0.5) / S - r;
                        if (fx * fx + fy * fy <= (double) r * r) hits++;
                    }
                }
                float c = hits / (float) (S * S);
                // Lift partial coverage slightly: blended in gamma space, linear coverage makes
                // light edges on dark backgrounds look thin and stepped.
                table[py * r + px] = c <= 0f || c >= 1f ? c : (float) Math.pow(c, SHAPE_GAMMA);
            }
        }
        COVERAGE.put(r, table);
        return table;
    }

    /** Per-radius corner textures: a (2r+1) square whose four quadrants are the corner arcs. */
    private static final Map<Integer, Identifier> CORNER_TEXTURES = new HashMap<>();

    private static Identifier cornerTexture(int r) {
        Identifier id = CORNER_TEXTURES.get(r);
        if (id != null) return id;

        int size = r * 2 + 1;
        float[] cov = coverageTable(r);
        NativeImage image = new NativeImage(size, size, true);
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                float c;
                if (px == r || py == r) {
                    c = 1f; // centre row and column sit inside the straight edges
                } else {
                    int dx = px < r ? px : size - 1 - px;
                    int dy = py < r ? py : size - 1 - py;
                    c = cov[dy * r + dx];
                }
                int alpha = Math.round(c * 255f);
                image.setPixel(px, py, (alpha << 24) | 0xFFFFFF);
            }
        }

        id = Identifier.fromNamespaceAndPath("inky-client", "ui/corner_" + r);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "inky corner", image));
        CORNER_TEXTURES.put(r, id);
        return id;
    }

    /**
     * Anti-aliased rounded rectangle, drawn at native pixel resolution so the edge coverage maps
     * one texel to one screen pixel at any GUI scale.
     */
    public static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        roundFixed(g, x, y, w, h, themed(r), color);
    }

    /** The same with the radius taken as given, whatever roundness the theme has. */
    public static void roundFixed(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        color = fade(color);
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        float s = pixelScale();
        if (Math.abs(s - 1f) < 0.01f) { roundNative(g, x, y, w, h, r, color); return; }
        // Snap each edge separately so neighbouring shapes never gain or lose a seam pixel.
        int nx = Math.round(x * s), ny = Math.round(y * s);
        int nw = Math.round((x + w) * s) - nx, nh = Math.round((y + h) * s) - ny;
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        roundNative(g, nx, ny, nw, nh, Math.round(r * s), color);
        g.pose().popMatrix();
    }

    private static void roundNative(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) { g.fill(x, y, x + w, y + h, color); return; }

        // Straight parts: a full-width middle band plus the top and bottom insets.
        g.fill(x, y + r, x + w, y + h - r, color);
        g.fill(x + r, y, x + w - r, y + r, color);
        g.fill(x + r, y + h - r, x + w - r, y + h, color);

        // Four tinted corner blits from the shared coverage texture.
        Identifier tex = cornerTexture(r);
        int size = r * 2 + 1;
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x,         y,         0f,      0f,      r, r, r, r, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x + w - r, y,         r + 1f,  0f,      r, r, r, r, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x,         y + h - r, 0f,      r + 1f,  r, r, r, r, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x + w - r, y + h - r, r + 1f,  r + 1f,  r, r, r, r, size, size, color);
    }

    /** A radius after the theme's roundness is applied; square themes get sharp corners. */
    private static int themed(int r) {
        float k = Palette.radiusScale;
        return k == 1f ? r : Math.max(0, Math.round(r * k));
    }

    /** Horizontal gradient, built from vertical strips (the GUI only has vertical gradients). */
    public static void hgradient(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int left, int right) {
        int w = x1 - x0;
        if (w <= 0 || y1 <= y0) return;
        if (left == right) { fill(g, x0, y0, x1, y1, left); return; }
        int strips = Math.max(1, Math.min(w, 24));
        for (int i = 0; i < strips; i++) {
            int sx0 = x0 + w * i / strips, sx1 = x0 + w * (i + 1) / strips;
            fill(g, sx0, y0, sx1, y1, Palette.blend(left, right, (i + 0.5f) / strips));
        }
    }

    /** A pill whose colour runs from {@code left} to {@code right}. */
    public static void gradientPill(GuiGraphicsExtractor g, int x, int y, int w, int h, int left, int right) {
        gradientRound(g, x, y, w, h, themed(h / 2), left, right);
    }

    /**
     * A rounded rectangle whose colour runs from {@code left} to {@code right}, with the radius
     * taken as given (not scaled by the theme). Drawn one screen pixel column at a time: the old
     * gradient was a few GUI-unit strips between solid end caps, which showed as bands on a switch
     * a few dozen pixels wide, and its ends were not anti-aliased at the screen's resolution.
     */
    public static void gradientRound(GuiGraphicsExtractor g, int x, int y, int w, int h, float r, int left, int right) {
        left = fade(left);
        right = fade(right);
        if (w <= 0 || h <= 0) return;
        float s = pixelScale();
        int nx = Math.round(x * s), ny = Math.round(y * s);
        int nw = Math.round((x + w) * s) - nx, nh = Math.round((y + h) * s) - ny;
        double nr = Math.min(r * s, Math.min(nw, nh) / 2.0);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        final int SUB = 4;
        double[] top = new double[SUB], bottom = new double[SUB];
        for (int i = 0; i < nw; i++) {
            int color = Palette.blend(left, right, (i + 0.5f) / nw);
            // The shape's vertical extent at a few points across this column.
            double hiTop = 0, loTop = nh, hiBottom = 0, loBottom = nh;
            boolean any = false;
            for (int k = 0; k < SUB; k++) {
                double cx = i + (k + 0.5) / SUB;
                double dx = cx < nr ? nr - cx : cx > nw - nr ? cx - (nw - nr) : 0;
                if (dx >= nr && nr > 0) { top[k] = bottom[k] = nh / 2.0; continue; }
                double inset = nr - Math.sqrt(Math.max(0, nr * nr - dx * dx));
                top[k] = inset;
                bottom[k] = nh - inset;
                any = true;
                hiTop = Math.max(hiTop, top[k]);
                loTop = Math.min(loTop, top[k]);
                hiBottom = Math.max(hiBottom, bottom[k]);
                loBottom = Math.min(loBottom, bottom[k]);
            }
            if (!any) continue;
            int solidTop = (int) Math.ceil(hiTop), solidBottom = (int) Math.floor(loBottom);
            if (solidBottom > solidTop) g.fill(nx + i, ny + solidTop, nx + i + 1, ny + solidBottom, color);
            // Edge pixels, shaded by how much of each the shape covers.
            for (int py = (int) Math.floor(loTop); py < solidTop; py++) edgePixel(g, nx + i, ny + py, py, top, bottom, SUB, color);
            for (int py = Math.max(solidTop, solidBottom); py < (int) Math.ceil(hiBottom); py++) edgePixel(g, nx + i, ny + py, py, top, bottom, SUB, color);
        }
        g.pose().popMatrix();
    }

    private static void edgePixel(GuiGraphicsExtractor g, int px, int py, int row, double[] top, double[] bottom, int sub, int color) {
        double cover = 0;
        for (int k = 0; k < sub; k++) {
            cover += Math.max(0, Math.min(row + 1, bottom[k]) - Math.max(row, top[k]));
        }
        cover /= sub;
        if (cover <= 0.004) return;
        cover = Math.pow(Math.min(1, cover), SHAPE_GAMMA);
        int a = (int) Math.round((color >>> 24) * cover);
        g.fill(px, py, px + 1, py + 1, (a << 24) | (color & 0xFFFFFF));
    }

    /** The radius a theme gives a shape drawn with radius {@code r}; square themes give 0. */
    public static int themedRadius(int r) {
        return themed(r);
    }

    /** A rounded rectangle with the radius taken as given, not scaled by the theme. */
    public static void roundExact(GuiGraphicsExtractor g, int x, int y, int w, int h, float r, int color) {
        gradientRound(g, x, y, w, h, r, color, color);
    }

    public static void pill(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        round(g, x, y, w, h, h / 2, color);
    }

    public static void dot(GuiGraphicsExtractor g, int x, int y, int d, int color) {
        round(g, x, y, d, d, d / 2, color);
    }

    /** A true pill: fully round ends under any theme. */
    public static void capsule(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        roundFixed(g, x, y, w, h, (h + 1) / 2, color);
    }

    /** A true circle under any theme. */
    public static void circle(GuiGraphicsExtractor g, int x, int y, int d, int color) {
        roundFixed(g, x, y, d, d, (d + 1) / 2, color);
    }

    /**
     * A horizontal line of one even thickness wherever it is: whole screen pixels, about half a
     * drawing unit. A one-unit fill at a fractional scale comes out two pixels thick in one place
     * and three in another.
     */
    public static void hairline(GuiGraphicsExtractor g, int x0, int x1, int y, int color) {
        color = fade(color);
        if (x1 <= x0 || (color >>> 24) == 0) return;
        float s = pixelScale();
        int t = Math.max(1, Math.round(s * 0.5f)), ny = Math.round(y * s);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.fill(Math.round(x0 * s), ny, Math.round(x1 * s), ny + t, color);
        g.pose().popMatrix();
    }

    /** The same, standing up. */
    public static void hairlineV(GuiGraphicsExtractor g, int x, int y0, int y1, int color) {
        color = fade(color);
        if (y1 <= y0 || (color >>> 24) == 0) return;
        float s = pixelScale();
        int t = Math.max(1, Math.round(s * 0.5f)), nx = Math.round(x * s);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        g.fill(nx, Math.round(y0 * s), nx + t, Math.round(y1 * s), color);
        g.pose().popMatrix();
    }

    public static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        fill(g, x, y, x + w, y + 1, color);
        fill(g, x, y + h - 1, x + w, y + h, color);
        fill(g, x, y + 1, x + 1, y + h - 1, color);
        fill(g, x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    // -- Soft shadow ----------------------------------------------------------

    /** Shadow textures keyed by radius and spread, in native pixels. */
    private static final Map<Long, Identifier> SHADOW_TEXTURES = new HashMap<>();

    /**
     * A (2c+1) square, c = radius + spread, whose alpha falls off smoothly with distance outside
     * a rounded rectangle and is zero inside it, so the shadow never darkens a translucent panel.
     */
    private static Identifier shadowTexture(int r, int spread, boolean hollow) {
        long key = ((long) r << 33) | ((long) spread << 1) | (hollow ? 1 : 0);
        Identifier id = SHADOW_TEXTURES.get(key);
        if (id != null) return id;
        int c = r + spread, size = c * 2 + 1;
        NativeImage image = new NativeImage(size, size, true);
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                double dx = Math.max(0, Math.abs(px - c) - 0.0), dy = Math.max(0, Math.abs(py - c) - 0.0);
                double dist = Math.sqrt(dx * dx + dy * dy) - r;
                // Hollow shadows are clear inside the shape (for translucent panels); filled ones are
                // solid inside so an offset shadow under an opaque knob has no hard inner edge.
                double a = dist <= 0 ? (hollow ? 0 : 1) : Math.max(0, 1 - dist / spread);
                a = a * a * (3 - 2 * a); // smoothstep falloff
                // White, so the tint decides the colour: black for shadows, the accent for glows.
                image.setPixel(px, py, ((int) Math.round(a * 255) << 24) | 0xFFFFFF);
            }
        }
        id = Identifier.fromNamespaceAndPath("inky-client", "ui/shadow_" + r + "_" + spread + (hollow ? "_h" : "_f"));
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "inky shadow", image));
        SHADOW_TEXTURES.put(key, id);
        return id;
    }

    /** Soft drop shadow around a rounded rectangle, spreading {@code spread} units outward. */
    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int spread, int color) {
        shadow(g, x, y, w, h, r, spread, color, true);
    }

    /** Soft shadow; {@code hollow} leaves the inside clear, otherwise it is filled. */
    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int spread, int color, boolean hollow) {
        shadowFixed(g, x, y, w, h, themed(r), spread, color, hollow);
    }

    /** The same with the radius taken as given, to go under a shape drawn with roundFixed. */
    public static void shadowFixed(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int spread, int color, boolean hollow) {
        color = fade(color);
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        float s = pixelScale();
        int nx = Math.round(x * s), ny = Math.round(y * s);
        int nw = Math.round((x + w) * s) - nx, nh = Math.round((y + h) * s) - ny;
        int nr = Math.min(Math.round(r * s), Math.min(nw, nh) / 2), sp = Math.max(1, Math.round(spread * s));
        int c = nr + sp, size = c * 2 + 1;
        Identifier tex = shadowTexture(nr, sp, hollow);
        g.pose().pushMatrix();
        g.pose().scale(1f / s, 1f / s);
        int left = nx - sp, top = ny - sp, right = nx + nw + sp, bottom = ny + nh + sp;
        // Corners.
        g.blit(RenderPipelines.GUI_TEXTURED, tex, left, top, 0f, 0f, c, c, c, c, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, right - c, top, c + 1f, 0f, c, c, c, c, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, left, bottom - c, 0f, c + 1f, c, c, c, c, size, size, color);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, right - c, bottom - c, c + 1f, c + 1f, c, c, c, c, size, size, color);
        // Edges: stretch the centre row or column of the texture.
        int ew = (right - c) - (left + c), eh = (bottom - c) - (top + c);
        if (ew > 0) {
            g.blit(RenderPipelines.GUI_TEXTURED, tex, left + c, top, c, 0f, ew, c, 1, c, size, size, color);
            g.blit(RenderPipelines.GUI_TEXTURED, tex, left + c, bottom - c, c, c + 1f, ew, c, 1, c, size, size, color);
        }
        if (eh > 0) {
            g.blit(RenderPipelines.GUI_TEXTURED, tex, left, top + c, 0f, c, c, eh, c, 1, size, size, color);
            g.blit(RenderPipelines.GUI_TEXTURED, tex, right - c, top + c, c + 1f, c, c, eh, c, 1, size, size, color);
        }
        if (!hollow && ew > 0 && eh > 0) g.fill(left + c, top + c, right - c, bottom - c, color);
        g.pose().popMatrix();
    }

    public static void divider(GuiGraphicsExtractor g, int x, int y, int w, int inset) {
        fill(g, x + inset, y, x + w - inset, y + 1, Palette.LINE);
    }
}
