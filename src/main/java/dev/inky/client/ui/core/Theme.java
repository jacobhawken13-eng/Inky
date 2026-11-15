package dev.inky.client.ui.core;

/**
 * Selectable looks for the ClickGUI and HUD.
 *
 * <p>A theme is more than a palette: it also picks corner roundness, window glow, the header
 * effect, and how selections, switches, sliders and the HUD module list are drawn. Applying one
 * writes every value into {@link Palette}, which all UI code reads, so switching is instant and
 * nothing needs rebuilding.
 */
public enum Theme {

    INKY("Inky", spec()),

    NEON("Neon", spec()
        .accent(0xFF00E5FF, 0xFFFF2BD6)
        .window(0xF205060C, 0xDC05060C)
        .surfaces(0xFF0A0F1C, 0xFF101829, 0xFF182338, 0xFF1E2B44)
        .borders(0xFF1B2A44, 0xFF27406A, 0xFF1A2740, 0xFF7FA8C9)
        .text(0xFFE8FBFF, 0xFF8FB3C9, 0xFF4F6F86)
        .lines(0x2600E5FF, 0x7000E5FF, 0x5500E5FF)
        .shadows(0xB0000000, 0xC005060C, 0x2A00E5FF)
        .radius(0.3f).glow(1f, true)
        .styles(Header.SCAN, Select.OUTLINE, Toggle.CHECK, Slider.THIN, HudList.STRIP)
        .uppercase()),

    FROST("Frost", spec()
        .accent(0xFF8FD3FF, 0xFFC9B8FF)
        .window(0xE6121A26, 0xA412202E)
        .surfaces(0xFF1A2432, 0xFF223044, 0xFF2C3D55, 0xFF33465F)
        .borders(0xFF2E3F57, 0xFF3F5673, 0xFF2F405A, 0xFFB9C9DD)
        .text(0xFFF3F8FF, 0xFFA9BCD3, 0xFF6E829B)
        .lines(0x1FFFFFFF, 0x45FFFFFF, 0x40FFFFFF)
        .shadows(0x70000814, 0x9416202E, 0x30000000)
        .radius(1.6f).glow(0.35f, false)
        .styles(Header.GRADIENT, Select.FILL, Toggle.PILL, Slider.PILL, HudList.GLASS)),

    TERMINAL("Terminal", spec()
        .accent(0xFF39FF6A, 0xFF1FB84A)
        .window(0xF7020503, 0xEA020503)
        .surfaces(0xFF06100A, 0xFF0A1A10, 0xFF0F2617, 0xFF12301C)
        .borders(0xFF123A20, 0xFF1C5A31, 0xFF0F2A18, 0xFF5FA877)
        .text(0xFFCFFFD9, 0xFF72C08A, 0xFF3C7A50)
        .lines(0x3339FF6A, 0x8039FF6A, 0x6639FF6A)
        .shadows(0x00000000, 0xD8020503, 0x00000000)
        .radius(0f).glow(0f, false)
        .styles(Header.SCAN, Select.BRACKET, Toggle.CHECK, Slider.SEGMENTS, HudList.SIDEBAR)
        .uppercase().prompt()),

    AURORA("Aurora", spec()
        .accent(0xFFFF6FA8, 0xFF6F8BFF)
        .window(0xF00D0A1A, 0xD20D0A1A)
        .surfaces(0xFF15102A, 0xFF1D1738, 0xFF271F48, 0xFF2E2553)
        .borders(0xFF2A2248, 0xFF3A2F63, 0xFF2D2550, 0xFFB3A6D9)
        .text(0xFFF7F2FF, 0xFFB2A6CF, 0xFF736891)
        .lines(0x14FFFFFF, 0x26FFFFFF, 0x33FFFFFF)
        .shadows(0xA0070314, 0xB80D0A1A, 0x40070314)
        .radius(1.25f).glow(0.6f, true)
        .styles(Header.AURORA, Select.FILL, Toggle.PILL, Slider.PILL, HudList.STRIP)
        .gradient()),

    /**
     * Near-black and charcoal with one signal red ("Redline", design-system/inky-clickgui). Red is
     * kept for state, so it has no second gradient colour; accent2 is the brighter pressed red.
     * Text steps are 17:1, 8:1 and 4.6:1 on the window; the red is 5:1.
     */
    CARBON("Carbon", spec()
        .accent(0xFFE5484D, 0xFFFF6369)
        .window(0xF70B0B0D, 0xE00B0B0D)
        .surfaces(0xFF131316, 0xFF1A1A1E, 0xFF24242A, 0xFF2C2C33)
        .borders(0xFF232329, 0xFF34343C, 0xFF2A2A30, 0xFF8E8E98)
        .text(0xFFF3F3F5, 0xFFA6A6AF, 0xFF7C7C86)
        .lines(0x14FFFFFF, 0x1CFFFFFF, 0x30FFFFFF)
        .shadows(0xB8000000, 0xD60B0B0D, 0x50000000)
        .radius(0.5f).glow(0f, false)
        .styles(Header.STRIPE, Select.BAR, Toggle.PILL, Slider.THIN, HudList.SIDEBAR));

    /** Effect behind the ClickGUI header. */
    public enum Header { PLAIN, GRADIENT, SCAN, AURORA, STRIPE }
    /** How the selected category and module are marked. */
    public enum Select { BAR, FILL, OUTLINE, BRACKET }
    public enum Toggle { PILL, CHECK }
    public enum Slider { PILL, THIN, SEGMENTS }
    /** Shape of the HUD's enabled-module list. */
    public enum HudList { GLASS, STRIP, SIDEBAR }

    public final String displayName;
    public final Spec spec;

    Theme(String displayName, Spec spec) {
        this.displayName = displayName;
        this.spec = spec;
    }

    private static Spec spec() { return new Spec(); }

    /** Every value a theme sets. Defaults are the original Inky look. */
    public static final class Spec {
        public int accent = 0xFF7C5CFF, accent2 = 0xFF3DB8FF;
        public int window = 0xF20B0B0E, windowBlur = 0xD60C0C11;
        public int surface = 0xFF131318, surface2 = 0xFF1B1B22, surface3 = 0xFF24242D, hover = 0xFF2C2C37;
        public int border = 0xFF2A2A34, borderHi = 0xFF3A3A47, track = 0xFF33333F, knob = 0xFF8E8EA0;
        public int textHi = 0xFFF4F4F7, textMid = 0xFFA0A0AE, textLo = 0xFF6B6B7B;
        public int line = 0x0DFFFFFF, outline = 0x14FFFFFF, scroll = 0x2EFFFFFF;
        public int windowShadow = 0x9A000000, glass = 0xB40C0C11, hudShadow = 0x3C000000;
        public float radius = 1f, glow = 0f;
        public boolean pulse, uppercase, prompt, gradient;
        public Header header = Header.PLAIN;
        public Select select = Select.BAR;
        public Toggle toggle = Toggle.PILL;
        public Slider slider = Slider.PILL;
        public HudList hudList = HudList.GLASS;

        Spec accent(int a, int b) { accent = a; accent2 = b; return this; }
        Spec window(int solid, int blur) { window = solid; windowBlur = blur; return this; }
        Spec surfaces(int s1, int s2, int s3, int h) { surface = s1; surface2 = s2; surface3 = s3; hover = h; return this; }
        Spec borders(int b, int hi, int tr, int kn) { border = b; borderHi = hi; track = tr; knob = kn; return this; }
        Spec text(int hi, int mid, int lo) { textHi = hi; textMid = mid; textLo = lo; return this; }
        Spec lines(int l, int o, int s) { line = l; outline = o; scroll = s; return this; }
        Spec shadows(int win, int gl, int hud) { windowShadow = win; glass = gl; hudShadow = hud; return this; }
        Spec radius(float r) { radius = r; return this; }
        Spec glow(float g, boolean p) { glow = g; pulse = p; return this; }
        Spec styles(Header h, Select s, Toggle t, Slider sl, HudList hl) { header = h; select = s; toggle = t; slider = sl; hudList = hl; return this; }
        Spec uppercase() { uppercase = true; return this; }
        Spec prompt() { prompt = true; return this; }
        Spec gradient() { gradient = true; return this; }
    }
}
