package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.core.Perf;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Icons;
import dev.inky.client.ui.core.Palette;
import dev.inky.client.ui.core.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Inky ClickGUI, in its original (Classic) look; {@link ModernGuiScreen} is the other.
 *
 * <p><b>Responsive.</b> The window is laid out once in fixed design units and then scaled as a
 * whole to fit the screen, so it takes up the same share of the window at any resolution and any
 * vanilla GUI scale. Previously the layout was a fixed size in GUI pixels, which is why it filled
 * most of the screen at a large GUI scale and was tiny at a small one. Mouse input is mapped back
 * into design units, and text and rounded shapes pick their raster resolution from the combined
 * scale so they stay crisp.
 *
 * <p><b>Layout.</b> Three panes: category rail, module list, inspector. Every interactive element
 * is laid out into a {@link Rect} each frame and both painted and hit-tested from that rectangle.
 *
 * <p><b>Animation keys.</b> Each animated property uses its own key. Keying the toggle position and
 * the hover highlight on the same setting object made them share one value, which is why switches
 * could stop halfway.
 */
public class ClickGuiScreen extends Screen {

    // -- Design units --------------------------------------------------------------
    private static final int WIN_W = 620, WIN_H = 392;
    private static final int HEADER_H = 50, FOOTER_H = 28;
    private static final int RAIL_W = 140, LIST_W = 220;
    private static final int PAD = 14;
    private static final int RAIL_ROW = 30;
    private static final int LIST_ROW = 34, LIST_CARD = 30;
    private static final int SV_H = 76, BAR_H = 8;

    private static final int PAGE_KEYBINDS = Category.values().length;
    private static final int PAGE_WAYPOINTS = Category.values().length + 1;
    /** A delete must be confirmed with a second click within this time. */
    private static final long DELETE_CONFIRM_MS = 3000;

    // -- Scale and placement -------------------------------------------------------
    private float ui = 1f;
    private int vw, vh, winX, winY;

    // -- Transitions ---------------------------------------------------------------
    private static final long OPEN_MS = 230, CLOSE_MS = 150, PAGE_MS = 200;
    private long openedAt, closingAt, pageAt;
    private boolean closeScheduled;
    private double railIndicatorY = Double.NaN, listIndicatorY = Double.NaN;
    private boolean blurred;

    // -- State ---------------------------------------------------------------------
    private int page = 0;
    private Module selected;
    private Module binding;
    private double listScroll, listTarget, inspScroll, inspTarget;
    private String query = "";
    private boolean searchFocused;

    private enum Kind { TOGGLE, ENUM, SLIDER, COLOR_HEADER, COLOR_SV, COLOR_HUE, COLOR_ALPHA }

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record Hit(Setting<?> setting, Kind kind, Rect rect) {}

    private record Drag(Setting<?> setting, Kind kind) {}

    /** Distinct animation key per role, so no two properties share a stored value. */
    private record Key(Object target, String role) {}

    private Drag dragging;
    private final Set<ColorSetting> expanded = new HashSet<>();
    private final Map<ColorSetting, float[]> hsv = new HashMap<>();

    private final List<Hit> hits = new ArrayList<>();
    private final List<Rect> railRects = new ArrayList<>();
    private final List<Rect> listRects = new ArrayList<>();
    private final List<Module> listModules = new ArrayList<>();
    private Rect searchBox, enableSwitch, bindChip, holdSwitch;
    /** The block search bar and list on Search's page. */
    private final SearchBlocksPanel searchBlocks = new SearchBlocksPanel();
    /** The packet search bar and list on PacketControl's page. */
    private final PacketListPanel packetList = new PacketListPanel();
    /** Page opened by each rail row, parallel to railRects. */
    private final List<Integer> railPages = new ArrayList<>();
    private final List<WaypointManager.Waypoint> listWaypoints = new ArrayList<>();
    private String selectedWaypoint;
    private long deleteArmedAt;
    private Rect wpVisibleSwitch, wpDeleteButton, wpShowAll, wpHideAll;

    public ClickGuiScreen() {
        super(Component.literal("Inky"));
    }

    /** The ClickGUI picked in Interface: this one, or the Modern one. */
    public static Screen create() {
        var look = dev.inky.client.module.modules.misc.Interface.INSTANCE;
        boolean modern = look != null && look.gui.getValue() == dev.inky.client.module.modules.misc.Interface.GuiStyle.MODERN;
        return modern ? new ModernGuiScreen() : new ClickGuiScreen();
    }

    /** True while either ClickGUI is the open screen. */
    public static boolean isOpen() {
        Screen s = net.minecraft.client.Minecraft.getInstance().gui.screen();
        return s instanceof ClickGuiScreen || s instanceof ModernGuiScreen;
    }

    // =============================================================================
    // Layout
    // =============================================================================

    /**
     * Picks the window scale. The combined GUI x UI scale is snapped to a whole number of screen
     * pixels per design unit: at fractional scales every glyph and edge is resampled, which is
     * what made text look soft. It is then stepped down if the window would not fit.
     */
    private void layout() {
        // Text, shapes and icons all rasterise at the exact on-screen pixel size, so the window can
        // use a fractional scale and fill the space it should, instead of snapping down to a
        // whole pixel ratio and rendering everything with fewer pixels than it could have.
        float fitH = Float.parseFloat(System.getProperty("inky.uiFit", "0.88"));
        float fit = Math.min(this.width * 0.80f / WIN_W, this.height * fitH / WIN_H);
        ui = Math.max(0.3f, Math.min(4f, fit));
        vw = Math.round(this.width / ui);
        vh = Math.round(this.height / ui);
        // Runs every frame: place from the live offset, read from the saved one only once.
        // Placing from the saved one each frame put the window back while it was being dragged.
        if (!offsetLoaded) {
            int[] saved = InkyClient.GUI_LAYOUT.get(LAYOUT_KEY);
            if (saved != null) { offsetX = saved[0]; offsetY = saved[1]; }
            offsetLoaded = true;
        }
        placeAt((vw - WIN_W) / 2 + offsetX, (vh - WIN_H) / 2 + offsetY);
    }

    // -- Moving the window ---------------------------------------------------------------------

    /** Where the window's offset from the centre is saved (GuiLayout, inky-gui.json). */
    private static final String LAYOUT_KEY = "clickgui";

    /** Where the window sits relative to the middle of the screen, kept as the screen resizes. */
    private int offsetX, offsetY;
    private boolean offsetLoaded;

    /** Set while the window is being dragged by its header: the grab point inside the window. */
    private double grabX = Double.NaN, grabY;
    private long lastHeaderClick;

    /**
     * Puts the window at this position, kept where it can always be grabbed again: the header
     * fully on screen top to bottom, and at least a strip of it across.
     */
    private void placeAt(int x, int y) {
        int keep = 140;
        winX = Math.max(keep - WIN_W, Math.min(vw - keep, x));
        winY = Math.max(0, Math.min(vh - HEADER_H, y));
        offsetX = winX - (vw - WIN_W) / 2;
        offsetY = winY - (vh - WIN_H) / 2;
    }

    private boolean onHeader(double mx, double my) {
        return mx >= winX && mx < winX + WIN_W && my >= winY && my < winY + HEADER_H
            && (searchBox == null || !searchBox.has(mx, my));
    }

    private void saveWindowPosition() {
        InkyClient.GUI_LAYOUT.set(LAYOUT_KEY, offsetX, offsetY, true);
    }

    private int bodyTop()    { return winY + HEADER_H; }
    private int bodyBottom() { return winY + WIN_H - FOOTER_H; }
    private int bodyH()      { return bodyBottom() - bodyTop(); }
    private int listX()      { return winX + RAIL_W; }
    private int inspectX()   { return winX + RAIL_W + LIST_W; }
    private int inspectW()   { return WIN_W - RAIL_W - LIST_W; }
    private int keybindRailY()  { return bodyBottom() - RAIL_ROW - 6; }
    private int waypointRailY() { return keybindRailY() - RAIL_ROW; }
    private boolean waypointPage() { return page == PAGE_WAYPOINTS && query.isEmpty(); }

    @Override
    protected void init() {
        layout();
        if (openedAt == 0) openedAt = System.currentTimeMillis();
    }

    // =============================================================================
    // Model
    // =============================================================================

    private List<Module> visibleModules() {
        List<Module> all = InkyClient.MODULE_MANAGER.getModules();
        if (!query.isEmpty()) {
            String q = query.toLowerCase(Locale.ROOT);
            List<Module> found = new ArrayList<>();
            for (Module m : all) if (score(m, q) >= 0) found.add(m);
            found.sort(Comparator.comparingInt((Module m) -> -score(m, q)).thenComparing(Module::getName));
            return found;
        }
        if (page == PAGE_WAYPOINTS) return List.of();
        if (page == PAGE_KEYBINDS) {
            List<Module> bound = new ArrayList<>();
            for (Module m : all) if (m.getKey() != GLFW.GLFW_KEY_UNKNOWN) bound.add(m);
            bound.sort(Comparator.comparingInt((Module m) -> m.getCategory().ordinal()).thenComparing(Module::getName));
            return bound;
        }
        return InkyClient.MODULE_MANAGER.getModulesByCategory(Category.values()[page]);
    }

    private static int score(Module m, String q) {
        String name = m.getName().toLowerCase(Locale.ROOT);
        if (name.startsWith(q)) return 100;
        if (name.contains(q)) return 80;
        if (subsequence(q, name)) return 60;
        if (m.getDescription().toLowerCase(Locale.ROOT).contains(q)) return 40;
        for (Setting<?> s : m.getSettings()) if (s.getName().toLowerCase(Locale.ROOT).contains(q)) return 20;
        return -1;
    }

    private static boolean subsequence(String needle, String hay) {
        int i = 0;
        for (int j = 0; j < hay.length() && i < needle.length(); j++) if (hay.charAt(j) == needle.charAt(i)) i++;
        return i == needle.length();
    }

    private String pageTitle() {
        if (!query.isEmpty()) return "Search";
        if (page == PAGE_KEYBINDS) return "Keybinds";
        if (page == PAGE_WAYPOINTS) return "Waypoints";
        return Category.values()[page].getDisplayName();
    }

    // =============================================================================
    // Paint
    // =============================================================================

    /**
     * Blurs everything already drawn (the world and the hotbar) exactly as vanilla menus do, honouring
     * the Menu Background Blurriness video setting. The window itself is drawn after this call in
     * the same stratum, so it stays sharp. Blur may only be requested once per frame, which is
     * why this lives in the background hook rather than being called ad hoc.
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        blurred = this.minecraft != null && this.minecraft.options.getMenuBackgroundBlurriness() >= 1.0F;
        if (dev.inky.client.module.modules.misc.StreamProof.active()) blurred = false; // a blurred world would show on stream
        if (blurred) g.blurBeforeThisStratum();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        long perf = Perf.start();
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
        Anim.beginFrame();
        layout();
        double mx = mouseX / ui, my = mouseY / ui;

        long now = System.currentTimeMillis();
        float appear;
        if (closingAt != 0) {
            float p = Math.min(1f, (now - closingAt) / (float) CLOSE_MS);
            appear = 1f - Anim.easeInOutCubic(p);
            if (p >= 1f && !closeScheduled) {
                closeScheduled = true;
                this.minecraft.execute(() -> ClickGuiScreen.super.onClose());
            }
        } else {
            appear = Anim.easeOutCubic(Math.min(1f, (now - openedAt) / (float) OPEN_MS));
        }

        g.pose().pushMatrix();
        g.pose().scale(ui, ui);
        Draw.setUiScale(ui);
        Draw.setOpacity(appear);
        try {
            Font font = this.font;
            hits.clear();

            // Dim the (blurred) world a little so the glass panel reads clearly.
            Draw.fill(g, 0, 0, vw, vh, Palette.alpha(0xFF000000, blurred ? 0.18f : 0.34f));

            // The window grows from 96% and rises a few units as it fades in.
            float grow = 0.96f + 0.04f * appear;
            float cx = winX + WIN_W / 2f, cy = winY + WIN_H / 2f;
            g.pose().pushMatrix();
            g.pose().translate(cx, cy + (1f - appear) * 10f);
            g.pose().scale(grow, grow);
            g.pose().translate(-cx, -cy);

            Theme.Spec th = Palette.theme.spec;
            Draw.shadow(g, winX, winY + 4, WIN_W, WIN_H, Palette.R_LG + 2, 26, Palette.WINDOW_SHADOW);
            if (th.glow > 0f) {
                // An accent halo around the window; pulsing themes breathe it slowly.
                float pulse = th.pulse ? 0.7f + 0.3f * (float) Math.sin(now / 420.0) : 1f;
                Draw.shadow(g, winX, winY, WIN_W, WIN_H, Palette.R_LG + 2, 18, Palette.alpha(Palette.accent, 0.42f * th.glow * pulse));
            }
            Draw.round(g, winX - 1, winY - 1, WIN_W + 2, WIN_H + 2, Palette.R_LG + 3, Palette.OUTLINE);
            Draw.round(g, winX, winY, WIN_W, WIN_H, Palette.R_LG + 2, blurred ? Palette.WINDOW_BLUR : Palette.WINDOW);

            header(g, font, mx, my);
            rail(g, font, mx, my);
            list(g, font, mx, my);
            inspector(g, font, mx, my);
            footer(g, font);
            g.pose().popMatrix();
        } finally {
            Draw.setOpacity(1f);
            Draw.setUiScale(1f);
            g.pose().popMatrix();
        }
        Perf.end(Perf.SCREEN, perf);
    }

    private void header(GuiGraphicsExtractor g, Font font, double mx, double my) {
        Theme.Spec th = Palette.theme.spec;
        headerEffect(g, th);
        int ty = winY + (HEADER_H - 10) / 2;
        if (th.prompt) {
            int px = winX + PAD + 4;
            Draw.str(g, font, "inky@client", px, ty, Palette.accent, Draw.Face.BOLD_LG);
            px += Draw.width(font, "inky@client", Draw.Face.BOLD_LG);
            Draw.str(g, font, ":~$", px, ty, Palette.TEXT_MID, Draw.Face.BOLD_LG);
            px += Draw.width(font, ":~$", Draw.Face.BOLD_LG) + 4;
            if ((System.currentTimeMillis() / 530) % 2 == 0) Draw.fill(g, px, ty + 1, px + 6, ty + 10, Palette.accent);
        } else {
            Draw.str(g, font, "INKY", winX + PAD + 4, ty, Palette.accent, Draw.Face.BOLD_LG);
            int bw = Draw.width(font, "INKY ", Draw.Face.BOLD_LG);
            Draw.str(g, font, "CLIENT", winX + PAD + 4 + bw, ty, Palette.TEXT_HI, Draw.Face.BOLD_LG);
        }

        int sw = 210, sh = 26;
        searchBox = new Rect(winX + WIN_W - PAD - sw, winY + (HEADER_H - sh) / 2, sw, sh);
        float focus = Anim.to(new Key(this, "search"), searchFocused ? 1f : 0f, Anim.FAST);
        float hover = Anim.on(new Key(searchBox == null ? this : this, "searchHover"), searchBox.has(mx, my));
        if (focus > 0.01f) {
            Draw.round(g, searchBox.x() - 1, searchBox.y() - 1, sw + 2, sh + 2, sh / 2 + 1, Palette.alpha(Palette.accent, 0.55f * focus));
        }
        Draw.round(g, searchBox.x(), searchBox.y(), sw, sh, sh / 2,
                Palette.blend(Palette.blend(Palette.SURFACE, Palette.SURFACE_2, hover * 0.6f), Palette.SURFACE_2, focus));
        Icons.search(g, searchBox.x() + 11, searchBox.y() + 9, searchFocused ? Palette.accent : Palette.TEXT_LO);

        boolean empty = query.isEmpty();
        Draw.str(g, font, empty && !searchFocused ? "Search modules" : query,
                searchBox.x() + 26, searchBox.y() + 9, empty && !searchFocused ? Palette.TEXT_LO : Palette.TEXT_HI);
        if (searchFocused && (System.currentTimeMillis() / 530) % 2 == 0) {
            int cx = searchBox.x() + 26 + Draw.width(font, query);
            Draw.fill(g, cx, searchBox.y() + 7, cx + 1, searchBox.y() + sh - 7, Palette.accent);
        }
        if (empty && !searchFocused) {
            Draw.strRight(g, font, "Ctrl F", searchBox.x() + sw - 12, searchBox.y() + 10, Palette.TEXT_LO, Draw.Face.SM);
        }

        headerLine(g, th);
    }

    /** The theme's effect behind the header, kept below the rounded top corners. */
    private void headerEffect(GuiGraphicsExtractor g, Theme.Spec th) {
        int x0 = winX + 1, x1 = winX + WIN_W - 1, bot = winY + HEADER_H;
        int inset = Math.round((Palette.R_LG + 2) * Palette.radiusScale);
        int top = winY + Math.max(1, inset);
        long now = System.currentTimeMillis();
        switch (th.header) {
            // Washes fade in towards the header line, so their top edge never shows as a band.
            case GRADIENT -> Draw.gradient(g, x0, top, x1, bot, Palette.alpha(Palette.accent, 0f), Palette.alpha(Palette.accent, 0.16f));
            case AURORA -> {
                // Slow bands of colour drifting across the header, fading out downwards.
                int strips = 40, span = x1 - x0;
                for (int i = 0; i < strips; i++) {
                    double phase = now / 1700.0 + i * 0.21;
                    float t = 0.5f + 0.5f * (float) Math.sin(phase);
                    float strength = 0.13f + 0.09f * (float) Math.sin(phase * 0.63 + i * 0.35);
                    int c = Palette.blend(Palette.accent, Palette.accent2, t);
                    Draw.gradient(g, x0 + span * i / strips, top, x0 + span * (i + 1) / strips, bot,
                            Palette.alpha(c, 0f), Palette.alpha(c, strength * 1.3f));
                }
            }
            case SCAN -> {
                for (int yy = top; yy < bot - 2; yy += 3) Draw.fill(g, x0, yy, x1, yy + 1, Palette.alpha(Palette.accent, 0.035f));
            }
            case STRIPE -> Draw.hgradient(g, winX + inset, winY, winX + WIN_W - inset, winY + 2, Palette.accent, Palette.accent2);
            case PLAIN -> { }
        }
    }

    /** The line under the header: a hairline, a gradient, or a gradient with a travelling sweep. */
    private void headerLine(GuiGraphicsExtractor g, Theme.Spec th) {
        int x0 = winX + 1, x1 = winX + WIN_W - 1, y = winY + HEADER_H - 1;
        switch (th.header) {
            case GRADIENT, AURORA -> Draw.hgradient(g, x0, y, x1, y + 1, Palette.alpha(Palette.accent, 0.6f), Palette.alpha(Palette.accent2, 0.6f));
            case SCAN -> {
                Draw.hgradient(g, x0, y, x1, y + 1, Palette.alpha(Palette.accent, 0.75f), Palette.alpha(Palette.accent2, 0.75f));
                float p = (System.currentTimeMillis() % 2600L) / 2600f;
                int sx = x0 + Math.round((x1 - x0 - 80) * p);
                Draw.hgradient(g, sx, y - 1, sx + 40, y + 1, Palette.alpha(Palette.accent, 0f), Palette.accent);
                Draw.hgradient(g, sx + 40, y - 1, sx + 80, y + 1, Palette.accent, Palette.alpha(Palette.accent, 0f));
            }
            default -> Draw.fill(g, x0, y, x1, y + 1, Palette.LINE);
        }
    }

    /**
     * Marks the selected row in the theme's style: a tinted bar, an accent fill, a glowing
     * outline, or a terminal-style bracket.
     */
    private void selectionMark(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, int tint, float vis, boolean rail) {
        Theme.Spec th = Palette.theme.spec;
        switch (th.select) {
            case BAR -> {
                Draw.round(g, x, y, w, h, Palette.R_MD, Palette.alpha(rail ? Palette.SURFACE_2 : Palette.SURFACE_3, vis));
                if (rail) Draw.round(g, x, y + 7, 3, h - 14, 1, Palette.alpha(tint, vis));
            }
            case FILL -> {
                Draw.round(g, x, y, w, h, Palette.R_MD, Palette.alpha(Palette.blend(Palette.SURFACE_2, Palette.accent, 0.2f), vis));
                if (rail) {
                    Draw.gradientPill(g, x + 6, y + h - 3, w - 12, 2, Palette.alpha(Palette.accent, vis),
                            Palette.alpha(th.gradient ? Palette.accent2 : Palette.accent, vis * (th.gradient ? 1f : 0.25f)));
                }
            }
            case OUTLINE -> {
                Draw.shadow(g, x, y, w, h, Palette.R_SM, 6, Palette.alpha(Palette.accent, 0.22f * vis));
                Draw.round(g, x, y, w, h, Palette.R_MD, Palette.alpha(Palette.SURFACE_2, vis * 0.8f));
                Draw.border(g, x, y, w, h, Palette.alpha(Palette.accent, 0.8f * vis));
            }
            case BRACKET -> {
                Draw.fill(g, x, y, x + w, y + h, Palette.alpha(Palette.SURFACE_2, vis));
                Draw.fill(g, x, y, x + 2, y + h, Palette.alpha(Palette.accent, vis));
                Draw.hgradient(g, x + 2, y + h - 1, x + w, y + h, Palette.alpha(Palette.accent, 0.6f * vis), Palette.alpha(Palette.accent, 0f));
            }
        }
    }

    private String label(String s) {
        return Palette.theme.spec.uppercase ? s.toUpperCase(Locale.ROOT) : s;
    }

    private void rail(GuiGraphicsExtractor g, Font font, double mx, double my) {
        railRects.clear();
        railPages.clear();
        g.enableScissor(winX, bodyTop(), winX + RAIL_W, bodyBottom());

        int y = bodyTop() + 12;
        Draw.str(g, font, "CATEGORIES", winX + PAD + 4, y, Palette.TEXT_LO, Draw.Face.SM);
        y += 16;
        railIndicator(g, y);

        for (Category c : Category.values()) {
            int on = 0;
            List<Module> in = InkyClient.MODULE_MANAGER.getModulesByCategory(c);
            if (in.isEmpty()) continue; // Baritone, when it is not installed
            for (Module m : in) if (m.isEnabled()) on++;
            Rect r = new Rect(winX + 8, y, RAIL_W - 16, RAIL_ROW - 4);
            railRects.add(r);
            railPages.add(c.ordinal());
            railRow(g, font, r, c.getDisplayName(), on, c.getColor(), Icons.forCategory(c),
                    query.isEmpty() && page == c.ordinal(), r.has(mx, my), c);
            y += RAIL_ROW;
        }

        int bound = 0;
        for (Module m : InkyClient.MODULE_MANAGER.getModules()) if (m.getKey() != GLFW.GLFW_KEY_UNKNOWN) bound++;
        Rect wp = new Rect(winX + 8, waypointRailY(), RAIL_W - 16, RAIL_ROW - 4);
        Draw.fill(g, winX + PAD, wp.y() - 8, winX + RAIL_W - PAD, wp.y() - 7, Palette.LINE);
        railRects.add(wp);
        railPages.add(PAGE_WAYPOINTS);
        railRow(g, font, wp, "Waypoints", WaypointManager.INSTANCE.current().size(), Palette.TEXT_MID, Icons.PIN,
                query.isEmpty() && page == PAGE_WAYPOINTS, wp.has(mx, my), "waypoints");

        Rect kb = new Rect(winX + 8, keybindRailY(), RAIL_W - 16, RAIL_ROW - 4);
        railRects.add(kb);
        railPages.add(PAGE_KEYBINDS);
        railRow(g, font, kb, "Keybinds", bound, Palette.TEXT_MID, Icons.KEYBOARD,
                query.isEmpty() && page == PAGE_KEYBINDS, kb.has(mx, my), "keybinds");

        g.disableScissor();
        Draw.fill(g, listX(), bodyTop(), listX() + 1, bodyBottom(), Palette.LINE);
    }

    /** The selected-category highlight, eased towards the active row so it slides rather than jumps. */
    private void railIndicator(GuiGraphicsExtractor g, int firstRowY) {
        boolean show = query.isEmpty();
        double target = page == PAGE_KEYBINDS ? keybindRailY()
                : page == PAGE_WAYPOINTS ? waypointRailY()
                : firstRowY + page * RAIL_ROW;
        if (Double.isNaN(railIndicatorY)) railIndicatorY = target;
        railIndicatorY = Anim.step(railIndicatorY, target, Anim.MEDIUM);
        float vis = Anim.to(new Key(this, "railIndicator"), show ? 1f : 0f, Anim.FAST);
        if (vis < 0.01f) return;
        int ry = (int) Math.round(railIndicatorY);
        int tint = page >= PAGE_KEYBINDS ? Palette.TEXT_MID : Category.values()[page].getColor();
        selectionMark(g, this.font, winX + 8, ry, RAIL_W - 16, RAIL_ROW - 4, tint, vis, true);
    }

    private void railRow(GuiGraphicsExtractor g, Font font, Rect r, String label, int count, int tint,
                         Icons.Icon icon, boolean sel, boolean hover, Object id) {
        float h = Anim.on(new Key(id, "railHover"), hover && !sel);
        if (h > 0.01f) Draw.round(g, r.x(), r.y(), r.w(), r.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_2, h * 0.45f));

        int cy = r.y() + (r.h() - 8) / 2;
        Icons.draw(g, icon, r.x() + 12, cy, sel ? tint : Palette.blend(Palette.TEXT_LO, Palette.TEXT_MID, h));
        Draw.str(g, font, label, r.x() + 28, cy, sel ? Palette.TEXT_HI : Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, h));

        if (count > 0) {
            String c = String.valueOf(count);
            int cw = Math.max(16, Draw.width(font, c, Draw.Face.SM) + 10);
            int cx = r.x() + r.w() - cw - 8;
            Draw.round(g, cx, r.y() + (r.h() - 14) / 2, cw, 14, 7, Palette.alpha(Palette.accent, 0.18f));
            Draw.str(g, font, c, cx + (cw - Draw.width(font, c, Draw.Face.SM)) / 2, r.y() + (r.h() - 7) / 2, Palette.accent, Draw.Face.SM);
        }
    }

    private void list(GuiGraphicsExtractor g, Font font, double mx, double my) {
        listRects.clear();
        listModules.clear();
        listModules.addAll(visibleModules());
        if (waypointPage()) { waypointList(g, font, mx, my); return; }

        int x = listX() + 1, top = bodyTop(), bot = bodyBottom();
        Draw.str(g, font, label(pageTitle()), x + PAD, top + 12, Palette.TEXT_HI, Draw.Face.BOLD);
        Draw.strRight(g, font, listModules.size() + (listModules.size() == 1 ? " module" : " modules"),
                x + LIST_W - PAD - 2, top + 13, Palette.TEXT_LO, Draw.Face.SM);

        int listTop = top + 32;
        int visible = bot - listTop;
        int full = listModules.size() * LIST_ROW + 8;
        listTarget = Math.max(Math.min(0, visible - full), Math.min(0, listTarget));
        listScroll = Anim.step(listScroll, listTarget, Anim.MEDIUM);

        float pageT = Anim.easeOutCubic(Math.min(1f, (System.currentTimeMillis() - pageAt) / (float) PAGE_MS));
        float outer = Draw.opacity();
        Draw.setOpacity(outer * (0.35f + 0.65f * pageT));
        g.pose().pushMatrix();
        g.pose().translate((1f - pageT) * 10f, 0f);

        g.enableScissor(x, listTop, x + LIST_W - 1, bot);
        int y = listTop + (int) Math.round(listScroll);
        listIndicator(g, x, listTop);
        for (Module m : listModules) {
            Rect r = new Rect(x + 8, y, LIST_W - 20, LIST_CARD);
            listRects.add(r);
            if (y + LIST_CARD >= listTop && y <= bot) moduleRow(g, font, m, r, mx, my, my >= listTop && my < bot);
            y += LIST_ROW;
        }
        g.disableScissor();
        g.pose().popMatrix();
        Draw.setOpacity(outer);

        if (listModules.isEmpty()) {
            String msg = !query.isEmpty() ? "No modules match" : (page == PAGE_KEYBINDS ? "Middle click a module to bind it" : "Nothing here");
            Draw.strCentered(g, font, msg, x + LIST_W / 2, listTop + 24, Palette.TEXT_LO);
        }
        scrollbar(g, x + LIST_W - 7, listTop, visible, full, listScroll);
        Draw.fill(g, inspectX(), bodyTop(), inspectX() + 1, bodyBottom(), Palette.LINE);
    }

    // -- Waypoints page ---------------------------------------------------------------

    private void waypointList(GuiGraphicsExtractor g, Font font, double mx, double my) {
        listWaypoints.clear();
        listWaypoints.addAll(WaypointManager.INSTANCE.current());
        int x = listX() + 1, top = bodyTop(), bot = bodyBottom();
        int n = listWaypoints.size();
        Draw.str(g, font, "Waypoints", x + PAD, top + 12, Palette.TEXT_HI, Draw.Face.BOLD);
        Draw.strRight(g, font, n + (n == 1 ? " waypoint" : " waypoints"), x + LIST_W - PAD - 2, top + 13, Palette.TEXT_LO, Draw.Face.SM);

        int listTop = top + 32;
        int visible = bot - listTop;
        int full = n * LIST_ROW + 8;
        listTarget = Math.max(Math.min(0, visible - full), Math.min(0, listTarget));
        listScroll = Anim.step(listScroll, listTarget, Anim.MEDIUM);

        float pageT = Anim.easeOutCubic(Math.min(1f, (System.currentTimeMillis() - pageAt) / (float) PAGE_MS));
        float outer = Draw.opacity();
        Draw.setOpacity(outer * (0.35f + 0.65f * pageT));
        g.pose().pushMatrix();
        g.pose().translate((1f - pageT) * 10f, 0f);

        g.enableScissor(x, listTop, x + LIST_W - 1, bot);
        int y = listTop + (int) Math.round(listScroll);
        boolean inView = my >= listTop && my < bot;
        for (WaypointManager.Waypoint w : listWaypoints) {
            Rect r = new Rect(x + 8, y, LIST_W - 20, LIST_CARD);
            listRects.add(r);
            if (y + LIST_CARD >= listTop && y <= bot) waypointRow(g, font, w, r, mx, my, inView);
            y += LIST_ROW;
        }
        g.disableScissor();
        g.pose().popMatrix();
        Draw.setOpacity(outer);

        if (n == 0) {
            boolean inWorld = !WaypointManager.worldKey().equals("unknown");
            Draw.strCentered(g, font, inWorld ? "No waypoints yet" : "Join a world to see its waypoints",
                    x + LIST_W / 2, listTop + 24, Palette.TEXT_MID);
            if (inWorld) Draw.strCentered(g, font, "Press N in game to add one", x + LIST_W / 2, listTop + 38, Palette.TEXT_LO);
        }
        scrollbar(g, x + LIST_W - 7, listTop, visible, full, listScroll);
        Draw.fill(g, inspectX(), bodyTop(), inspectX() + 1, bodyBottom(), Palette.LINE);
    }

    private static Object waypointId(WaypointManager.Waypoint w) {
        return "wp:" + w.name().toLowerCase(Locale.ROOT);
    }

    private void waypointRow(GuiGraphicsExtractor g, Font font, WaypointManager.Waypoint w, Rect r, double mx, double my, boolean inView) {
        Object id = waypointId(w);
        boolean hover = inView && r.has(mx, my);
        boolean sel = w.name().equalsIgnoreCase(String.valueOf(selectedWaypoint));
        float s = Anim.on(new Key(id, "rowSel"), sel);
        float h = Anim.on(new Key(id, "rowHover"), hover && !sel);
        if (s > 0.01f) Draw.round(g, r.x(), r.y(), r.w(), r.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_3, s));
        if (h > 0.01f) Draw.round(g, r.x(), r.y(), r.w(), r.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_2, h * 0.5f));

        float shown = Anim.to(new Key(id, "visible"), w.hidden() ? 0f : 1f, Anim.FAST);
        Draw.dot(g, r.x() + 8, r.y() + r.h() / 2 - 3, 6, Palette.alpha(w.color(), 0.3f + 0.7f * shown));

        int textX = r.x() + 20, textW = r.w() - 20 - 40;
        Draw.str(g, font, ellipsize(font, w.name(), textW, Draw.Face.BASE), textX, r.y() + 5,
                Palette.blend(Palette.TEXT_LO, Palette.TEXT_HI, shown));
        String sub = w.x() + " " + w.y() + " " + w.z() + "  \u00b7  " + shortDimension(w.dimension());
        Draw.str(g, font, ellipsize(font, sub, textW, Draw.Face.SM), textX, r.y() + 18, Palette.TEXT_LO, Draw.Face.SM);

        toggle(g, new Rect(r.x() + r.w() - 8 - SWITCH_W, r.y() + (r.h() - SWITCH_H) / 2, SWITCH_W, SWITCH_H), shown);
    }

    private void waypointInspector(GuiGraphicsExtractor g, Font font, double mx, double my) {
        int x = inspectX() + 1, w = inspectW() - 1, top = bodyTop(), bot = bodyBottom();
        int cx = x + PAD, cw = w - PAD * 2 - 6;
        WaypointManager.Waypoint wp = selectedWaypoint == null ? null : WaypointManager.INSTANCE.find(selectedWaypoint);

        if (wp == null) {
            int cy = top + bodyH() / 2 - 30;
            Icons.draw(g, Icons.PIN, x + w / 2 - 4, cy, Palette.TEXT_LO);
            Draw.strCentered(g, font, "Select a waypoint", x + w / 2, cy + 16, Palette.TEXT_MID);
            Draw.strCentered(g, font, "to hide it or delete it", x + w / 2, cy + 30, Palette.TEXT_LO);
            bulkButtons(g, font, cx, bot - 36, cw, mx, my);
            return;
        }

        int y = top + 14;
        Draw.str(g, font, ellipsize(font, wp.name(), cw, Draw.Face.BOLD_LG), cx, y, Palette.TEXT_HI, Draw.Face.BOLD_LG);
        y += 18;
        Draw.dot(g, cx, y + 1, 6, wp.color());
        String kind = (wp.death() ? "DEATH  \u00b7  " : "") + shortDimension(wp.dimension()).toUpperCase(Locale.ROOT);
        Draw.str(g, font, kind, cx + 11, y, Palette.TEXT_MID, Draw.Face.SM);
        y += 22;

        y = section(g, font, "LOCATION", cx, y, cw);
        y = infoRow(g, font, "Coordinates", wp.x() + "   " + wp.y() + "   " + wp.z(), cx, y, cw);
        String dist = distanceTo(wp);
        if (dist != null) y = infoRow(g, font, "Distance", dist, cx, y, cw);
        y += 10;

        y = section(g, font, "OPTIONS", cx, y, cw);
        int rowH = 26;
        Rect row = new Rect(cx - 6, y, cw + 12, rowH);
        float rh = Anim.on(new Key(waypointId(wp), "visibleRowHover"), row.has(mx, my));
        if (rh > 0.01f) Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_2, rh * 0.7f));
        Draw.str(g, font, "Show in world", cx, y + (rowH - 8) / 2, wp.hidden() ? Palette.TEXT_MID : Palette.TEXT_HI);
        toggle(g, new Rect(cx + cw - SWITCH_W, y + (rowH - SWITCH_H) / 2, SWITCH_W, SWITCH_H),
                Anim.to(new Key(waypointId(wp), "visible"), wp.hidden() ? 0f : 1f, Anim.FAST));
        wpVisibleSwitch = row;
        y += rowH + 14;

        boolean armed = System.currentTimeMillis() - deleteArmedAt < DELETE_CONFIRM_MS;
        wpDeleteButton = new Rect(cx, y, cw, 24);
        boolean hover = wpDeleteButton.has(mx, my);
        Draw.round(g, cx, y, cw, 24, Palette.R_MD, Palette.alpha(Palette.DANGER, armed ? 0.9f : (hover ? 0.28f : 0.16f)));
        Draw.strCentered(g, font, armed ? "Click again to delete" : "Delete waypoint", cx + cw / 2, y + 8,
                armed ? 0xFFFFFFFF : Palette.DANGER);

        bulkButtons(g, font, cx, bot - 36, cw, mx, my);
    }

    private void bulkButtons(GuiGraphicsExtractor g, Font font, int x, int y, int w, double mx, double my) {
        if (WaypointManager.INSTANCE.current().isEmpty()) return;
        int bw = (w - 8) / 2;
        wpShowAll = new Rect(x, y, bw, 22);
        wpHideAll = new Rect(x + bw + 8, y, bw, 22);
        chip(g, font, wpShowAll, "Show all", mx, my);
        chip(g, font, wpHideAll, "Hide all", mx, my);
    }

    private static void chip(GuiGraphicsExtractor g, Font font, Rect r, String label, double mx, double my) {
        Draw.round(g, r.x(), r.y(), r.w(), r.h(), Palette.R_SM, r.has(mx, my) ? Palette.SURFACE_3 : Palette.SURFACE_2);
        Draw.strCentered(g, font, label, r.x() + r.w() / 2, r.y() + 7, Palette.TEXT_HI);
    }

    private int infoRow(GuiGraphicsExtractor g, Font font, String label, String value, int x, int y, int w) {
        int h = 22;
        Draw.str(g, font, label, x, y + (h - 8) / 2, Palette.TEXT_MID);
        Draw.strRight(g, font, value, x + w, y + (h - 8) / 2, Palette.TEXT_HI);
        return y + h;
    }

    private String distanceTo(WaypointManager.Waypoint wp) {
        if (this.minecraft == null || this.minecraft.player == null || !wp.dimension().equals(WaypointManager.dimension())) return null;
        double d = Math.sqrt(this.minecraft.player.distanceToSqr(wp.x() + 0.5, wp.y(), wp.z() + 0.5));
        return d >= 1000 ? String.format(Locale.ROOT, "%.1f km", d / 1000.0) : Math.round(d) + " m";
    }

    private static String shortDimension(String id) {
        return switch (id) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> pretty(id.substring(id.indexOf(':') + 1));
        };
    }

    private static String ellipsize(Font font, String s, int max, Draw.Face face) {
        if (Draw.width(font, s, face) <= max) return s;
        int end = s.length();
        while (end > 0 && Draw.width(font, s.substring(0, end) + "...", face) > max) end--;
        return s.substring(0, end) + "...";
    }

    private void deleteSelectedWaypoint() {
        if (selectedWaypoint == null) return;
        long now = System.currentTimeMillis();
        if (now - deleteArmedAt < DELETE_CONFIRM_MS) {
            if (WaypointManager.INSTANCE.remove(selectedWaypoint)) {
                InkyClient.NOTIFICATIONS.push(selectedWaypoint + " deleted", false);
            }
            selectedWaypoint = null;
            deleteArmedAt = 0;
        } else {
            deleteArmedAt = now;
        }
    }

    /** The selected-module highlight, eased towards the selected row and scrolled with the list. */
    private void listIndicator(GuiGraphicsExtractor g, int x, int listTop) {
        int index = selected == null ? -1 : listModules.indexOf(selected);
        float vis = Anim.to(new Key(this, "listIndicator"), index >= 0 ? 1f : 0f, Anim.FAST);
        if (index < 0) { if (vis < 0.01f) listIndicatorY = Double.NaN; }
        else {
            double target = index * LIST_ROW;
            if (Double.isNaN(listIndicatorY)) listIndicatorY = target;
            listIndicatorY = Anim.step(listIndicatorY, target, Anim.MEDIUM);
        }
        if (vis < 0.01f || Double.isNaN(listIndicatorY)) return;
        int ry = listTop + (int) Math.round(listIndicatorY + listScroll);
        selectionMark(g, this.font, x + 8, ry, LIST_W - 20, LIST_CARD, Palette.accent, vis, false);
    }

    private void moduleRow(GuiGraphicsExtractor g, Font font, Module m, Rect r, double mx, double my, boolean inView) {
        boolean hover = inView && r.has(mx, my);
        boolean sel = m == selected;
        boolean on = m.isEnabled();

        float h = Anim.on(new Key(m, "rowHover"), hover && !sel);
        float s = Anim.on(new Key(m, "rowSel"), sel);
        if (h > 0.01f) Draw.round(g, r.x(), r.y(), r.w(), r.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_2, h * 0.5f));

        float t = Anim.to(new Key(m, "enabled"), on ? 1f : 0f, Anim.FAST);
        if (t > 0.01f) Draw.dot(g, r.x() + 9, r.y() + r.h() / 2 - 2, 5, Palette.alpha(Palette.accent, t));

        int textX = r.x() + 20;
        if (!query.isEmpty() || page == PAGE_KEYBINDS) {
            Icons.draw(g, Icons.forCategory(m.getCategory()), textX, r.y() + (r.h() - 8) / 2, m.getCategory().getColor());
            textX += 14;
        }
        Draw.str(g, font, m.getName(), textX, r.y() + (r.h() - 8) / 2,
                Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, Math.max(t, s)));

        Rect sw = new Rect(r.x() + r.w() - 8 - SWITCH_W, r.y() + (r.h() - SWITCH_H) / 2, SWITCH_W, SWITCH_H);
        toggle(g, sw, t);

        String bind = binding == m ? "press" : keyName(m.getKey());
        if (!bind.isEmpty()) {
            int bw = Draw.width(font, bind, Draw.Face.SM) + 10;
            int bx = sw.x() - bw - 8;
            Draw.round(g, bx, r.y() + (r.h() - 14) / 2, bw, 14, Palette.R_SM,
                    binding == m ? Palette.alpha(Palette.accent, 0.25f) : Palette.SURFACE_3);
            Draw.str(g, font, bind, bx + 5, r.y() + (r.h() - 7) / 2, binding == m ? Palette.accent : Palette.TEXT_LO, Draw.Face.SM);
        }
    }

    private void inspector(GuiGraphicsExtractor g, Font font, double mx, double my) {
        enableSwitch = null;
        bindChip = null;
        holdSwitch = null;
        wpVisibleSwitch = wpDeleteButton = wpShowAll = wpHideAll = null;
        if (waypointPage()) { waypointInspector(g, font, mx, my); return; }

        int x = inspectX() + 1, w = inspectW() - 1, top = bodyTop(), bot = bodyBottom();
        if (selected == null) {
            int cy = top + bodyH() / 2 - 18;
            Icons.draw(g, Icons.SLIDERS, x + w / 2 - 4, cy, Palette.TEXT_LO);
            Draw.strCentered(g, font, "Select a module", x + w / 2, cy + 16, Palette.TEXT_MID);
            Draw.strCentered(g, font, "to view and change its settings", x + w / 2, cy + 30, Palette.TEXT_LO);
            return;
        }

        int cx = x + PAD, cw = w - PAD * 2 - 6;
        inspScroll = Anim.step(inspScroll, inspTarget, Anim.MEDIUM);

        g.enableScissor(x, top, x + w, bot);
        int y = top + 14 + (int) Math.round(inspScroll);

        // Title row with the module's own on/off switch.
        Draw.str(g, font, selected.getName(), cx, y, Palette.TEXT_HI, Draw.Face.BOLD_LG);
        enableSwitch = new Rect(cx + cw - SWITCH_W, y - 2, SWITCH_W, SWITCH_H);
        toggle(g, enableSwitch, Anim.to(new Key(selected, "enabled"), selected.isEnabled() ? 1f : 0f, Anim.FAST));
        y += 16;
        Draw.str(g, font, selected.getCategory().getDisplayName().toUpperCase(Locale.ROOT), cx, y,
                selected.getCategory().getColor(), Draw.Face.SM);
        y += 14;
        for (String line : wrap(font, selected.getDescription(), cw)) {
            Draw.str(g, font, line, cx, y, Palette.TEXT_MID);
            y += font.lineHeight + 3;
        }
        y += 10;

        // Keybind.
        y = section(g, font, "KEYBIND", cx, y, cw);
        int rowH = 26;
        String label = binding == selected ? "Press a key" :
                (selected.getKey() == GLFW.GLFW_KEY_UNKNOWN ? "None" : keyName(selected.getKey()));
        int chipW = Math.max(56, Draw.width(font, label, Draw.Face.SM) + 18);
        bindChip = new Rect(cx, y + (rowH - 18) / 2, chipW, 18);
        boolean chipHover = bindChip.has(mx, my);
        Draw.round(g, bindChip.x(), bindChip.y(), chipW, 18, Palette.R_SM,
                binding == selected ? Palette.alpha(Palette.accent, 0.25f) : (chipHover ? Palette.SURFACE_3 : Palette.SURFACE_2));
        Draw.str(g, font, label, bindChip.x() + (chipW - Draw.width(font, label, Draw.Face.SM)) / 2, bindChip.y() + 6,
                binding == selected ? Palette.accent : Palette.TEXT_HI, Draw.Face.SM);
        Draw.strRight(g, font, "Hold", cx + cw - 38, y + (rowH - 8) / 2, Palette.TEXT_LO);
        holdSwitch = new Rect(cx + cw - 6 - SWITCH_W, y + (rowH - SWITCH_H) / 2, SWITCH_W, SWITCH_H);
        toggle(g, holdSwitch, Anim.to(new Key(selected, "hold"), selected.isHoldMode() ? 1f : 0f, Anim.FAST));
        y += rowH + 12;

        // Search: a bar to add any block in the game, and the blocks added.
        if (selected instanceof dev.inky.client.module.modules.render.Search search) {
            y = section(g, font, "BLOCKS", cx, y, cw);
            y = searchBlocks.draw(g, font, search, cx, y, cw, mx, my) + 6;
        }
        // PacketControl: a bar to add any packet in the game, and the packets added.
        if (selected instanceof dev.inky.client.module.modules.misc.PacketControl control) {
            y = section(g, font, "PACKETS", cx, y, cw);
            y = packetList.draw(g, font, control, cx, y, cw, mx, my, top, bot) + 6;
        }

        // Settings.
        List<Setting<?>> shown = new ArrayList<>();
        for (Setting<?> s : selected.getSettings()) if (s.isVisible()) shown.add(s);
        if (!shown.isEmpty()) {
            y = section(g, font, "SETTINGS", cx, y, cw);
            for (Setting<?> s : shown) y = settingRow(g, font, s, cx, y, cw, mx, my);
        }

        int contentH = y - (int) Math.round(inspScroll) - top + 12;
        inspTarget = Math.max(Math.min(0, bodyH() - contentH), Math.min(0, inspTarget));
        g.disableScissor();
        scrollbar(g, x + w - 7, top, bodyH(), contentH, inspScroll);
        // PacketControl: the note on the packet under the mouse, over everything else on the page.
        if (selected instanceof dev.inky.client.module.modules.misc.PacketControl) packetList.drawTip(g, font, mx, my, x, w, top, bot);
    }

    private int section(GuiGraphicsExtractor g, Font font, String title, int x, int y, int w) {
        Draw.str(g, font, title, x, y, Palette.TEXT_LO, Draw.Face.SM);
        int lx = x + Draw.width(font, title, Draw.Face.SM) + 8;
        Draw.fill(g, lx, y + 3, x + w, y + 4, Palette.LINE);
        return y + 14;
    }

    private int settingRow(GuiGraphicsExtractor g, Font font, Setting<?> s, int x, int y, int w, double mx, double my) {
        if (s instanceof BooleanSetting bs) {
            int h = 26;
            Rect row = new Rect(x - 6, y, w + 12, h);
            hover(g, row, s, mx, my);
            Draw.str(g, font, s.getName(), x, y + (h - 8) / 2, bs.get() ? Palette.TEXT_HI : Palette.TEXT_MID);
            toggle(g, new Rect(x + w - SWITCH_W, y + (h - SWITCH_H) / 2, SWITCH_W, SWITCH_H),
                    Anim.to(new Key(s, "toggle"), bs.get() ? 1f : 0f, Anim.FAST));
            hits.add(new Hit(s, Kind.TOGGLE, row));
            return y + h + 2;
        }

        if (s instanceof EnumSetting<?> es) {
            int h = 26;
            Rect row = new Rect(x - 6, y, w + 12, h);
            hover(g, row, s, mx, my);
            Draw.str(g, font, s.getName(), x, y + (h - 8) / 2, Palette.TEXT_MID);
            String val = pretty(es.getValue().name());
            int vw2 = Draw.width(font, val, Draw.Face.SM);
            int chipW = vw2 + 34;
            Rect chip = new Rect(x + w - chipW, y + (h - 18) / 2, chipW, 18);
            Draw.round(g, chip.x(), chip.y(), chip.w(), chip.h(), Palette.R_SM, Palette.SURFACE_2);
            Draw.str(g, font, "<", chip.x() + 6, chip.y() + 6, Palette.TEXT_LO, Draw.Face.SM);
            Draw.str(g, font, ">", chip.x() + chip.w() - 11, chip.y() + 6, Palette.TEXT_LO, Draw.Face.SM);
            Draw.str(g, font, val, chip.x() + (chipW - vw2) / 2, chip.y() + 6, Palette.accent, Draw.Face.SM);
            hits.add(new Hit(s, Kind.ENUM, row));
            return y + h + 2;
        }

        if (s instanceof NumberSetting<?> ns) {
            int h = 38;
            Rect row = new Rect(x - 6, y, w + 12, h);
            hover(g, row, s, mx, my);
            Draw.str(g, font, s.getName(), x, y + 7, Palette.TEXT_MID);
            String val = format(ns.asDouble());
            Draw.strRight(g, font, val, x + w, y + 8, Palette.TEXT_HI, Draw.Face.SM);

            Rect track = new Rect(x, y + 25, w, 4);
            float f = Anim.to(new Key(s, "slider"), (float) ns.fraction(), Anim.FAST * 1.5f);
            sliderBar(g, track, f, dragging != null && dragging.setting() == s);
            hits.add(new Hit(s, Kind.SLIDER, new Rect(track.x() - 4, y + 16, track.w() + 8, 20)));
            return y + h + 2;
        }

        if (s instanceof ColorSetting cs) {
            int h = 26;
            Rect row = new Rect(x - 6, y, w + 12, h);
            hover(g, row, s, mx, my);
            Draw.str(g, font, s.getName(), x, y + (h - 8) / 2, Palette.TEXT_MID);
            String hex = String.format("#%06X", cs.rgb());
            Draw.strRight(g, font, hex, x + w - 30, y + (h - 7) / 2, Palette.TEXT_LO, Draw.Face.SM);
            checker(g, x + w - 22, y + (h - 14) / 2, 22, 14);
            Draw.round(g, x + w - 22, y + (h - 14) / 2, 22, 14, Palette.R_SM, cs.argb());
            hits.add(new Hit(s, Kind.COLOR_HEADER, row));
            y += h + 2;

            if (expanded.contains(cs)) y = colorPicker(g, cs, x, y, w);
            return y;
        }

        return y;
    }

    /** HSV picker: saturation/value square, hue bar, alpha bar. */
    private int colorPicker(GuiGraphicsExtractor g, ColorSetting cs, int x, int y, int w) {
        float[] state = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));

        // Saturation (x) and value (y) square, drawn as vertical gradient columns.
        Rect sv = new Rect(x, y + 4, w, SV_H);
        int cols = 40;
        for (int i = 0; i < cols; i++) {
            int x0 = sv.x() + Math.round(sv.w() * i / (float) cols);
            int x1 = sv.x() + Math.round(sv.w() * (i + 1) / (float) cols);
            int top = Palette.hsv(state[0], i / (float) (cols - 1), 1f);
            Draw.gradient(g, x0, sv.y(), x1, sv.y() + sv.h(), top, 0xFF000000);
        }
        int kx = sv.x() + Math.round(state[1] * sv.w());
        int ky = sv.y() + Math.round((1f - state[2]) * sv.h());
        Draw.dot(g, kx - 5, ky - 5, 10, 0xFFFFFFFF);
        Draw.dot(g, kx - 3, ky - 3, 6, 0xFF000000 | cs.rgb());
        hits.add(new Hit(cs, Kind.COLOR_SV, sv));
        y = sv.y() + sv.h() + 8;

        // Hue.
        Rect hue = new Rect(x, y, w, BAR_H);
        int segs = 36;
        for (int i = 0; i < segs; i++) {
            int x0 = hue.x() + Math.round(hue.w() * i / (float) segs);
            int x1 = hue.x() + Math.round(hue.w() * (i + 1) / (float) segs);
            Draw.fill(g, x0, hue.y(), x1, hue.y() + hue.h(), Palette.hsv(i / (float) segs, 1f, 1f));
        }
        barKnob(g, hue, state[0]);
        hits.add(new Hit(cs, Kind.COLOR_HUE, new Rect(hue.x(), hue.y() - 3, hue.w(), hue.h() + 6)));
        y += BAR_H + 8;

        // Alpha.
        Rect alpha = new Rect(x, y, w, BAR_H);
        checker(g, alpha.x(), alpha.y(), alpha.w(), alpha.h());
        for (int i = 0; i < segs; i++) {
            int x0 = alpha.x() + Math.round(alpha.w() * i / (float) segs);
            int x1 = alpha.x() + Math.round(alpha.w() * (i + 1) / (float) segs);
            Draw.fill(g, x0, alpha.y(), x1, alpha.y() + alpha.h(), Palette.alpha(cs.rgb(), i / (float) (segs - 1)));
        }
        barKnob(g, alpha, cs.a() / 255f);
        hits.add(new Hit(cs, Kind.COLOR_ALPHA, new Rect(alpha.x(), alpha.y() - 3, alpha.w(), alpha.h() + 6)));
        return y + BAR_H + 12;
    }

    private static void barKnob(GuiGraphicsExtractor g, Rect bar, float f) {
        int kx = bar.x() + Math.round(Palette.clamp01(f) * bar.w());
        Draw.fill(g, kx - 2, bar.y() - 3, kx + 2, bar.y() + bar.h() + 3, 0xFF000000);
        Draw.fill(g, kx - 1, bar.y() - 2, kx + 1, bar.y() + bar.h() + 2, 0xFFFFFFFF);
    }

    private static void checker(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Draw.fill(g, x, y, x + w, y + h, 0xFF9A9AA6);
        int s = 4;
        for (int yy = 0; yy < h; yy += s) {
            for (int xx = ((yy / s) % 2) * s; xx < w; xx += s * 2) {
                Draw.fill(g, x + xx, y + yy, x + Math.min(w, xx + s), y + Math.min(h, yy + s), 0xFFD6D6DE);
            }
        }
    }

    private void hover(GuiGraphicsExtractor g, Rect row, Setting<?> s, double mx, double my) {
        float h = Anim.on(new Key(s, "hover"), row.has(mx, my) && my >= bodyTop() && my < bodyBottom());
        if (h > 0.01f) Draw.round(g, row.x(), row.y(), row.w(), row.h(), Palette.R_MD, Palette.alpha(Palette.SURFACE_2, h * 0.7f));
    }

    /** A slider track filled to {@code f}, in the theme's style: pill, thin line, or segments. */
    private static void sliderBar(GuiGraphicsExtractor g, Rect track, float f, boolean active) {
        Theme.Spec th = Palette.theme.spec;
        int fill = Math.round(track.w() * f);
        switch (th.slider) {
            case PILL -> {
                Draw.pill(g, track.x(), track.y(), track.w(), track.h(), Palette.SURFACE_3);
                if (fill > 1) Draw.gradientPill(g, track.x(), track.y(), fill, track.h(), Palette.accent, Palette.gradientAt(f));
                int knob = active ? 12 : 10;
                Draw.dot(g, track.x() + fill - knob / 2, track.y() + 2 - knob / 2, knob, 0xFFFFFFFF);
            }
            case THIN -> {
                int cy = track.y() + 1;
                Draw.fill(g, track.x(), cy, track.x() + track.w(), cy + 2, Palette.SURFACE_3);
                if (fill > 0) Draw.hgradient(g, track.x(), cy, track.x() + fill, cy + 2, Palette.accent, Palette.gradientAt(f));
                int k = active ? 10 : 8, kx = track.x() + fill - k / 2, ky = cy + 1 - k / 2;
                if (th.glow > 0f) Draw.shadow(g, kx, ky, k, k, 2, 5, Palette.alpha(Palette.accent, 0.55f), false);
                Draw.round(g, kx, ky, k, k, 2, Palette.accent);
                Draw.round(g, kx + 2, ky + 2, k - 4, k - 4, 1, Palette.TEXT_HI);
            }
            case SEGMENTS -> {
                int n = 20, gap = 1;
                float segW = (track.w() - gap * (n - 1)) / (float) n;
                int lit = Math.round(f * n);
                for (int i = 0; i < n; i++) {
                    int sx = track.x() + Math.round(i * (segW + gap));
                    int ex = track.x() + Math.round(i * (segW + gap) + segW);
                    Draw.fill(g, sx, track.y() - 2, ex, track.y() + track.h() + 2, i < lit ? Palette.accent : Palette.SURFACE_3);
                }
            }
        }
    }

    /** Switch size and the margin around its knob. */
    private static final int SWITCH_W = 28, SWITCH_H = 16, SWITCH_INSET = 3;

    /** A switch whose knob position is {@code t} (0 off, 1 on). */
    private static void toggle(GuiGraphicsExtractor g, Rect r, float t) {
        Theme.Spec th = Palette.theme.spec;
        if (th.toggle == Theme.Toggle.CHECK) {
            // A square checkbox at the right end of the switch area; the fill grows in.
            int s = r.h(), bx = r.x() + r.w() - s, by = r.y();
            Draw.fill(g, bx + 1, by + 1, bx + s - 1, by + s - 1, Palette.SURFACE_2);
            Draw.border(g, bx, by, s, s, Palette.blend(Palette.BORDER_HI, Palette.accent, t));
            int inner = Math.round((s - 6) * t);
            if (inner > 0) {
                int ix = bx + (s - inner) / 2, iy = by + (s - inner) / 2;
                if (th.glow > 0f) Draw.shadow(g, ix, iy, inner, inner, 1, 4, Palette.alpha(Palette.accent, 0.6f * t), false);
                Draw.fill(g, ix, iy, ix + inner, iy + inner, Palette.accent);
            }
            return;
        }
        int on = Palette.blend(Palette.SURFACE_3, Palette.accent, t);
        int end = th.gradient && t > 0.01f ? Palette.blend(Palette.SURFACE_3, Palette.accent2, t) : on;
        // Drawn at the screen's own resolution: a smooth gradient and anti-aliased ends.
        int trackR = Draw.themedRadius(r.h() / 2);
        Draw.gradientRound(g, r.x(), r.y(), r.w(), r.h(), trackR, on, end);
        // The knob keeps a clear margin all round, and is rounded in proportion to the track, so
        // it matches it under any theme's roundness: a round knob in a pill, a soft square in a
        // rounded rectangle.
        int d = r.h() - SWITCH_INSET * 2;
        int kx = r.x() + SWITCH_INSET + Math.round((r.w() - r.h()) * t), ky = r.y() + SWITCH_INSET;
        float knobR = trackR * d / (float) r.h();
        // A soft shadow under the knob gives it the depth of a native switch (round knobs only;
        // under a squared knob it shows as a stray dark edge).
        if (Palette.radiusScale >= 0.9f) Draw.shadow(g, kx, ky + 1, d, d, d / 2, 2, 0x30000000, false);
        Draw.roundExact(g, kx, ky, d, d, knobR, Palette.blend(Palette.KNOB, 0xFFFFFFFF, t));
    }

    private void footer(GuiGraphicsExtractor g, Font font) {
        int y = bodyBottom();
        Draw.fill(g, winX + 1, y, winX + WIN_W - 1, y + 1, Palette.LINE);
        String hint = binding != null
                ? "Press a key to bind  \u00b7  Esc clears"
                : waypointPage()
                ? "Click to select  \u00b7  right click or switch to show or hide  \u00b7  Delete key removes"
                : "Click to select  \u00b7  right click or switch to toggle  \u00b7  middle click to bind  ·  drag the top bar to move";
        Draw.str(g, font, hint, winX + PAD + 4, y + (FOOTER_H - 7) / 2, binding != null ? Palette.accent : Palette.TEXT_LO, Draw.Face.SM);
        Draw.strRight(g, font, "v" + InkyClient.VERSION, winX + WIN_W - PAD - 4, y + (FOOTER_H - 7) / 2, Palette.TEXT_LO, Draw.Face.SM);
    }

    private void scrollbar(GuiGraphicsExtractor g, int x, int top, int visible, int full, double scroll) {
        if (full <= visible || visible <= 0) return;
        int thumb = Math.max(24, Math.round((float) visible / full * visible));
        float p = (float) (-scroll / (double) (full - visible));
        int ty = top + Math.round((visible - thumb) * Palette.clamp01(p));
        Draw.round(g, x, ty + 4, 3, Math.max(12, thumb - 8), 1, Palette.SCROLL);
    }

    // =============================================================================
    // Input (all coordinates mapped into design units)
    // =============================================================================

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closingAt != 0) return true;
        double mx = event.x() / ui, my = event.y() / ui;
        int button = event.button();

        if (button == 0 && onHeader(mx, my)) {
            long now = System.currentTimeMillis();
            if (now - lastHeaderClick < 350) {
                // Double click: back to the middle.
                placeAt((vw - WIN_W) / 2, (vh - WIN_H) / 2);
                saveWindowPosition();
                lastHeaderClick = 0;
                return true;
            }
            lastHeaderClick = now;
            grabX = mx - winX;
            grabY = my - winY;
            searchFocused = false;
            return true;
        }
        if (searchBox != null && searchBox.has(mx, my)) { searchFocused = true; searchBlocks.unfocus(); packetList.unfocus(); return true; }
        searchFocused = false;
        if (selected instanceof dev.inky.client.module.modules.render.Search search
                && mx >= inspectX() && my >= bodyTop() && my < bodyBottom()
                && searchBlocks.mouseClicked(search, mx, my)) return true;
        if (selected instanceof dev.inky.client.module.modules.misc.PacketControl control
                && mx >= inspectX() && my >= bodyTop() && my < bodyBottom()
                && packetList.mouseClicked(control, mx, my)) return true;
        if (!(mx >= inspectX() && my >= bodyTop() && my < bodyBottom())) { searchBlocks.unfocus(); packetList.unfocus(); }

        for (int i = 0; i < railRects.size(); i++) {
            if (!railRects.get(i).has(mx, my)) continue;
            int target = railPages.get(i);
            if (page != target || !query.isEmpty()) {
                page = target;
                query = "";
                listScroll = listTarget = 0;
                listIndicatorY = Double.NaN;
                pageAt = System.currentTimeMillis();
            }
            return true;
        }

        if (waypointPage() && mx >= listX() && mx < inspectX() && my >= bodyTop() + 32 && my < bodyBottom()) {
            for (int i = 0; i < listRects.size() && i < listWaypoints.size(); i++) {
                Rect r = listRects.get(i);
                if (!r.has(mx, my)) continue;
                WaypointManager.Waypoint w = listWaypoints.get(i);
                boolean onSwitch = mx >= r.x() + r.w() - 36;
                if (button == 1 || onSwitch) {
                    WaypointManager.INSTANCE.setHidden(w.name(), !w.hidden());
                } else if (!w.name().equalsIgnoreCase(String.valueOf(selectedWaypoint))) {
                    selectedWaypoint = w.name();
                    deleteArmedAt = 0;
                }
                return true;
            }
            return true;
        }

        if (waypointPage() && mx >= inspectX() && my >= bodyTop() && my < bodyBottom()) {
            WaypointManager.Waypoint w = selectedWaypoint == null ? null : WaypointManager.INSTANCE.find(selectedWaypoint);
            if (w != null && wpVisibleSwitch != null && wpVisibleSwitch.has(mx, my)) {
                WaypointManager.INSTANCE.setHidden(w.name(), !w.hidden());
                return true;
            }
            if (w != null && wpDeleteButton != null && wpDeleteButton.has(mx, my)) { deleteSelectedWaypoint(); return true; }
            if (wpShowAll != null && wpShowAll.has(mx, my)) { WaypointManager.INSTANCE.setAllHidden(false); return true; }
            if (wpHideAll != null && wpHideAll.has(mx, my)) { WaypointManager.INSTANCE.setAllHidden(true); return true; }
            return true;
        }

        if (mx >= listX() && mx < inspectX() && my >= bodyTop() + 32 && my < bodyBottom()) {
            for (int i = 0; i < listRects.size() && i < listModules.size(); i++) {
                Rect r = listRects.get(i);
                if (!r.has(mx, my)) continue;
                Module m = listModules.get(i);
                boolean onSwitch = mx >= r.x() + r.w() - 36;
                if (button == 2) { binding = m; select(m); }
                else if (button == 1 || onSwitch) { m.toggle(); InkyClient.CONFIG.markDirty(); }
                else select(m);
                return true;
            }
            return true;
        }

        if (selected != null && mx >= inspectX() && my >= bodyTop() && my < bodyBottom()) {
            if (enableSwitch != null && enableSwitch.has(mx, my)) { selected.toggle(); InkyClient.CONFIG.markDirty(); return true; }
            if (bindChip != null && bindChip.has(mx, my)) { binding = binding == selected ? null : selected; return true; }
            if (holdSwitch != null && holdSwitch.has(mx, my)) { selected.toggleHoldMode(); InkyClient.CONFIG.markDirty(); return true; }

            for (Hit hit : hits) {
                if (!hit.rect().has(mx, my)) continue;
                switch (hit.kind()) {
                    case TOGGLE -> ((BooleanSetting) hit.setting()).toggle();
                    case ENUM -> {
                        EnumSetting<?> es = (EnumSetting<?>) hit.setting();
                        boolean back = button == 1 || mx < hit.rect().x() + hit.rect().w() - 36 + 0 && mx < hit.rect().x() + hit.rect().w() / 2;
                        if (back) es.cycleBack(); else es.cycle();
                    }
                    case COLOR_HEADER -> {
                        ColorSetting cs = (ColorSetting) hit.setting();
                        if (!expanded.remove(cs)) { expanded.add(cs); hsv.put(cs, Palette.toHsv(cs.rgb())); }
                    }
                    case SLIDER, COLOR_SV, COLOR_HUE, COLOR_ALPHA -> {
                        dragging = new Drag(hit.setting(), hit.kind());
                        applyDrag(hit, mx, my);
                    }
                }
                InkyClient.CONFIG.markDirty();
                return true;
            }
            return true;
        }

        return true;
    }

    private void select(Module m) {
        if (selected != m) { selected = m; inspScroll = inspTarget = 0; }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        double mx = event.x() / ui, my = event.y() / ui;
        if (!Double.isNaN(grabX)) {
            placeAt((int) Math.round(mx - grabX), (int) Math.round(my - grabY));
            return true;
        }
        if (dragging == null) return super.mouseDragged(event, dx, dy);
        for (Hit hit : hits) {
            if (hit.setting() == dragging.setting() && hit.kind() == dragging.kind()) {
                applyDrag(hit, mx, my);
                InkyClient.CONFIG.markDirty();
                break;
            }
        }
        return true;
    }

    private void applyDrag(Hit hit, double mx, double my) {
        Rect r = hit.rect();
        float fx = Palette.clamp01((float) ((mx - r.x()) / Math.max(1, r.w())));
        switch (hit.kind()) {
            case SLIDER -> {
                NumberSetting<?> ns = (NumberSetting<?>) hit.setting();
                // The hit rect is padded by 4 on each side; map onto the track itself.
                float f = Palette.clamp01((float) ((mx - (r.x() + 4)) / Math.max(1, r.w() - 8)));
                ns.setValueRaw(ns.getMin() + f * (ns.getMax() - ns.getMin()));
            }
            case COLOR_SV -> {
                ColorSetting cs = (ColorSetting) hit.setting();
                float[] st = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));
                st[1] = fx;
                st[2] = 1f - Palette.clamp01((float) ((my - r.y()) / Math.max(1, r.h())));
                writeColor(cs, st, cs.a());
            }
            case COLOR_HUE -> {
                ColorSetting cs = (ColorSetting) hit.setting();
                float[] st = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));
                st[0] = Math.min(fx, 0.999f);
                writeColor(cs, st, cs.a());
            }
            case COLOR_ALPHA -> {
                ColorSetting cs = (ColorSetting) hit.setting();
                float[] st = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));
                writeColor(cs, st, Math.round(fx * 255f));
            }
            default -> { }
        }
    }

    private static void writeColor(ColorSetting cs, float[] st, int alpha) {
        cs.setValue(((alpha & 0xFF) << 24) | (Palette.hsv(st[0], st[1], st[2]) & 0xFFFFFF));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!Double.isNaN(grabX)) {
            grabX = Double.NaN;
            saveWindowPosition();
            return true;
        }
        if (dragging != null) { dragging = null; InkyClient.CONFIG.markDirty(); }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        double mx = x / ui, my = y / ui;
        if (my < bodyTop() || my >= bodyBottom()) return false;
        if (mx >= inspectX()) inspTarget += scrollY * 30;
        else if (mx >= listX()) listTarget += scrollY * 30;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();

        if (binding != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
                binding.setKey(GLFW.GLFW_KEY_UNKNOWN);
                binding.setHoldMode(false);
            } else {
                binding.setKey(key);
            }
            binding = null;
            InkyClient.CONFIG.markDirty();
            return true;
        }

        if (key == GLFW.GLFW_KEY_F && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) { searchFocused = true; searchBlocks.unfocus(); packetList.unfocus(); return true; }

        if (packetList.focused() && selected instanceof dev.inky.client.module.modules.misc.PacketControl control
                && packetList.keyPressed(control, key)) return true;

        if (searchBlocks.focused() && selected instanceof dev.inky.client.module.modules.render.Search search
                && searchBlocks.keyPressed(search, key)) return true;

        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!query.isEmpty()) query = query.substring(0, query.length() - 1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (!query.isEmpty()) query = "";
                else searchFocused = false;
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
                if (!listModules.isEmpty()) select(listModules.get(0));
                return true;
            }
        }

        if (waypointPage() && !searchFocused && selectedWaypoint != null
                && (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE)) {
            deleteSelectedWaypoint();
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (searchBlocks.focused() && searchBlocks.charTyped((char) event.codepoint())) return true;
        if (packetList.focused() && packetList.charTyped((char) event.codepoint())) return true;
        if (searchFocused) {
            char c = (char) event.codepoint();
            if (c >= ' ' && query.length() < 32) {
                query += c;
                listScroll = listTarget = 0;
                pageAt = System.currentTimeMillis();
                return true;
            }
        }
        return super.charTyped(event);
    }

    /** Starts the close transition; the screen actually closes when it finishes. */
    @Override
    public void onClose() {
        if (closingAt != 0) return;
        binding = null;
        dragging = null;
        searchFocused = false;
        searchBlocks.unfocus();
        packetList.unfocus();
        InkyClient.CONFIG.save();
        closingAt = System.currentTimeMillis();
    }

    @Override
    public void removed() {
        Anim.reset();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Layout facts for capture analysis: pixels per design unit and the window origin. */
    public String debugLayout() {
        return String.format(Locale.ROOT, "s=%.4f winX=%d winY=%d", ui * Draw.guiScale(), winX, winY);
    }

    /** Test aid: the press, move and release of a drag by the header, each called on its own tick. */
    private double debugX, debugY;

    public void debugPressHeader() {
        debugX = (winX + 60) * ui;
        debugY = (winY + HEADER_H / 2.0) * ui;
        lastHeaderClick = 0;
        mouseClicked(new MouseButtonEvent(debugX, debugY, new net.minecraft.client.input.MouseButtonInfo(0, 0)), false);
    }

    public void debugMoveBy(int dx, int dy) {
        debugX += dx * ui;
        debugY += dy * ui;
        mouseDragged(new MouseButtonEvent(debugX, debugY, new net.minecraft.client.input.MouseButtonInfo(0, 0)), dx * ui, dy * ui);
    }

    public void debugRelease() {
        mouseReleased(new MouseButtonEvent(debugX, debugY, new net.minecraft.client.input.MouseButtonInfo(0, 0)));
    }

    /** Test aid: double-clicks the header. */
    public void debugDoubleClickHeader() {
        double x = (winX + 60) * ui, y = (winY + HEADER_H / 2.0) * ui;
        var left = new net.minecraft.client.input.MouseButtonInfo(0, 0);
        lastHeaderClick = 0;
        for (int i = 0; i < 2; i++) {
            mouseClicked(new MouseButtonEvent(x, y, left), i == 1);
            mouseReleased(new MouseButtonEvent(x, y, left));
        }
    }

    /** Fixed state for {@code DebugCapture}: Render page, ESP selected, a colour picker open. */
    public void debugPreset() {
        String capturePage = System.getProperty("inky.capturePage");
        page = "waypoints".equals(capturePage) ? PAGE_WAYPOINTS
            : "baritone".equals(capturePage) ? Category.BARITONE.ordinal() : Category.RENDER.ordinal();
        selected = InkyClient.MODULE_MANAGER.getByName("baritone".equals(capturePage) ? "Mine" : "ESP");
        if (selected != null) {
            for (Setting<?> s : selected.getSettings()) {
                if (s instanceof ColorSetting cs && s.isVisible()) { expanded.add(cs); break; }
            }
        }
        if ("packets".equals(capturePage)) {
            page = Category.MISC.ordinal();
            selected = InkyClient.MODULE_MANAGER.getByName("PacketControl");
            packetList.debugOpen();
        }
        selectedWaypoint = System.getProperty("inky.captureWaypoint");
        openedAt = 1; // skip the opening transition
    }

    // =============================================================================
    // Helpers
    // =============================================================================

    private static String pretty(String enumName) {
        String lower = enumName.replace('_', ' ').toLowerCase(Locale.ROOT);
        return lower.isEmpty() ? lower : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String format(double v) {
        return (v == Math.floor(v) && !Double.isInfinite(v)) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private static List<String> wrap(Font font, String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (Draw.width(font, candidate) > width && !line.isEmpty()) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) out.add(line.toString());
        return out;
    }

    static String keyName(int code) {
        if (code == GLFW.GLFW_KEY_UNKNOWN) return "";
        String name = GLFW.glfwGetKeyName(code, 0);
        if (name != null && !name.isBlank()) return name.toUpperCase(Locale.ROOT);
        return switch (code) {
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSHIFT";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "LALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RALT";
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPS";
            default -> (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25) ? "F" + (code - GLFW.GLFW_KEY_F1 + 1) : "KEY " + code;
        };
    }
}
