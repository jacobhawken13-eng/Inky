package dev.inky.client.ui.core;

/**
 * The Inky design system: colour roles, spacing, radii.
 *
 * <p>Roles are named by function, never used as raw hex at call sites. Colours come from the
 * active {@link Theme}, applied with {@link #apply}; the accent can additionally be overridden
 * by the Interface module (custom colour or rainbow). The field defaults are the Inky theme, so
 * anything drawn before a theme is applied still looks right.
 *
 * <p>Every value is ARGB.
 */
public final class Palette {

    private Palette() {}

    /** The theme whose values are currently loaded. */
    public static Theme theme = Theme.INKY;

    // ── Accent ──────────────────────────────────────────────────────────────────

    public static final int DEFAULT_ACCENT = 0xFF7C5CFF; // indigo-violet

    /** Current accent (ARGB), written by the theme or the Interface module. */
    public static int accent = DEFAULT_ACCENT;
    /** Second accent, the far end of gradients. */
    public static int accent2 = 0xFF3DB8FF;

    // ── Surfaces (ascending elevation) ──────────────────────────────────────────

    /** Window body, and the more translucent body used over a blurred world. */
    public static int WINDOW      = 0xF20B0B0E;
    public static int WINDOW_BLUR = 0xD60C0C11;
    public static int BG          = 0xF20B0B0E;
    public static int SURFACE     = 0xFF131318;
    public static int SURFACE_2   = 0xFF1B1B22;
    public static int SURFACE_3   = 0xFF24242D;
    public static int HOVER       = 0xFF2C2C37;

    public static int BORDER      = 0xFF2A2A34;
    public static int BORDER_HI   = 0xFF3A3A47;
    public static int TRACK       = 0xFF33333F;
    public static int KNOB        = 0xFF8E8EA0;

    /** Hairline dividers, the window edge, and scrollbar thumbs. */
    public static int LINE        = 0x0DFFFFFF;
    public static int OUTLINE     = 0x14FFFFFF;
    public static int SCROLL      = 0x2EFFFFFF;

    /** Window drop shadow, HUD panel fill and HUD panel shadow. */
    public static int WINDOW_SHADOW = 0x9A000000;
    public static int GLASS         = 0xB40C0C11;
    public static int HUD_SHADOW    = 0x3C000000;

    // ── Text (three fixed contrast steps) ───────────────────────────────────────

    public static int TEXT_HI     = 0xFFF4F4F7;
    public static int TEXT_MID    = 0xFFA0A0AE;
    public static int TEXT_LO     = 0xFF6B6B7B;

    // ── Status ──────────────────────────────────────────────────────────────────

    public static final int SUCCESS    = 0xFF3DD68C;
    public static final int DANGER     = 0xFFFF5C5C;
    public static final int WARN       = 0xFFFFB020;

    // ── Spacing scale (4px rhythm) ──────────────────────────────────────────────

    public static final int S1 = 2, S2 = 4, S3 = 8, S4 = 12, S5 = 16, S6 = 24;

    // ── Corner radii ────────────────────────────────────────────────────────────

    /** Base radii; {@link Draw} multiplies every radius by {@link #radiusScale}. */
    public static final int R_SM = 4, R_MD = 6, R_LG = 10;
    public static float radiusScale = 1f;

    /** Loads every value from {@code t}, including its accent. */
    public static void apply(Theme t) {
        Theme.Spec s = t.spec;
        theme = t;
        accent = s.accent;
        accent2 = s.accent2;
        WINDOW = s.window; WINDOW_BLUR = s.windowBlur; BG = s.window;
        SURFACE = s.surface; SURFACE_2 = s.surface2; SURFACE_3 = s.surface3; HOVER = s.hover;
        BORDER = s.border; BORDER_HI = s.borderHi; TRACK = s.track; KNOB = s.knob;
        LINE = s.line; OUTLINE = s.outline; SCROLL = s.scroll;
        WINDOW_SHADOW = s.windowShadow; GLASS = s.glass; HUD_SHADOW = s.hudShadow;
        TEXT_HI = s.textHi; TEXT_MID = s.textMid; TEXT_LO = s.textLo;
        radiusScale = s.radius;
    }

    /** Colour along the accent gradient, 0 at {@link #accent} and 1 at {@link #accent2}. */
    public static int gradientAt(float t) {
        return theme.spec.gradient ? blend(accent, accent2, t) : accent;
    }

    // ── Colour maths ────────────────────────────────────────────────────────────

    public static int blend(int a, int b, float t) {
        t = clamp01(t);
        int aa = lerp((a >>> 24) & 0xFF, (b >>> 24) & 0xFF, t);
        int rr = lerp((a >> 16) & 0xFF,  (b >> 16) & 0xFF,  t);
        int gg = lerp((a >> 8)  & 0xFF,  (b >> 8)  & 0xFF,  t);
        int bb = lerp(a & 0xFF,          b & 0xFF,          t);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }

    private static int lerp(int a, int b, float t) { return (int) (a + (b - a) * t); }

    /** Same RGB at a fraction of <em>full</em> opacity, ignoring the input's own alpha. */
    public static int alpha(int color, float f) {
        return ((int) (255 * clamp01(f)) << 24) | (color & 0xFFFFFF);
    }

    /** Same colour with its own alpha <em>scaled</em> — for already-translucent roles. */
    public static int fade(int color, float f) {
        int a = (int) (((color >>> 24) & 0xFF) * clamp01(f));
        return (a << 24) | (color & 0xFFFFFF);
    }

    /** Multiplies RGB by {@code f}, clamped so channels cannot overflow into each other. */
    public static int shade(int color, float f) {
        int a = (color >>> 24) & 0xFF;
        int r = Math.min(255, (int) (((color >> 16) & 0xFF) * f));
        int g = Math.min(255, (int) (((color >> 8)  & 0xFF) * f));
        int b = Math.min(255, (int) ((color & 0xFF) * f));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Readable text colour for anything drawn on {@code bg}. The accent is user-chosen, so a
     * hard-coded white label goes illegible the moment somebody picks a bright one.
     */
    public static int on(int bg) {
        int r = (bg >> 16) & 0xFF, g = (bg >> 8) & 0xFF, b = bg & 0xFF;
        double l = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
        return l > 0.55 ? 0xFF0B0B0E : 0xFFF4F4F7;
    }

    /** HSV→ARGB, for the rainbow accent option. */
    public static int hsv(float h, float s, float v) {
        float r = clamp01(Math.abs(h * 6 - 3) - 1);
        float g = clamp01(2 - Math.abs(h * 6 - 2));
        float b = clamp01(2 - Math.abs(h * 6 - 4));
        r = (1 - s + s * r) * v; g = (1 - s + s * g) * v; b = (1 - s + s * b) * v;
        return 0xFF000000 | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    /** RGB (0xRRGGBB) to {hue, saturation, value}, each 0..1. */
    public static float[] toHsv(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255f, g = ((rgb >> 8) & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h;
        if (d == 0) h = 0;
        else if (max == r) h = ((g - b) / d) % 6f;
        else if (max == g) h = (b - r) / d + 2f;
        else h = (r - g) / d + 4f;
        h /= 6f;
        if (h < 0) h += 1f;
        return new float[] { h, max == 0 ? 0 : d / max, max };
    }

    public static float clamp01(float x) { return x < 0f ? 0f : (x > 1f ? 1f : x); }
}
