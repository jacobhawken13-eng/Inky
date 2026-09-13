package dev.inky.client.ui.core;

/**
 * The Inky design system: colour roles, spacing, radii.
 *
 * <p>This replaces the old navy/cyan scheme. The surface ramp is a true neutral so the
 * accent — which the user picks — is the only chromatic element on screen and never fights
 * a coloured background. Roles are named by function, never used as raw hex at call sites.
 *
 * <p>Every value is ARGB. {@link #accent} is the one mutable entry, driven by the Interface
 * module; everything else is fixed.
 */
public final class Palette {

    private Palette() {}

    // ── Accent ──────────────────────────────────────────────────────────────────

    public static final int DEFAULT_ACCENT = 0xFF7C5CFF; // indigo-violet

    /** Current accent (ARGB), written by the Interface module. */
    public static int accent = DEFAULT_ACCENT;

    // ── Surfaces (ascending elevation) ──────────────────────────────────────────

    /** Window body. Slightly translucent so the world reads through without a dim layer. */
    public static final int BG         = 0xF20B0B0E;
    public static final int SURFACE    = 0xFF131318;
    public static final int SURFACE_2  = 0xFF1B1B22;
    public static final int SURFACE_3  = 0xFF24242D;
    public static final int HOVER      = 0xFF2C2C37;

    public static final int BORDER     = 0xFF2A2A34;
    public static final int BORDER_HI  = 0xFF3A3A47;
    public static final int TRACK      = 0xFF33333F;
    public static final int KNOB       = 0xFF8E8EA0;

    // ── Text (three fixed contrast steps) ───────────────────────────────────────

    public static final int TEXT_HI    = 0xFFF4F4F7;
    public static final int TEXT_MID   = 0xFFA0A0AE;
    public static final int TEXT_LO    = 0xFF6B6B7B;

    // ── Status ──────────────────────────────────────────────────────────────────

    public static final int SUCCESS    = 0xFF3DD68C;
    public static final int DANGER     = 0xFFFF5C5C;
    public static final int WARN       = 0xFFFFB020;

    // ── Spacing scale (4px rhythm) ──────────────────────────────────────────────

    public static final int S1 = 2, S2 = 4, S3 = 8, S4 = 12, S5 = 16, S6 = 24;

    // ── Corner radii ────────────────────────────────────────────────────────────

    public static final int R_SM = 4, R_MD = 6, R_LG = 10;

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
