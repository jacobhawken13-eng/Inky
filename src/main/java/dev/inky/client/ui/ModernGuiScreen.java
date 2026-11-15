package dev.inky.client.ui;

import dev.inky.client.InkyClient;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.core.setting.Setting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.PacketControl;
import dev.inky.client.module.modules.render.Search;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Icons;
import dev.inky.client.ui.core.Palette;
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
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Modern ClickGUI, in the "Redline" design (design-system/inky-clickgui/MASTER.md).
 *
 * <p><b>Layout.</b> One bar across the top with the pages as tabs and the search; under it the
 * page's title and its modules as a grid of cards, each with its name, a line on what it does,
 * and its switch. Clicking a card slides a sheet in from the right with that module's
 * activation (on, key, hold) and its settings in groups; clicking beside the sheet or Escape puts
 * it away. Keybinds and Waypoints are tabs like the categories, shown as the same cards.
 *
 * <p><b>Red means live.</b> The accent is used only for state: an enabled module's lit edge, the
 * open page's underline, a switch that is on, the slider being dragged, a key being waited for.
 * Everything at rest is greyscale, so what is on reads at a glance.
 *
 * <p><b>Shared with the classic one.</b> The scale to the screen, the themes (every colour comes
 * from {@link Palette}), dragging by the bar, the block list on Search's page and the packet list
 * on PacketControl's. The line at the bottom says what the setting under the mouse does.
 */
public class ModernGuiScreen extends Screen {

    // -- Design units (4-unit rhythm) ------------------------------------------------
    private static final int W = 740, H = 452;
    private static final int BAR = 56, FOOT = 30, PAD = 20, HEAD = 40;
    private static final int COLS = 3, GAP = 10, CARD_H = 56;
    private static final int SHEET_W = 312;
    private static final int SW_W = 28, SW_H = 16;
    private static final int ROW = 30, SLIDER_ROW = 42, SV_H = 84;
    /** Radii by level: window, groups, cards, chips. Shapes here keep them under every theme. */
    private static final int WIN_R = 14, GROUP_R = 10, CARD_R = 8, CHIP_R = 5;

    private static final int PAGE_KEYS = Category.values().length;
    private static final int PAGE_WAYPOINTS = Category.values().length + 1;
    private static final long OPEN_MS = 200, CLOSE_MS = 130, DELETE_CONFIRM_MS = 3000;
    /** Page change: each card's entrance, the delay between cards, and the most cards delayed. */
    private static final long ENTER_MS = 180, STAGGER_MS = 14;
    private static final int STAGGER_MAX = 16;
    private static final String LAYOUT_KEY = "moderngui";

    /** Swatches offered under every colour picker. */
    private static final int[] PRESETS = { 0xE5484D, 0xF5A524, 0xF2D43D, 0x46C46E, 0x2EC4D6, 0x4C8DFF, 0x9B6BFF, 0xFFFFFF };

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private enum Kind { TOGGLE, SEGMENT, DROPDOWN, SLIDER, COLOR_HEADER, COLOR_SV, COLOR_HUE, COLOR_ALPHA, COLOR_PRESET }

    /** Something in the sheet that takes a click; {@code value} is the option or swatch it stands for. */
    private record Hit(Setting<?> setting, Kind kind, Rect rect, String value) {}

    private record Drag(Setting<?> setting, Kind kind) {}

    /** Distinct animation key per role, so no two properties share a stored value. */
    private record Key(Object target, String role) {}

    private record Tab(String label, int page, Rect rect) {}

    /** The groups settings are shown in, by what kind of control they are. */
    private enum Group {
        OPTIONS("Options"), VALUES("Values"), COLOURS("Colours");
        final String title;
        Group(String title) { this.title = title; }
        static Group of(Setting<?> s) {
            if (s instanceof NumberSetting<?>) return VALUES;
            if (s instanceof ColorSetting) return COLOURS;
            return OPTIONS;
        }
    }

    // -- Scale and placement -------------------------------------------------------
    private float ui = 1f;
    private int vw, vh, winX, winY;
    private int offsetX, offsetY;
    private boolean offsetLoaded;
    private double grabX = Double.NaN, grabY;
    private long lastBarClick;

    // -- State ---------------------------------------------------------------------
    private long openedAt, closingAt;
    private boolean closeScheduled, blurred;
    private int page;
    private String query = "";
    private boolean searchFocused;
    private double gridScroll, gridTarget, sheetScroll, sheetTarget;
    private double tabX = Double.NaN, tabW;
    /** When the page last changed, and which way (-1 left, 1 right, 0 none) the cards enter from. */
    private long pageAt;
    private int pageDir;

    /** The module whose sheet is open, and the one still drawn while the sheet slides shut. */
    private Module selected, sheetModule;
    private Module binding;
    private Drag dragging;
    private Setting<?> hoveredSetting;
    private String armedWaypoint;
    private long armedAt;
    /** The mode list that is open, and the field it hangs from (laid out each frame). */
    private EnumSetting<?> openDropdown;
    private Rect dropdownAnchor;

    private final Set<ColorSetting> expanded = new HashSet<>();
    private final Map<ColorSetting, float[]> hsv = new HashMap<>();
    private final SearchBlocksPanel searchBlocks = new SearchBlocksPanel();
    private final PacketListPanel packetList = new PacketListPanel();

    // -- Laid out each frame --------------------------------------------------------
    private final List<Tab> tabs = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Hit> dropHits = new ArrayList<>();
    private final List<Rect> cardRects = new ArrayList<>();
    private final List<Module> cardModules = new ArrayList<>();
    private final List<WaypointManager.Waypoint> cardWaypoints = new ArrayList<>();
    private Rect searchBox, searchClear, enableRow, bindChip, bindClear, holdRow, closeButton, showAll, hideAll;

    public ModernGuiScreen() {
        super(Component.literal("Inky"));
    }

    // =============================================================================
    // Layout
    // =============================================================================

    private void layout() {
        float fit = Math.min(this.width * 0.84f / W, this.height * 0.88f / H);
        ui = Math.max(0.3f, Math.min(4f, fit));
        vw = Math.round(this.width / ui);
        vh = Math.round(this.height / ui);
        if (!offsetLoaded) {
            int[] saved = InkyClient.GUI_LAYOUT.get(LAYOUT_KEY);
            if (saved != null) { offsetX = saved[0]; offsetY = saved[1]; }
            offsetLoaded = true;
        }
        placeAt((vw - W) / 2 + offsetX, (vh - H) / 2 + offsetY);
    }

    /** Puts the window here, kept where its bar can always be grabbed again. */
    private void placeAt(int x, int y) {
        int keep = 140;
        winX = Math.max(keep - W, Math.min(vw - keep, x));
        winY = Math.max(0, Math.min(vh - BAR, y));
        offsetX = winX - (vw - W) / 2;
        offsetY = winY - (vh - H) / 2;
    }

    private int bodyTop()    { return winY + BAR; }
    private int bodyBottom() { return winY + H - FOOT; }
    private int bodyH()      { return bodyBottom() - bodyTop(); }
    private int gridTop()    { return bodyTop() + HEAD; }
    private int sheetX()     { return winX + W - SHEET_W; }

    private boolean inBody(double mx, double my) {
        return mx >= winX && mx < winX + W && my >= bodyTop() && my < bodyBottom();
    }

    @Override
    protected void init() {
        layout();
        if (openedAt == 0) {
            openedAt = System.currentTimeMillis();
            pageAt = openedAt;
        }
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
        if (page == PAGE_KEYS) {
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
        if (m.getDescription().toLowerCase(Locale.ROOT).contains(q)) return 40;
        for (Setting<?> s : m.getSettings()) if (s.getName().toLowerCase(Locale.ROOT).contains(q)) return 20;
        return -1;
    }

    private boolean waypointPage() { return page == PAGE_WAYPOINTS && query.isEmpty(); }

    private String pageTitle() {
        if (!query.isEmpty()) return "Search";
        if (page == PAGE_KEYS) return "Keybinds";
        if (page == PAGE_WAYPOINTS) return "Waypoints";
        return Category.values()[page].getDisplayName();
    }

    private void select(Module m) {
        openDropdown = null;
        if (selected == m) return;
        selected = m;
        if (m != null) {
            sheetModule = m;
            sheetScroll = sheetTarget = 0;
        }
        searchBlocks.unfocus();
        packetList.unfocus();
    }

    /** Switches page; the cards enter from the side of the tab that was picked. */
    private void goToPage(int target) {
        pageDir = query.isEmpty() ? Integer.signum(target - page) : 0;
        page = target;
        query = "";
        gridScroll = gridTarget = 0;
        pageAt = System.currentTimeMillis();
    }

    // =============================================================================
    // Paint
    // =============================================================================

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        blurred = this.minecraft != null && this.minecraft.options.getMenuBackgroundBlurriness() >= 1.0F;
        if (dev.inky.client.module.modules.misc.StreamProof.active()) blurred = false; // a blurred world would show on stream
        if (blurred) g.blurBeforeThisStratum();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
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
                this.minecraft.execute(() -> ModernGuiScreen.super.onClose());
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
            hoveredSetting = null;
            dropdownAnchor = null;

            Draw.fill(g, 0, 0, vw, vh, Palette.alpha(0xFF000000, blurred ? 0.22f : 0.40f));

            g.pose().pushMatrix();
            g.pose().translate(0f, (1f - appear) * 8f);
            window(g);

            float sheetT = Anim.to(new Key(this, "sheet"), selected != null ? 1f : 0f, Anim.MEDIUM);
            if (selected == null && sheetT < 0.01f) sheetModule = null;

            bar(g, font, mx, my);
            if (waypointPage()) waypoints(g, font, mx, my, sheetT < 0.5f);
            else grid(g, font, mx, my, sheetT < 0.5f);
            if (sheetModule != null) sheet(g, font, mx, my, sheetT);
            dropdown(g, font, mx, my);
            footer(g, font);
            g.pose().popMatrix();
        } finally {
            Draw.setOpacity(1f);
            Draw.setUiScale(1f);
            g.pose().popMatrix();
        }
    }

    private void window(GuiGraphicsExtractor g) {
        Draw.shadowFixed(g, winX, winY + 8, W, H, WIN_R, 34, Palette.WINDOW_SHADOW, true);
        Draw.roundFixed(g, winX - 1, winY - 1, W + 2, H + 2, WIN_R + 1, Palette.OUTLINE);
        Draw.roundFixed(g, winX, winY, W, H, WIN_R, blurred ? Palette.WINDOW_BLUR : Palette.WINDOW);
        // A faint lit top edge, as if the panel caught light from above.
        Draw.hairline(g, winX + WIN_R, winX + W - WIN_R, winY + 1, Palette.alpha(0xFFFFFFFF, 0.05f));
    }

    // -- The bar: name, tabs, search ------------------------------------------------

    private void bar(GuiGraphicsExtractor g, Font font, double mx, double my) {
        int cy = winY + BAR / 2;
        Draw.shadowFixed(g, winX + PAD, cy - 4, 8, 8, 4, 6, Palette.alpha(Palette.accent, 0.40f), false);
        Draw.circle(g, winX + PAD, cy - 4, 8, Palette.accent);
        Draw.str(g, font, "inky", winX + PAD + 14, cy - 5, Palette.TEXT_HI, Draw.Face.BOLD_LG);

        searchField(g, font, cy, mx, my);

        // Tabs: the categories that have modules, then Keybinds and Waypoints.
        tabs.clear();
        int x = winX + PAD + 64;
        for (Category c : Category.values()) {
            if (InkyClient.MODULE_MANAGER.getModulesByCategory(c).isEmpty()) continue;
            x = tab(font, c.getDisplayName(), c.ordinal(), x, cy);
        }
        x = tab(font, "Keybinds", PAGE_KEYS, x, cy);
        tab(font, "Waypoints", PAGE_WAYPOINTS, x, cy);

        Tab open = null;
        for (Tab t : tabs) if (t.page() == page && query.isEmpty()) open = t;
        for (Tab t : tabs) {
            boolean on = t == open;
            float h = Anim.on(new Key(t.label(), "tabHover"), t.rect().has(mx, my) && !on);
            if (h > 0.01f) Draw.roundFixed(g, t.rect().x(), t.rect().y(), t.rect().w(), t.rect().h(), 12, Palette.alpha(Palette.SURFACE_2, h));
            Draw.Face face = on ? Draw.Face.BOLD : Draw.Face.BASE;
            int tw = Draw.width(font, t.label(), face);
            int color = on ? Palette.TEXT_HI : Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, h);
            Draw.str(g, font, t.label(), t.rect().x() + (t.rect().w() - tw) / 2, cy - 4, color, face);
        }

        Draw.hairline(g, winX + 1, winX + W - 1, winY + BAR, Palette.LINE);

        // The red line slides to the open tab, sitting on the bar's edge; while searching no tab is open.
        float shown = Anim.to(new Key(this, "tabShown"), open != null ? 1f : 0f, Anim.FAST);
        if (open != null) {
            if (Double.isNaN(tabX)) { tabX = open.rect().x(); tabW = open.rect().w(); }
            tabX = Anim.step(tabX, open.rect().x(), Anim.MEDIUM);
            tabW = Anim.step(tabW, open.rect().w(), Anim.MEDIUM);
        }
        if (shown > 0.01f && !Double.isNaN(tabX)) {
            int ux = (int) Math.round(tabX) + 10, uw = (int) Math.round(tabW) - 20, uy = winY + BAR - 1;
            Draw.shadowFixed(g, ux, uy, uw, 2, 1, 6, Palette.alpha(Palette.accent, 0.35f * shown), false);
            Draw.capsule(g, ux, uy, uw, 2, Palette.alpha(Palette.accent, shown));
        }
    }

    private int tab(Font font, String label, int target, int x, int cy) {
        int w = Draw.width(font, label, Draw.Face.BOLD) + 20;
        tabs.add(new Tab(label, target, new Rect(x, cy - 12, w, 24)));
        return x + w + 2;
    }

    private void searchField(GuiGraphicsExtractor g, Font font, int cy, double mx, double my) {
        int sw = 150, sh = 26;
        Rect r = new Rect(winX + W - PAD - sw, cy - sh / 2, sw, sh);
        searchBox = r;
        searchClear = null;
        float focus = Anim.to(new Key(this, "searchFocus"), searchFocused ? 1f : 0f, Anim.FAST);
        float hover = Anim.on(new Key(this, "searchHover"), r.has(mx, my));
        int edge = Palette.blend(Palette.blend(Palette.BORDER, Palette.BORDER_HI, hover), Palette.accent, focus);
        Draw.roundFixed(g, r.x(), r.y(), sw, sh, sh / 2, edge);
        Draw.roundFixed(g, r.x() + 1, r.y() + 1, sw - 2, sh - 2, sh / 2 - 1, Palette.blend(Palette.SURFACE, Palette.SURFACE_2, Math.max(hover, focus)));
        Icons.search(g, r.x() + 11, r.y() + 9, Palette.blend(Palette.TEXT_LO, Palette.accent, focus));

        boolean empty = query.isEmpty();
        if (empty && !searchFocused) {
            Draw.str(g, font, "Search modules", r.x() + 26, r.y() + 9, Palette.TEXT_LO);
            keycap(g, font, "Ctrl F", r.x() + sw - 8 - capWidth(font, "Ctrl F", Draw.Face.SM, 13), r.y() + 7, 13, Draw.Face.SM, false);
            return;
        }
        String shownText = cutLeft(font, query, sw - 26 - 28);
        Draw.str(g, font, shownText, r.x() + 26, r.y() + 9, Palette.TEXT_HI);
        if (searchFocused && (System.currentTimeMillis() / 530) % 2 == 0) {
            int caret = r.x() + 26 + Draw.width(font, shownText);
            Draw.fill(g, caret, r.y() + 7, caret + 1, r.y() + sh - 7, Palette.accent);
        }
        if (!empty) {
            searchClear = new Rect(r.x() + sw - 23, r.y() + 5, 16, 16);
            float ch = Anim.on(new Key(this, "searchClear"), searchClear.has(mx, my));
            if (ch > 0.01f) Draw.circle(g, searchClear.x(), searchClear.y(), 16, Palette.alpha(Palette.SURFACE_3, ch));
            Icons.draw(g, Icons.CLOSE, searchClear.x() + 4, searchClear.y() + 4, Palette.blend(Palette.TEXT_LO, Palette.TEXT_HI, ch));
        }
    }

    // -- The page title row ------------------------------------------------------------

    private void pageHeader(GuiGraphicsExtractor g, Font font, String title, int on, String meta) {
        int y = bodyTop() + 16;
        int x = winX + PAD + 2;
        Draw.str(g, font, title, x, y, Palette.TEXT_HI, Draw.Face.BOLD_LG);
        x += Draw.width(font, title, Draw.Face.BOLD_LG) + 10;
        if (on > 0) {
            String label = on + " on";
            int lw = Draw.width(font, label, Draw.Face.BOLD_SM) + 12;
            Draw.capsule(g, x, y - 2, lw, 14, Palette.alpha(Palette.accent, 0.16f));
            Draw.str(g, font, label, x + 6, y + 1, Palette.accent, Draw.Face.BOLD_SM);
        }
        if (meta != null) Draw.strRight(g, font, meta, winX + W - PAD - 2, y + 2, Palette.TEXT_LO, Draw.Face.SM);
    }

    private void emptyState(GuiGraphicsExtractor g, Font font, Icons.Icon icon, String title, String help) {
        int cx = winX + W / 2, cy = gridTop() + (bodyBottom() - gridTop()) / 2 - 24;
        Draw.circle(g, cx - 16, cy - 8, 32, Palette.SURFACE_2);
        Icons.draw(g, icon, cx - 4, cy + 4, Palette.TEXT_LO);
        Draw.strCentered(g, font, title, cx, cy + 34, Palette.TEXT_MID);
        Draw.str(g, font, help, cx - Draw.width(font, help, Draw.Face.SM) / 2, cy + 48, Palette.TEXT_LO, Draw.Face.SM);
    }

    // -- The grid of module cards ---------------------------------------------------

    private int cardW() { return (W - PAD * 2 - GAP * (COLS - 1)) / COLS; }

    /** How far card {@code i} is through its entrance, 0 to 1. */
    private float entrance(int i, long now) {
        long t = now - pageAt - Math.min(i, STAGGER_MAX) * STAGGER_MS;
        return Anim.easeOutCubic(Palette.clamp01(t / (float) ENTER_MS));
    }

    private void grid(GuiGraphicsExtractor g, Font font, double mx, double my, boolean live) {
        cardRects.clear();
        cardModules.clear();
        cardWaypoints.clear();
        showAll = hideAll = null;
        cardModules.addAll(visibleModules());

        int enabled = 0;
        for (Module m : cardModules) if (m.isEnabled()) enabled++;
        int n = cardModules.size();
        String meta = !query.isEmpty() ? n + (n == 1 ? " match" : " matches")
            : page == PAGE_KEYS ? n + " bound" : n + (n == 1 ? " module" : " modules");
        pageHeader(g, font, pageTitle(), enabled, meta);

        int top = gridTop(), bot = bodyBottom(), view = bot - top;
        int rows = (n + COLS - 1) / COLS;
        int full = rows * (CARD_H + GAP) - GAP + 16;
        gridTarget = Math.max(Math.min(0, view - full), Math.min(0, gridTarget));
        gridScroll = Anim.step(gridScroll, gridTarget, Anim.MEDIUM);

        if (cardModules.isEmpty()) {
            if (!query.isEmpty()) emptyState(g, font, Icons.SEARCH, "No modules match \"" + query + "\"", "Try part of a name, or the name of a setting");
            else if (page == PAGE_KEYS) emptyState(g, font, Icons.KEYBOARD, "No keys bound yet", "Middle click any module to give it a key");
            else emptyState(g, font, Icons.SLIDERS, "Nothing on this page", "Pick another tab above");
            return;
        }

        long now = System.currentTimeMillis();
        float outer = Draw.opacity();
        g.enableScissor(winX, top, winX + W, bot);
        int cw = cardW();
        for (int i = 0; i < n; i++) {
            int x = winX + PAD + (i % COLS) * (cw + GAP);
            int y = top + 4 + (i / COLS) * (CARD_H + GAP) + (int) Math.round(gridScroll);
            Rect r = new Rect(x, y, cw, CARD_H);
            cardRects.add(r);
            if (y + CARD_H < top || y > bot) continue;
            float in = entrance(i, now);
            if (in < 1f) {
                Draw.setOpacity(outer * in);
                g.pose().pushMatrix();
                g.pose().translate(pageDir * (1f - in) * 14f, (1f - in) * 5f);
            }
            card(g, font, cardModules.get(i), r, mx, my, live && in > 0.6f && my >= top && my < bot);
            if (in < 1f) {
                g.pose().popMatrix();
                Draw.setOpacity(outer);
            }
        }
        g.disableScissor();
        edgeFades(g, top, bot, gridScroll, full, view);
        scrollbar(g, winX + W - 9, top, view, full, gridScroll);
    }

    private void card(GuiGraphicsExtractor g, Font font, Module m, Rect r, double mx, double my, boolean live) {
        float on = Anim.to(new Key(m, "on"), m.isEnabled() ? 1f : 0f, Anim.FAST);
        float hv = Anim.on(new Key(m, "hover"), live && r.has(mx, my));
        float open = Anim.to(new Key(m, "open"), m == selected ? 1f : 0f, Anim.FAST);

        int bg = Palette.blend(Palette.blend(Palette.SURFACE, Palette.SURFACE_2, Math.max(hv, open * 0.7f)), Palette.accent, 0.07f * on);
        int edge = Palette.blend(Palette.blend(Palette.BORDER, Palette.BORDER_HI, hv), Palette.blend(Palette.BORDER, Palette.accent, 0.5f), on);
        if (open > 0.01f) Draw.roundFixed(g, r.x() - 2, r.y() - 2, r.w() + 4, r.h() + 4, CARD_R + 2, Palette.alpha(Palette.accent, 0.85f * open));
        Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h(), CARD_R, edge);
        Draw.roundFixed(g, r.x() + 1, r.y() + 1, r.w() - 2, r.h() - 2, CARD_R - 1, bg);
        // The lit edge: what is on is the only thing on the page that glows.
        if (on > 0.01f) {
            int bh = Math.round((r.h() - 28) * (0.5f + 0.5f * on));
            Draw.capsule(g, r.x() + 6, r.y() + (r.h() - bh) / 2, 2, bh, Palette.alpha(Palette.accent, on));
        }

        int x = r.x() + 16;
        if (!query.isEmpty() || page == PAGE_KEYS) {
            Icons.draw(g, Icons.forCategory(m.getCategory()), x, r.y() + 14, m.getCategory().getColor());
            x += 13;
        }
        int nameColor = Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, Math.max(on, hv));
        Draw.str(g, font, m.getName(), x, r.y() + 14, nameColor, Draw.Face.BOLD);

        String key = binding == m ? "Press a key" : m.getKey() == GLFW.GLFW_KEY_UNKNOWN ? null : ClickGuiScreen.keyName(m.getKey());
        if (key != null) keycap(g, font, key, x + Draw.width(font, m.getName(), Draw.Face.BOLD) + 7, r.y() + 12, 13, Draw.Face.SM, binding == m);

        int descW = r.w() - 16 - SW_W - 28;
        Draw.str(g, font, trim(font, m.getDescription(), descW, Draw.Face.SM), r.x() + 16, r.y() + 33,
            Palette.blend(Palette.TEXT_LO, Palette.TEXT_MID, 0.35f * Math.max(on, hv)), Draw.Face.SM);
        toggle(g, r.x() + r.w() - 14 - SW_W, r.y() + (r.h() - SW_H) / 2, on);
    }

    // -- Waypoints, as cards ---------------------------------------------------------

    private void waypoints(GuiGraphicsExtractor g, Font font, double mx, double my, boolean live) {
        cardRects.clear();
        cardModules.clear();
        cardWaypoints.clear();
        cardWaypoints.addAll(WaypointManager.INSTANCE.current());
        showAll = hideAll = null;

        int n = cardWaypoints.size(), shownCount = 0;
        for (WaypointManager.Waypoint w : cardWaypoints) if (!w.hidden()) shownCount++;
        pageHeader(g, font, "Waypoints", 0, null);
        if (n == 0) {
            emptyState(g, font, Icons.PIN, "No waypoints in this world", "Add one with .wp add <name>, or from the world map");
            return;
        }
        int hy = bodyTop() + 14;
        hideAll = chip(g, font, "Hide all", winX + W - PAD - 2, hy, mx, my);
        showAll = chip(g, font, "Show all", hideAll.x() - 6, hy, mx, my);
        Draw.strRight(g, font, shownCount + " of " + n + " shown", showAll.x() - 12, hy + 5, Palette.TEXT_LO, Draw.Face.SM);

        int top = gridTop(), bot = bodyBottom(), view = bot - top;
        int rows = (n + COLS - 1) / COLS;
        int full = rows * (CARD_H + GAP) - GAP + 16;
        gridTarget = Math.max(Math.min(0, view - full), Math.min(0, gridTarget));
        gridScroll = Anim.step(gridScroll, gridTarget, Anim.MEDIUM);

        g.enableScissor(winX, top, winX + W, bot);
        int cw = cardW();
        long now = System.currentTimeMillis();
        float outer = Draw.opacity();
        for (int i = 0; i < n; i++) {
            WaypointManager.Waypoint w = cardWaypoints.get(i);
            int x = winX + PAD + (i % COLS) * (cw + GAP);
            int y = top + 4 + (i / COLS) * (CARD_H + GAP) + (int) Math.round(gridScroll);
            Rect r = new Rect(x, y, cw, CARD_H);
            cardRects.add(r);
            if (y + CARD_H < top || y > bot) continue;
            float in = entrance(i, now);
            if (in < 1f) {
                Draw.setOpacity(outer * in);
                g.pose().pushMatrix();
                g.pose().translate(pageDir * (1f - in) * 14f, (1f - in) * 5f);
            }
            boolean over = live && in > 0.6f && r.has(mx, my) && my >= top && my < bot;
            float hv = Anim.on(new Key(w.name(), "wpHover"), over);
            float on = Anim.to(new Key(w.name(), "wpOn"), w.hidden() ? 0f : 1f, Anim.FAST);
            Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h(), CARD_R, Palette.blend(Palette.BORDER, Palette.BORDER_HI, hv));
            Draw.roundFixed(g, r.x() + 1, r.y() + 1, r.w() - 2, r.h() - 2, CARD_R - 1, Palette.blend(Palette.SURFACE, Palette.SURFACE_2, hv));
            Draw.circle(g, r.x() + 16, r.y() + 14, 8, Palette.alpha(0xFF000000 | w.color(), 0.35f + 0.65f * on));
            Draw.str(g, font, trim(font, w.name(), r.w() - 90, Draw.Face.BOLD), r.x() + 29, r.y() + 14,
                Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, on), Draw.Face.BOLD);
            String where = w.x() + " " + w.y() + " " + w.z() + ", " + w.dimension().replace("minecraft:", "").replace('_', ' ');
            Draw.str(g, font, trim(font, where, r.w() - 16 - SW_W - 28, Draw.Face.SM), r.x() + 16, r.y() + 33, Palette.TEXT_LO, Draw.Face.SM);
            toggle(g, r.x() + r.w() - 14 - SW_W, r.y() + (r.h() - SW_H) / 2, on);
            // Removing takes two right clicks: the first arms it for a moment.
            boolean armed = w.name().equals(armedWaypoint) && now - armedAt < DELETE_CONFIRM_MS;
            if (armed) {
                Draw.strRight(g, font, "Right click again to remove", r.x() + r.w() - 14 - SW_W - 8, r.y() + 15, Palette.DANGER, Draw.Face.SM);
            }
            if (in < 1f) {
                g.pose().popMatrix();
                Draw.setOpacity(outer);
            }
        }
        g.disableScissor();
        edgeFades(g, top, bot, gridScroll, full, view);
        scrollbar(g, winX + W - 9, top, view, full, gridScroll);
    }

    /** A small button whose right edge is at {@code right}; returns where it is. */
    private Rect chip(GuiGraphicsExtractor g, Font font, String label, int right, int y, double mx, double my) {
        int w = Draw.width(font, label, Draw.Face.SM) + 18;
        Rect r = new Rect(right - w, y, w, 18);
        float h = Anim.on(new Key(label, "chipHover"), r.has(mx, my));
        Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h(), 9, Palette.blend(Palette.BORDER, Palette.BORDER_HI, h));
        Draw.roundFixed(g, r.x() + 1, r.y() + 1, r.w() - 2, r.h() - 2, 8, Palette.blend(Palette.SURFACE, Palette.SURFACE_3, h));
        Draw.str(g, font, label, r.x() + 9, r.y() + 6, Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, h), Draw.Face.SM);
        return r;
    }

    // -- The sheet: one module's activation and settings ------------------------------

    private void sheet(GuiGraphicsExtractor g, Font font, double mx, double my, float t) {
        enableRow = bindChip = bindClear = holdRow = closeButton = null;
        Module m = sheetModule;
        int top = bodyTop(), bot = bodyBottom();
        float ease = Anim.easeOutCubic(Palette.clamp01(t));

        // The rest of the page steps back.
        Draw.fill(g, winX + 1, top, winX + W - 1, bot, Palette.alpha(0xFF000000, 0.45f * ease));

        int sx = winX + W - Math.round(SHEET_W * ease);
        g.enableScissor(Math.max(sx - 18, winX), top, winX + W, bot);
        Draw.shadowFixed(g, sx, top, SHEET_W, bot - top, 0, 16, Palette.alpha(0xFF000000, 0.5f * ease), true);
        Draw.fill(g, sx, top, sx + SHEET_W, bot, Palette.SURFACE);
        Draw.hairlineV(g, sx, top, bot, Palette.BORDER_HI);
        g.disableScissor();

        boolean live = t > 0.9f && m == selected;
        boolean inView = live && my >= top && my < bot;
        int gx = sx + 14, gw = SHEET_W - 28 - 4;   // group panels
        int cx = gx + 12, cw = gw - 24;            // controls inside them
        int hx = sx + 20, hw = SHEET_W - 40 - 4;   // the heading
        sheetScroll = Anim.step(sheetScroll, sheetTarget, Anim.MEDIUM);

        g.enableScissor(sx + 1, top, winX + W, bot);
        int y = top + 18 + (int) Math.round(sheetScroll);

        // Where it lives, its name, what it does, and the way out.
        Category cat = m.getCategory();
        Icons.draw(g, Icons.forCategory(cat), hx, y, cat.getColor());
        Draw.str(g, font, cat.getDisplayName(), hx + 13, y + 1, Palette.TEXT_MID, Draw.Face.SM);
        closeButton = new Rect(hx + hw - 18, y - 5, 18, 18);
        float ch = Anim.on(new Key(this, "closeHover"), inView && closeButton.has(mx, my));
        Draw.circle(g, closeButton.x(), closeButton.y(), 18, Palette.blend(Palette.SURFACE_2, Palette.SURFACE_3, ch));
        Icons.draw(g, Icons.CLOSE, closeButton.x() + 5, closeButton.y() + 5, Palette.blend(Palette.TEXT_LO, Palette.TEXT_HI, ch));
        y += 18;
        Draw.str(g, font, m.getName(), hx, y, Palette.TEXT_HI, Draw.Face.DISPLAY);
        y += 21;
        for (String line : wrap(font, m.getDescription(), hw, Draw.Face.BASE)) {
            Draw.str(g, font, line, hx, y, Palette.TEXT_MID);
            y += 12;
        }
        y += 12;

        y = activation(g, font, m, gx, gw, cx, cw, y, mx, my, inView);

        // The lists two modules bring with them.
        if (m instanceof Search search) {
            y = groupHeader(g, font, "Blocks", gx, y);
            y = searchBlocks.draw(g, font, search, gx + 4, y, gw - 8, live ? mx : -1, live ? my : -1) + 12;
        }
        if (m instanceof PacketControl control) {
            y = groupHeader(g, font, "Packets", gx, y);
            y = packetList.draw(g, font, control, gx + 4, y, gw - 8, live ? mx : -1, live ? my : -1, top, bot) + 12;
        }

        // Settings, in groups of the same kind of control, in the module's own order.
        List<Setting<?>> shown = new ArrayList<>();
        for (Setting<?> s : m.getSettings()) if (s.isVisible() && rowHeight(s) > 0) shown.add(s);
        Set<Group> titled = EnumSet.noneOf(Group.class);
        for (int i = 0; i < shown.size(); ) {
            Group group = Group.of(shown.get(i));
            int j = i;
            while (j < shown.size() && Group.of(shown.get(j)) == group) j++;
            if (titled.add(group)) y = groupHeader(g, font, group.title, gx, y);
            int gh = 0;
            for (int k = i; k < j; k++) gh += rowHeight(shown.get(k));
            groupPanel(g, gx, y, gw, gh);
            for (int k = i; k < j; k++) {
                y = settingRow(g, font, shown.get(k), gx, gw, cx, cw, y, mx, my, inView);
                if (k < j - 1) Draw.hairline(g, cx, cx + cw, y, Palette.LINE);
            }
            y += 12;
            i = j;
        }

        int contentH = y - (int) Math.round(sheetScroll) - top + 8;
        sheetTarget = Math.max(Math.min(0, bodyH() - contentH), Math.min(0, sheetTarget));
        g.disableScissor();
        scrollbar(g, winX + W - 7, top, bodyH(), contentH, sheetScroll);
        if (live && m instanceof PacketControl) packetList.drawTip(g, font, mx, my, sx, SHEET_W, top, bot);
    }

    private int groupHeader(GuiGraphicsExtractor g, Font font, String title, int x, int y) {
        Draw.str(g, font, title, x + 4, y, Palette.TEXT_LO, Draw.Face.BOLD_SM);
        return y + 13;
    }

    private static void groupPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Draw.roundFixed(g, x, y, w, h, GROUP_R, Palette.BORDER);
        Draw.roundFixed(g, x + 1, y + 1, w - 2, h - 2, GROUP_R - 1, Palette.SURFACE_2);
    }

    /** On or off, its key, and whether it is only on while the key is held. */
    private int activation(GuiGraphicsExtractor g, Font font, Module m, int gx, int gw, int cx, int cw, int y,
                           double mx, double my, boolean inView) {
        y = groupHeader(g, font, "Activation", gx, y);
        groupPanel(g, gx, y, gw, ROW * 3);

        enableRow = new Rect(gx + 3, y + 1, gw - 6, ROW - 2);
        rowHover(g, enableRow, new Key(m, "enableRow"), inView && enableRow.has(mx, my));
        Draw.str(g, font, "Enabled", cx, y + (ROW - 8) / 2, Palette.TEXT_HI);
        toggle(g, cx + cw - SW_W, y + (ROW - SW_H) / 2, Anim.to(new Key(m, "sheetOn"), m.isEnabled() ? 1f : 0f, Anim.FAST));
        y += ROW;
        Draw.hairline(g, cx, cx + cw, y, Palette.LINE);

        boolean waiting = binding == m, bound = m.getKey() != GLFW.GLFW_KEY_UNKNOWN;
        Draw.str(g, font, "Keybind", cx, y + (ROW - 8) / 2, Palette.TEXT_MID);
        String label = waiting ? "Press a key" : bound ? ClickGuiScreen.keyName(m.getKey()) : "None";
        int capW = Math.max(40, capWidth(font, label, Draw.Face.BOLD_SM, 20));
        bindChip = new Rect(cx + cw - capW, y + (ROW - 20) / 2, capW, 20);
        float kh = Anim.on(new Key(m, "capHover"), inView && bindChip.has(mx, my));
        if (waiting) {
            // Waiting for a key: the cap glows and breathes until one is pressed.
            float pulse = 0.55f + 0.45f * (float) Math.sin(System.currentTimeMillis() / 220.0);
            Draw.shadowFixed(g, bindChip.x(), bindChip.y(), capW, 20, CHIP_R, 6, Palette.alpha(Palette.accent, 0.35f * pulse), true);
            Draw.roundFixed(g, bindChip.x() - 1, bindChip.y() - 1, capW + 2, 22, CHIP_R + 1, Palette.alpha(Palette.accent, 0.6f + 0.4f * pulse));
        }
        keycapAt(g, font, label, bindChip, Draw.Face.BOLD_SM, waiting, kh, !bound && !waiting);
        if (bound && !waiting) {
            bindClear = new Rect(bindChip.x() - 22, y + (ROW - 16) / 2, 16, 16);
            float xh = Anim.on(new Key(m, "clearHover"), inView && bindClear.has(mx, my));
            if (xh > 0.01f) Draw.circle(g, bindClear.x(), bindClear.y(), 16, Palette.alpha(Palette.SURFACE_3, xh));
            Icons.draw(g, Icons.CLOSE, bindClear.x() + 4, bindClear.y() + 4, Palette.blend(Palette.TEXT_LO, Palette.TEXT_HI, xh));
        }
        y += ROW;
        Draw.hairline(g, cx, cx + cw, y, Palette.LINE);

        holdRow = new Rect(gx + 3, y + 1, gw - 6, ROW - 2);
        rowHover(g, holdRow, new Key(m, "holdRow"), inView && holdRow.has(mx, my));
        Draw.str(g, font, "Only while held", cx, y + (ROW - 8) / 2, m.isHoldMode() ? Palette.TEXT_HI : Palette.TEXT_MID);
        toggle(g, cx + cw - SW_W, y + (ROW - SW_H) / 2, Anim.to(new Key(m, "sheetHold"), m.isHoldMode() ? 1f : 0f, Anim.FAST));
        return y + ROW + 12;
    }

    private int rowHeight(Setting<?> s) {
        if (s instanceof BooleanSetting || s instanceof EnumSetting<?>) return ROW;
        if (s instanceof NumberSetting<?>) return SLIDER_ROW;
        if (s instanceof ColorSetting cs) return ROW + (expanded.contains(cs) ? pickerHeight() : 0);
        return 0;
    }

    private static int pickerHeight() { return SV_H + 82; }

    private int settingRow(GuiGraphicsExtractor g, Font font, Setting<?> s, int gx, int gw, int x, int w, int y,
                           double mx, double my, boolean inView) {
        int h = rowHeight(s);
        Rect row = new Rect(gx + 3, y + 1, gw - 6, (s instanceof ColorSetting ? ROW : h) - 2);
        boolean over = inView && row.has(mx, my);
        if (over) hoveredSetting = s;
        rowHover(g, row, new Key(s, "hover"), over);

        if (s instanceof BooleanSetting bs) {
            Draw.str(g, font, s.getName(), x, y + (ROW - 8) / 2, bs.get() ? Palette.TEXT_HI : Palette.TEXT_MID);
            toggle(g, x + w - SW_W, y + (ROW - SW_H) / 2, Anim.to(new Key(s, "toggle"), bs.get() ? 1f : 0f, Anim.FAST));
            hits.add(new Hit(s, Kind.TOGGLE, row, null));
        } else if (s instanceof EnumSetting<?> es) {
            enumControl(g, font, es, x, y, w, mx, my, inView);
        } else if (s instanceof NumberSetting<?> ns) {
            slider(g, font, ns, x, y, w, over);
        } else if (s instanceof ColorSetting cs) {
            Draw.str(g, font, s.getName(), x, y + (ROW - 8) / 2, Palette.TEXT_MID);
            int sw = 24, sh = 16, swX = x + w - sw, swY = y + (ROW - sh) / 2;
            boolean open = expanded.contains(cs);
            Draw.roundFixed(g, swX, swY, sw, sh, CHIP_R, open ? Palette.accent : Palette.BORDER_HI);
            Draw.roundFixed(g, swX + 1, swY + 1, sw - 2, sh - 2, CHIP_R - 1, 0xFF8A8A92);
            Draw.roundFixed(g, swX + 1, swY + 1, sw - 2, sh - 2, CHIP_R - 1, cs.argb());
            String hex = String.format(Locale.ROOT, "#%06X", cs.rgb()) + (cs.a() < 255 ? "  " + Math.round(cs.a() / 2.55f) + "%" : "");
            Draw.strRight(g, font, hex, swX - 8, y + (ROW - 7) / 2, Palette.TEXT_LO, Draw.Face.SM);
            hits.add(new Hit(s, Kind.COLOR_HEADER, row, null));
            if (open) colorPicker(g, cs, x, y + ROW, w);
        }
        return y + h;
    }

    private static void rowHover(GuiGraphicsExtractor g, Rect row, Key key, boolean over) {
        float h = Anim.on(key, over);
        if (h > 0.01f) Draw.roundFixed(g, row.x(), row.y(), row.w(), row.h(), GROUP_R - 3, Palette.alpha(Palette.HOVER, 0.55f * h));
    }

    /** A few short modes as a segmented control; more than fit as a dropdown. */
    private void enumControl(GuiGraphicsExtractor g, Font font, EnumSetting<?> es, int x, int y, int w,
                             double mx, double my, boolean inView) {
        Draw.str(g, font, es.getName(), x, y + (ROW - 8) / 2, Palette.TEXT_MID);
        int nameW = Draw.width(font, es.getName());
        Enum<?>[] options = es.constants();
        int total = 0;
        for (Enum<?> o : options) total += Draw.width(font, pretty(o.name()), Draw.Face.SM) + 14;

        if (options.length <= 4 && total <= w - nameW - 16) {
            int tx = x + w - total - 4, ty = y + (ROW - 20) / 2;
            Draw.roundFixed(g, tx, ty, total + 4, 20, 10, Palette.blend(Palette.SURFACE, 0xFF000000, 0.35f));
            int sx = tx + 2;
            Rect sel = null;
            List<Rect> segs = new ArrayList<>();
            for (Enum<?> o : options) {
                int ow = Draw.width(font, pretty(o.name()), Draw.Face.SM) + 14;
                Rect seg = new Rect(sx, ty + 2, ow, 16);
                segs.add(seg);
                if (es.getValue() == o) sel = seg;
                hits.add(new Hit(es, Kind.SEGMENT, seg, o.name()));
                sx += ow;
            }
            // The thumb slides between options; kept relative to the control so it rides along with the sheet.
            if (sel != null) {
                float rx = Anim.to(new Key(es, "segX"), sel.x() - tx, Anim.MEDIUM);
                float rw = Anim.to(new Key(es, "segW"), sel.w(), Anim.MEDIUM);
                int thumbX = tx + Math.round(rx), thumbW = Math.round(rw);
                Draw.shadowFixed(g, thumbX, ty + 3, thumbW, 16, 8, 4, Palette.alpha(Palette.accent, 0.25f), false);
                Draw.capsule(g, thumbX, ty + 2, thumbW, 16, Palette.accent);
            }
            for (int i = 0; i < options.length; i++) {
                Enum<?> o = options[i];
                Rect seg = segs.get(i);
                float on = Anim.to(new Key(es, "seg" + o.name()), es.getValue() == o ? 1f : 0f, Anim.FAST);
                float hv = Anim.on(new Key(es, "segHover" + o.name()), inView && seg.has(mx, my) && es.getValue() != o);
                int color = Palette.blend(Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, hv), Palette.on(Palette.accent), on);
                Draw.str(g, font, pretty(o.name()), seg.x() + 7, seg.y() + 5, color, Draw.Face.SM);
            }
            return;
        }

        int widest = 0;
        for (Enum<?> o : options) widest = Math.max(widest, Draw.width(font, pretty(o.name()), Draw.Face.SM));
        int fw = Math.max(84, Math.min(widest + 34, w - nameW - 16));
        Rect f = new Rect(x + w - fw, y + (ROW - 20) / 2, fw, 20);
        boolean isOpen = openDropdown == es;
        float fh = Anim.on(new Key(es, "fieldHover"), inView && f.has(mx, my));
        Draw.roundFixed(g, f.x(), f.y(), f.w(), f.h(), 6, isOpen ? Palette.accent : Palette.blend(Palette.BORDER_HI, Palette.TEXT_LO, 0.3f * fh));
        Draw.roundFixed(g, f.x() + 1, f.y() + 1, f.w() - 2, f.h() - 2, 5, Palette.blend(Palette.SURFACE_3, Palette.HOVER, Math.max(fh, isOpen ? 1f : 0f)));
        Draw.str(g, font, trim(font, pretty(es.getValue().name()), fw - 30, Draw.Face.SM), f.x() + 9, f.y() + 7, Palette.TEXT_HI, Draw.Face.SM);
        Icons.draw(g, isOpen ? Icons.CHEVRON_UP : Icons.CHEVRON_DOWN, f.x() + f.w() - 16, f.y() + 6, isOpen ? Palette.accent : Palette.TEXT_LO);
        hits.add(new Hit(es, Kind.DROPDOWN, f, null));
        if (isOpen) dropdownAnchor = f;
    }

    private void slider(GuiGraphicsExtractor g, Font font, NumberSetting<?> ns, int x, int y, int w, boolean over) {
        boolean active = dragging != null && dragging.setting() == ns;
        Draw.str(g, font, ns.getName(), x, y + 9, active || over ? Palette.TEXT_HI : Palette.TEXT_MID);
        String value = format(ns.asDouble());
        int vw2 = Draw.width(font, value, Draw.Face.BOLD_SM) + 12;
        Draw.roundFixed(g, x + w - vw2, y + 6, vw2, 15, CHIP_R, active ? Palette.alpha(Palette.accent, 0.18f) : Palette.SURFACE_3);
        Draw.str(g, font, value, x + w - vw2 + 6, y + 10, active ? Palette.accent : Palette.TEXT_HI, Draw.Face.BOLD_SM);

        int ty = y + 29, th = 4;
        float f = Anim.to(new Key(ns, "slider"), (float) ns.fraction(), Anim.FAST * 1.5f);
        Draw.capsule(g, x, ty, w, th, Palette.TRACK);
        int fill = Math.round(w * f);
        if (fill > 1) {
            if (Palette.theme.spec.gradient) Draw.gradientRound(g, x, ty, fill, th, th / 2f, Palette.accent, Palette.gradientAt(f));
            else Draw.capsule(g, x, ty, Math.max(th, fill), th, Palette.accent);
        }
        float grab = Anim.to(new Key(ns, "knob"), active ? 1f : over ? 0.6f : 0f, Anim.FAST);
        float halo = Anim.to(new Key(ns, "halo"), active ? 1f : 0f, Anim.FAST);
        int d = 10 + Math.round(3 * grab);
        int kx = x + fill, ky = ty + th / 2;
        if (halo > 0.01f) Draw.circle(g, kx - (d + 10) / 2, ky - (d + 10) / 2, d + 10, Palette.alpha(Palette.accent, 0.22f * halo));
        Draw.shadowFixed(g, kx - d / 2, ky - d / 2 + 1, d, d, d / 2, 3, Palette.alpha(0xFF000000, 0.5f), false);
        Draw.circle(g, kx - d / 2, ky - d / 2, d, 0xFFFFFFFF);
        hits.add(new Hit(ns, Kind.SLIDER, new Rect(x - 4, y + 20, w + 8, 18), null));
    }

    /** Saturation and brightness square, hue and opacity bars, and preset swatches. */
    private void colorPicker(GuiGraphicsExtractor g, ColorSetting cs, int x, int y, int w) {
        float[] state = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));

        Rect sv = new Rect(x, y + 2, w, SV_H);
        int cols = 48;
        for (int i = 0; i < cols; i++) {
            int x0 = sv.x() + Math.round(sv.w() * i / (float) cols);
            int x1 = sv.x() + Math.round(sv.w() * (i + 1) / (float) cols);
            Draw.gradient(g, x0, sv.y(), x1, sv.y() + sv.h(), Palette.hsv(state[0], i / (float) (cols - 1), 1f), 0xFF000000);
        }
        int kx = sv.x() + Math.round(state[1] * sv.w()), ky = sv.y() + Math.round((1f - state[2]) * sv.h());
        Draw.shadowFixed(g, kx - 6, ky - 5, 12, 12, 6, 3, Palette.alpha(0xFF000000, 0.6f), false);
        Draw.circle(g, kx - 6, ky - 6, 12, 0xFFFFFFFF);
        Draw.circle(g, kx - 4, ky - 4, 8, 0xFF000000 | cs.rgb());
        hits.add(new Hit(cs, Kind.COLOR_SV, sv, null));
        y = sv.y() + sv.h() + 12;

        Rect hue = new Rect(x, y, w, 10);
        Draw.capsule(g, hue.x(), hue.y(), hue.w(), hue.h(), Palette.hsv(0f, 1f, 1f));
        stripes(g, hue, t -> Palette.hsv(t, 1f, 1f));
        barKnob(g, hue, state[0], Palette.hsv(state[0], 1f, 1f));
        hits.add(new Hit(cs, Kind.COLOR_HUE, new Rect(hue.x(), hue.y() - 4, hue.w(), hue.h() + 8), null));
        y += 20;

        Rect alpha = new Rect(x, y, w, 10);
        int rgb = cs.rgb();
        Draw.capsule(g, alpha.x(), alpha.y(), alpha.w(), alpha.h(), 0xFF5E5E66);
        Draw.circle(g, alpha.x() + alpha.w() - 10, alpha.y(), 10, 0xFF000000 | rgb);
        stripes(g, alpha, t -> Palette.alpha(rgb, t));
        barKnob(g, alpha, cs.a() / 255f, cs.argb());
        hits.add(new Hit(cs, Kind.COLOR_ALPHA, new Rect(alpha.x(), alpha.y() - 4, alpha.w(), alpha.h() + 8), null));
        y += 22;

        int d = 14, gap = (w - PRESETS.length * d) / (PRESETS.length - 1);
        for (int i = 0; i < PRESETS.length; i++) {
            int px = x + i * (d + gap);
            if (rgb == PRESETS[i]) Draw.circle(g, px - 2, y - 2, d + 4, Palette.TEXT_HI);
            Draw.circle(g, px - 1, y - 1, d + 2, Palette.SURFACE_2);
            Draw.circle(g, px, y, d, 0xFF000000 | PRESETS[i]);
            hits.add(new Hit(cs, Kind.COLOR_PRESET, new Rect(px - 2, y - 2, d + 4, d + 4), Integer.toString(PRESETS[i])));
        }
    }

    private interface Ramp { int at(float t); }

    /** Fills a bar's straight middle with a colour ramp; its round ends are drawn by the caller. */
    private static void stripes(GuiGraphicsExtractor g, Rect bar, Ramp ramp) {
        int r = bar.h() / 2, x0 = bar.x() + r, x1 = bar.x() + bar.w() - r, n = 40;
        for (int i = 0; i < n; i++) {
            int a = x0 + (x1 - x0) * i / n, b = x0 + (x1 - x0) * (i + 1) / n;
            float t = ((a + b) / 2f - bar.x()) / bar.w();
            Draw.fill(g, a, bar.y(), b, bar.y() + bar.h(), ramp.at(t));
        }
    }

    private static void barKnob(GuiGraphicsExtractor g, Rect bar, float f, int color) {
        int r = bar.h() / 2;
        int kx = bar.x() + r + Math.round(Palette.clamp01(f) * (bar.w() - 2 * r)), ky = bar.y() + r;
        Draw.shadowFixed(g, kx - 7, ky - 6, 14, 14, 7, 3, Palette.alpha(0xFF000000, 0.6f), false);
        Draw.circle(g, kx - 7, ky - 7, 14, 0xFFFFFFFF);
        Draw.circle(g, kx - 5, ky - 5, 10, 0xFF000000 | color);
    }

    // -- The open mode list, over everything --------------------------------------------

    private void dropdown(GuiGraphicsExtractor g, Font font, double mx, double my) {
        dropHits.clear();
        if (openDropdown == null) return;
        Rect a = dropdownAnchor;
        if (a == null || sheetModule == null || a.y() + a.h() < bodyTop() || a.y() > bodyBottom()) {
            openDropdown = null; // scrolled away, or the sheet went
            return;
        }
        Enum<?>[] options = openDropdown.constants();
        int rowH = 20, widest = 0;
        for (Enum<?> o : options) widest = Math.max(widest, Draw.width(font, pretty(o.name()), Draw.Face.SM));
        int pw = Math.max(a.w(), widest + 40), ph = options.length * rowH + 8;
        int px = a.x() + a.w() - pw, py = a.y() + a.h() + 4;
        if (py + ph > bodyBottom() - 4) py = Math.max(bodyTop() + 4, a.y() - 4 - ph);

        float t = Anim.to(new Key(openDropdown, "ddOpen"), 1f, Anim.FAST);
        float outer = Draw.opacity();
        Draw.setOpacity(outer * t);
        g.pose().pushMatrix();
        g.pose().translate(0f, (1f - t) * -4f);
        Draw.shadowFixed(g, px, py + 4, pw, ph, 8, 18, Palette.alpha(0xFF000000, 0.6f), true);
        Draw.roundFixed(g, px, py, pw, ph, 8, Palette.BORDER_HI);
        Draw.roundFixed(g, px + 1, py + 1, pw - 2, ph - 2, 7, Palette.SURFACE_2);
        for (int i = 0; i < options.length; i++) {
            Enum<?> o = options[i];
            Rect r = new Rect(px + 4, py + 4 + i * rowH, pw - 8, rowH);
            boolean sel = openDropdown.getValue() == o;
            float h = Anim.on(new Key(openDropdown, "ddRow" + o.name()), r.has(mx, my));
            if (h > 0.01f) Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h(), 6, Palette.alpha(Palette.HOVER, h));
            Draw.str(g, font, pretty(o.name()), r.x() + 8, r.y() + 7, sel || h > 0.5f ? Palette.TEXT_HI : Palette.TEXT_MID, Draw.Face.SM);
            if (sel) Icons.draw(g, Icons.CHECK, r.x() + r.w() - 15, r.y() + 6, Palette.accent);
            dropHits.add(new Hit(openDropdown, Kind.SEGMENT, r, o.name()));
        }
        g.pose().popMatrix();
        Draw.setOpacity(outer);
    }

    // -- Small parts ---------------------------------------------------------------------

    /** A switch whose knob is at {@code t}: 0 off, 1 on. The knob stretches while it travels. */
    private static void toggle(GuiGraphicsExtractor g, int x, int y, float t) {
        if (t > 0.02f) Draw.shadowFixed(g, x, y, SW_W, SW_H, SW_H / 2, 5, Palette.alpha(Palette.accent, 0.30f * t), true);
        Draw.capsule(g, x, y, SW_W, SW_H, Palette.blend(Palette.BORDER_HI, Palette.accent, t));
        Draw.capsule(g, x + 1, y + 1, SW_W - 2, SW_H - 2, Palette.blend(Palette.SURFACE_3, Palette.accent, t));
        int d = SW_H - 4;
        int kw = d + Math.round(5f * (float) Math.sin(Math.PI * Palette.clamp01(t)));
        int kx = x + 2 + Math.round((SW_W - 4 - kw) * t);
        Draw.shadowFixed(g, kx, y + 3, kw, d, d / 2, 2, Palette.alpha(0xFF000000, 0.45f), false);
        Draw.capsule(g, kx, y + 2, kw, d, Palette.blend(Palette.KNOB, 0xFFFFFFFF, t));
    }

    private static int capWidth(Font font, String label, Draw.Face face, int h) {
        return Math.max(h, Draw.width(font, label, face) + 12);
    }

    /** A key cap: a face over a darker lip. Returns its width. */
    private static int keycap(GuiGraphicsExtractor g, Font font, String label, int x, int y, int h, Draw.Face face, boolean armed) {
        int w = capWidth(font, label, face, h);
        keycapAt(g, font, label, new Rect(x, y, w, h), face, armed, 0f, false);
        return w;
    }

    private static void keycapAt(GuiGraphicsExtractor g, Font font, String label, Rect r, Draw.Face face, boolean armed, float hover, boolean empty) {
        int top = armed ? Palette.blend(Palette.SURFACE_3, Palette.accent, 0.22f) : Palette.blend(Palette.SURFACE_3, Palette.HOVER, hover);
        int lip = armed ? Palette.shade(Palette.accent, 0.55f) : Palette.shade(Palette.SURFACE_3, 0.62f);
        Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h(), CHIP_R, lip);
        Draw.roundFixed(g, r.x(), r.y(), r.w(), r.h() - 1, CHIP_R, top);
        int tw = Draw.width(font, label, face);
        int color = armed ? Palette.accent : empty ? Palette.TEXT_LO : Palette.blend(Palette.TEXT_MID, Palette.TEXT_HI, Math.max(hover, r.h() > 16 ? 1f : 0f));
        Draw.str(g, font, label, r.x() + (r.w() - tw) / 2, r.y() + (r.h() - 1 - 7) / 2, color, face);
    }

    private void edgeFades(GuiGraphicsExtractor g, int top, int bot, double scroll, int full, int view) {
        int c = blurred ? Palette.WINDOW_BLUR : Palette.WINDOW;
        if (scroll < -1) Draw.gradient(g, winX + 1, top, winX + W - 1, top + 12, c, Palette.fade(c, 0f));
        if (full + scroll > view + 1) Draw.gradient(g, winX + 1, bot - 12, winX + W - 1, bot, Palette.fade(c, 0f), c);
    }

    // -- The line at the bottom ------------------------------------------------------

    private void footer(GuiGraphicsExtractor g, Font font) {
        int y = bodyBottom();
        Draw.hairline(g, winX + 1, winX + W - 1, y, Palette.LINE);
        int ty = y + (FOOT - 7) / 2, capY = y + (FOOT - 13) / 2;
        int x = winX + PAD;
        String version = "v" + InkyClient.VERSION;
        int room = W - PAD * 2 - Draw.width(font, version, Draw.Face.SM) - 16;

        if (binding != null) {
            String msg = "Press a key to bind " + binding.getName();
            Draw.str(g, font, msg, x, ty, Palette.accent, Draw.Face.SM);
            x += Draw.width(font, msg, Draw.Face.SM) + 12;
            x = hint(g, font, x, capY, ty, "Esc", "clears it");
        } else if (hoveredSetting != null && !hoveredSetting.getDescription().isBlank()) {
            Draw.str(g, font, trim(font, hoveredSetting.getDescription(), room, Draw.Face.SM), x, ty, Palette.TEXT_MID, Draw.Face.SM);
        } else if (waypointPage()) {
            x = hint(g, font, x, capY, ty, "Click", "show or hide");
            hint(g, font, x, capY, ty, "Right click twice", "remove");
        } else if (selected != null) {
            x = hint(g, font, x, capY, ty, "Esc", "close settings");
            hint(g, font, x, capY, ty, "Scroll", "more settings");
        } else {
            x = hint(g, font, x, capY, ty, "Click", "settings");
            x = hint(g, font, x, capY, ty, "Right click", "on or off");
            x = hint(g, font, x, capY, ty, "Middle click", "bind a key");
            hint(g, font, x, capY, ty, "Ctrl F", "search");
        }
        Draw.strRight(g, font, version, winX + W - PAD, ty, Palette.TEXT_LO, Draw.Face.SM);
    }

    private static int hint(GuiGraphicsExtractor g, Font font, int x, int capY, int ty, String key, String what) {
        x += keycap(g, font, key, x, capY, 13, Draw.Face.SM, false) + 5;
        Draw.str(g, font, what, x, ty, Palette.TEXT_LO, Draw.Face.SM);
        return x + Draw.width(font, what, Draw.Face.SM) + 14;
    }

    private void scrollbar(GuiGraphicsExtractor g, int x, int top, int visible, int full, double scroll) {
        if (full <= visible || visible <= 0) return;
        int thumb = Math.max(24, Math.round((float) visible / full * visible));
        float p = (float) (-scroll / (double) (full - visible));
        int ty = top + Math.round((visible - thumb) * Palette.clamp01(p));
        Draw.capsule(g, x, ty + 4, 3, Math.max(12, thumb - 8), Palette.SCROLL);
    }

    // =============================================================================
    // Input (all coordinates mapped into design units)
    // =============================================================================

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closingAt != 0) return true;
        double mx = event.x() / ui, my = event.y() / ui;
        int button = event.button();

        // An open mode list takes the click: an option picks it, anywhere else just closes it.
        if (openDropdown != null) {
            EnumSetting<?> es = openDropdown;
            openDropdown = null;
            for (Hit hit : dropHits) {
                if (!hit.rect().has(mx, my)) continue;
                es.setValueByName(hit.value());
                InkyClient.CONFIG.markDirty();
                return true;
            }
            return true;
        }

        // The bar: search, tabs, and anywhere else on it moves the window.
        if (mx >= winX && mx < winX + W && my >= winY && my < winY + BAR) {
            if (searchClear != null && searchClear.has(mx, my)) {
                query = "";
                searchFocused = true;
                pageAt = System.currentTimeMillis();
                pageDir = 0;
                return true;
            }
            if (searchBox != null && searchBox.has(mx, my)) {
                searchFocused = true;
                searchBlocks.unfocus();
                packetList.unfocus();
                return true;
            }
            searchFocused = false;
            for (Tab t : tabs) {
                if (!t.rect().has(mx, my)) continue;
                if (page != t.page() || !query.isEmpty()) goToPage(t.page());
                select(null);
                return true;
            }
            if (button == 0) {
                long now = System.currentTimeMillis();
                if (now - lastBarClick < 350) {
                    placeAt((vw - W) / 2, (vh - H) / 2); // double click: back to the middle
                    InkyClient.GUI_LAYOUT.set(LAYOUT_KEY, offsetX, offsetY, true);
                    lastBarClick = 0;
                } else {
                    lastBarClick = now;
                    grabX = mx - winX;
                    grabY = my - winY;
                }
            }
            return true;
        }
        searchFocused = false;
        if (!inBody(mx, my)) return true;

        // The sheet, when it is open: its own controls, and beside it is the way out.
        if (selected != null) {
            if (mx < sheetX()) {
                select(null);
                return true;
            }
            sheetClick(selected, mx, my, button);
            return true;
        }

        if (waypointPage()) {
            if (showAll != null && showAll.has(mx, my)) { WaypointManager.INSTANCE.setAllHidden(false); return true; }
            if (hideAll != null && hideAll.has(mx, my)) { WaypointManager.INSTANCE.setAllHidden(true); return true; }
            if (my < gridTop()) return true;
            for (int i = 0; i < cardRects.size() && i < cardWaypoints.size(); i++) {
                if (!cardRects.get(i).has(mx, my)) continue;
                WaypointManager.Waypoint w = cardWaypoints.get(i);
                if (button == 1) {
                    long now = System.currentTimeMillis();
                    if (w.name().equals(armedWaypoint) && now - armedAt < DELETE_CONFIRM_MS) {
                        WaypointManager.INSTANCE.remove(w.name());
                        armedWaypoint = null;
                    } else {
                        armedWaypoint = w.name();
                        armedAt = now;
                    }
                } else {
                    WaypointManager.INSTANCE.setHidden(w.name(), !w.hidden());
                }
                return true;
            }
            return true;
        }

        if (my < gridTop()) return true;
        for (int i = 0; i < cardRects.size() && i < cardModules.size(); i++) {
            Rect r = cardRects.get(i);
            if (!r.has(mx, my)) continue;
            Module m = cardModules.get(i);
            boolean onSwitch = mx >= r.x() + r.w() - 14 - SW_W - 8;
            if (button == 2) binding = binding == m ? null : m;
            else if (button == 1 || onSwitch) { m.toggle(); InkyClient.CONFIG.markDirty(); }
            else select(m);
            return true;
        }
        return true;
    }

    private void sheetClick(Module m, double mx, double my, int button) {
        if (closeButton != null && closeButton.has(mx, my)) { select(null); return; }
        if (bindClear != null && bindClear.has(mx, my)) {
            m.setKey(GLFW.GLFW_KEY_UNKNOWN);
            m.setHoldMode(false);
            binding = null;
            InkyClient.CONFIG.markDirty();
            return;
        }
        if (bindChip != null && bindChip.has(mx, my)) { binding = binding == m ? null : m; return; }
        if (enableRow != null && enableRow.has(mx, my)) { m.toggle(); InkyClient.CONFIG.markDirty(); return; }
        if (holdRow != null && holdRow.has(mx, my)) { m.toggleHoldMode(); InkyClient.CONFIG.markDirty(); return; }
        if (m instanceof Search search && searchBlocks.mouseClicked(search, mx, my)) return;
        if (m instanceof PacketControl control && packetList.mouseClicked(control, mx, my)) return;

        for (Hit hit : hits) {
            if (!hit.rect().has(mx, my)) continue;
            switch (hit.kind()) {
                case TOGGLE -> ((BooleanSetting) hit.setting()).toggle();
                case SEGMENT -> ((EnumSetting<?>) hit.setting()).setValueByName(hit.value());
                case DROPDOWN -> {
                    EnumSetting<?> es = (EnumSetting<?>) hit.setting();
                    if (button == 1) { es.cycleBack(); break; }
                    openDropdown = es;
                    Key k = new Key(es, "ddOpen");
                    Anim.forget(k);
                    Anim.to(k, 0f, Anim.FAST); // start the list's entrance from nothing
                    return;
                }
                case COLOR_HEADER -> {
                    ColorSetting cs = (ColorSetting) hit.setting();
                    if (!expanded.remove(cs)) { expanded.add(cs); hsv.put(cs, Palette.toHsv(cs.rgb())); }
                    return;
                }
                case COLOR_PRESET -> {
                    ColorSetting cs = (ColorSetting) hit.setting();
                    int rgb = Integer.parseInt(hit.value());
                    cs.setValue((cs.a() << 24) | rgb);
                    hsv.put(cs, Palette.toHsv(rgb));
                }
                case SLIDER, COLOR_SV, COLOR_HUE, COLOR_ALPHA -> {
                    dragging = new Drag(hit.setting(), hit.kind());
                    applyDrag(hit, mx, my);
                }
            }
            InkyClient.CONFIG.markDirty();
            return;
        }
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
                st[1] = Palette.clamp01((float) ((mx - r.x()) / Math.max(1, r.w())));
                st[2] = 1f - Palette.clamp01((float) ((my - r.y()) / Math.max(1, r.h())));
                writeColor(cs, st, cs.a());
            }
            case COLOR_HUE -> {
                ColorSetting cs = (ColorSetting) hit.setting();
                float[] st = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));
                st[0] = Math.min(barFraction(r, mx), 0.999f);
                writeColor(cs, st, cs.a());
            }
            case COLOR_ALPHA -> {
                ColorSetting cs = (ColorSetting) hit.setting();
                float[] st = hsv.computeIfAbsent(cs, k -> Palette.toHsv(k.rgb()));
                writeColor(cs, st, Math.round(barFraction(r, mx) * 255f));
            }
            default -> { }
        }
    }

    /** Where along a hue or opacity bar the mouse is, matching where its knob is drawn. */
    private static float barFraction(Rect r, double mx) {
        int end = 5; // half the bar's height: the knob stops at the round ends' centres
        return Palette.clamp01((float) ((mx - (r.x() + end)) / Math.max(1, r.w() - 2 * end)));
    }

    private static void writeColor(ColorSetting cs, float[] st, int alpha) {
        cs.setValue(((alpha & 0xFF) << 24) | (Palette.hsv(st[0], st[1], st[2]) & 0xFFFFFF));
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!Double.isNaN(grabX)) {
            grabX = Double.NaN;
            InkyClient.GUI_LAYOUT.set(LAYOUT_KEY, offsetX, offsetY, true);
            return true;
        }
        if (dragging != null) { dragging = null; InkyClient.CONFIG.markDirty(); }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        double mx = x / ui, my = y / ui;
        openDropdown = null;
        if (!inBody(mx, my)) return false;
        if (selected != null) {
            if (mx >= sheetX()) sheetTarget += scrollY * 30;
        } else {
            gridTarget += scrollY * 36;
        }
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

        if (openDropdown != null && key == GLFW.GLFW_KEY_ESCAPE) {
            openDropdown = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            searchFocused = true;
            select(null);
            return true;
        }
        if (packetList.focused() && selected instanceof PacketControl control && packetList.keyPressed(control, key)) return true;
        if (searchBlocks.focused() && selected instanceof Search search && searchBlocks.keyPressed(search, key)) return true;

        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!query.isEmpty()) {
                    query = query.substring(0, query.length() - 1);
                    if (query.isEmpty()) { pageAt = System.currentTimeMillis(); pageDir = 0; }
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (!query.isEmpty()) { query = ""; pageAt = System.currentTimeMillis(); pageDir = 0; }
                else searchFocused = false;
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                searchFocused = false;
                if (!cardModules.isEmpty()) select(cardModules.get(0));
                return true;
            }
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (selected != null) select(null); else onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        char c = (char) event.codepoint();
        if (searchBlocks.focused() && searchBlocks.charTyped(c)) return true;
        if (packetList.focused() && packetList.charTyped(c)) return true;
        // With no sheet open, typing anywhere searches: there is nothing else to type into.
        if (!searchFocused && selected == null && binding == null && c > ' ') searchFocused = true;
        if (searchFocused && c >= ' ' && query.length() < 32) {
            if (query.isEmpty()) { pageAt = System.currentTimeMillis(); pageDir = 0; }
            query += c;
            gridScroll = gridTarget = 0;
            return true;
        }
        return super.charTyped(event);
    }

    /** Starts the close transition; the screen actually closes when it finishes. */
    @Override
    public void onClose() {
        if (closingAt != 0) return;
        binding = null;
        dragging = null;
        openDropdown = null;
        searchFocused = false;
        searchBlocks.unfocus();
        packetList.unfocus();
        InkyClient.CONFIG.save();
        closingAt = System.currentTimeMillis();
    }

    @Override
    public void removed() {
        Anim.reset();
        TRIMMED.clear();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /**
     * Fixed state for {@code DebugCapture}: the Render page; with {@code -Dinky.capturePage=sheet}
     * ESP's sheet open with a colour picker, {@code dropdown} Interface's with its Theme list open,
     * {@code packets} PacketControl's, {@code waypoints} the Waypoints page, {@code search} a search.
     */
    public void debugPreset() {
        String capturePage = System.getProperty("inky.capturePage", "");
        page = Category.RENDER.ordinal();
        switch (capturePage) {
            case "sheet" -> {
                select(InkyClient.MODULE_MANAGER.getByName("ESP"));
                if (selected != null) {
                    for (Setting<?> s : selected.getSettings()) {
                        if (s instanceof ColorSetting cs && s.isVisible()) { expanded.add(cs); break; }
                    }
                }
            }
            case "dropdown" -> {
                page = Category.MISC.ordinal();
                select(InkyClient.MODULE_MANAGER.getByName("Interface"));
                if (dev.inky.client.module.modules.misc.Interface.INSTANCE != null) {
                    openDropdown = dev.inky.client.module.modules.misc.Interface.INSTANCE.theme;
                }
            }
            case "packets" -> {
                page = Category.MISC.ordinal();
                select(InkyClient.MODULE_MANAGER.getByName("PacketControl"));
                packetList.debugOpen();
            }
            case "waypoints" -> page = PAGE_WAYPOINTS;
            case "search" -> query = "esp";
            default -> { }
        }
        // -Dinky.captureScroll=N scrolls the sheet (or the grid) down N units; clamped when drawn.
        int scroll = Integer.getInteger("inky.captureScroll", 0);
        if (selected != null) sheetScroll = sheetTarget = -scroll; else gridScroll = gridTarget = -scroll;
        openedAt = 1; // skip the opening transition
        pageAt = 1;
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

    /** The text, cut short with an ellipsis when it is wider than {@code width}. */
    private static String trim(Font font, String text, int width, Draw.Face face) {
        // Asked for every card on every frame, and measuring text is not free: remembered.
        return TRIMMED.computeIfAbsent(face.name() + width + '|' + text, k -> cut(font, text, width, face));
    }

    private static final Map<String, String> TRIMMED = new HashMap<>();

    private static String cut(Font font, String text, int width, Draw.Face face) {
        if (Draw.width(font, text, face) <= width) return text;
        int end = text.length();
        while (end > 1 && Draw.width(font, text.substring(0, end).stripTrailing() + "…", face) > width) end--;
        return text.substring(0, end).stripTrailing() + "…";
    }

    /** The end of a typed query that fits, so the caret stays in view. */
    private static String cutLeft(Font font, String text, int width) {
        int start = 0;
        while (start < text.length() && Draw.width(font, text.substring(start)) > width) start++;
        return text.substring(start);
    }

    private static List<String> wrap(Font font, String text, int width, Draw.Face face) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (Draw.width(font, candidate, face) > width && !line.isEmpty()) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (!line.isEmpty()) out.add(line.toString());
        return out;
    }
}
