package dev.inky.client.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.inky.client.InkyClient;
import dev.inky.client.browser.WebBrowser;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.cef.browser.InkyOsrBrowser;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;

import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A web browser inside the game, for finding and downloading schematics.
 *
 * <p>The page is a real Chromium page rendered off-screen (WebBrowser, InkyOsrBrowser): each frame
 * Chromium paints is copied into a texture and drawn here, and the mouse and keyboard are passed to
 * it as the events it expects. It opens on the schematic sites, and whatever you download goes
 * straight into the schematics folder, unzipped, ready to place from the Schematics menu.
 *
 * <p>The page stays loaded when you leave, so coming back finds it where it was.
 */
public class SchematicBrowserScreen extends Screen {

    /** The sites the toolbar links to. */
    private static final String[][] SITES = {
        {"Planet Minecraft", "https://www.planetminecraft.com/projects/tag/schematics/", "PMC"},
        {"Minecraft-Schematics", "https://www.minecraft-schematics.com/", "MC-Schem"},
        {"schemat.io", "https://schemat.io/schematics", "schemat"},
    };
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("inky-client", "browser");
    private static final int BAR = 24, STATUS = 14, PAD = 4;
    /** Pixels one wheel notch scrolls, as a desktop browser does. */
    private static final int SCROLL_PIXELS = 100;

    // One browser for the whole session, so the page survives closing the screen.
    private static InkyOsrBrowser browser;
    private static final Frame FRAME = new Frame();
    private static DynamicTexture texture;
    private static int textureW, textureH;
    private static volatile String title = "", address = SITES[0][1], lastDownload;
    private static volatile boolean loading;

    private final Screen parent;
    private EditBox addressBox;
    private final List<Button> buttons = new ArrayList<>();
    private int viewX, viewY, viewW, viewH;
    private double lastMouseX = -1, lastMouseY = -1;
    private int heldButtons;
    private boolean focusGiven;

    private record Button(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    public SchematicBrowserScreen(Screen parent) {
        super(Component.literal("Schematic browser"));
        this.parent = parent;
    }

    // -- Frames from Chromium -------------------------------------------------------------------------

    /**
     * The latest frame, copied off Chromium's thread and taken by the render thread. Popups (a
     * dropdown's list) are painted separately and laid over the page where Chromium says.
     */
    private static final class Frame implements InkyOsrBrowser.Sink {
        int[] pixels = new int[0], popup = new int[0];
        int width, height, popupW, popupH;
        Rectangle popupRect;
        boolean popupShown, dirty;

        @Override
        public synchronized void paint(boolean isPopup, ByteBuffer bgra, int w, int h) {
            IntBuffer ints = bgra.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            if (isPopup) {
                if (popup.length != w * h) popup = new int[w * h];
                ints.get(popup, 0, Math.min(popup.length, ints.remaining()));
                popupW = w;
                popupH = h;
            } else {
                if (pixels.length != w * h) pixels = new int[w * h];
                ints.get(pixels, 0, Math.min(pixels.length, ints.remaining()));
                width = w;
                height = h;
            }
            dirty = true;
        }

        @Override public synchronized void popupShow(boolean show) { popupShown = show; dirty = true; }
        @Override public synchronized void popupSize(Rectangle rect) { popupRect = rect; }

        /** Into the texture: Chromium's BGRA words become the image's RGBA ones. */
        synchronized boolean upload(NativeImage image) {
            if (!dirty || width != image.getWidth() || height != image.getHeight()) return false;
            ByteBuffer target = MemoryUtil.memByteBuffer(image.getPointer(), width * height * 4);
            IntBuffer out = target.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            for (int i = 0; i < width * height; i++) out.put(i, swap(pixels[i]));
            if (popupShown && popupRect != null && popup.length == popupW * popupH) {
                for (int y = 0; y < popupH; y++) {
                    int ty = popupRect.y + y;
                    if (ty < 0 || ty >= height) continue;
                    for (int x = 0; x < popupW; x++) {
                        int tx = popupRect.x + x;
                        if (tx >= 0 && tx < width) out.put(ty * width + tx, swap(popup[y * popupW + x]));
                    }
                }
            }
            dirty = false;
            return true;
        }

        private static int swap(int argb) {
            // 0xAARRGGBB in, 0xAABBGGRR out, with alpha forced: pages are opaque.
            return 0xFF000000 | (argb & 0x0000FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
        }
    }

    // -- Setup --------------------------------------------------------------------------------------

    @Override
    protected void init() {
        WebBrowser.start();
        WebBrowser.setListener(new WebBrowser.Listener() {
            @Override public void title(String t) { title = t == null ? "" : t; }
            @Override public void address(String url) {
                address = url;
                Minecraft.getInstance().execute(() -> { if (addressBox != null && !addressBox.isFocused()) addressBox.setValue(url); });
            }
            @Override public void loading(boolean l) { loading = l; }
            @Override public void downloaded(Path file, String message) {
                lastDownload = message;
                Minecraft.getInstance().execute(() -> InkyClient.NOTIFICATIONS.push("Browser: " + message, true));
            }
        });
        Font font = Minecraft.getInstance().font;
        int addrX = PAD + 3 * 22 + 4;
        // Short site names when the full ones would squeeze the address bar below 160.
        shortNames = width - addrX - rightWidth(font, false) - PAD < 160;
        int addrW = Math.max(60, width - addrX - rightWidth(font, shortNames) - PAD);
        addressBox = new EditBox(font, addrX, 5, addrW, 14, Component.literal("Address"));
        addressBox.setMaxLength(2048);
        addressBox.setValue(address);
        addRenderableWidget(addressBox);
        layoutView();
    }

    private void layoutView() {
        viewX = PAD;
        viewY = BAR;
        viewW = width - PAD * 2;
        viewH = height - BAR - STATUS;
    }

    /**
     * How much detail pages are drawn at: half the GUI scale, so on a 4K or ultrawide screen a page
     * lays out like a normal desktop browser instead of shrinking to fit every real pixel.
     */
    private static double deviceScale() {
        return Math.max(1.0, Minecraft.getInstance().getWindow().getGuiScale() / 2.0);
    }

    /** The browser, made once Chromium is ready, sized to the screen in real pixels for sharp text. */
    private void ensureBrowser() {
        if (WebBrowser.state() != WebBrowser.State.READY) return;
        int guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        int pw = Math.max(64, viewW * guiScale), ph = Math.max(64, viewH * guiScale);
        double scale = deviceScale();
        if (browser != null && browser.scale() != scale) {
            browser.close(true); // the GUI scale changed: a new browser picks up the new scale
            browser = null;
        }
        if (browser == null) {
            browser = WebBrowser.open(address, FRAME, pw, ph, scale);
            if (browser == null) return;
        }
        browser.resize(pw, ph, scale);
        browser.setWindowVisibility(true);
        if (!focusGiven && !addressBox.isFocused()) {
            browser.setFocus(true); // so typing goes to the page without clicking it first
            focusGiven = true;
        }
        // The texture follows the frames Chromium actually paints, which can differ by a pixel.
        int fw = FRAME.width > 0 ? FRAME.width : pw, fh = FRAME.height > 0 ? FRAME.height : ph;
        if (texture == null || textureW != fw || textureH != fh) {
            if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
            texture = new DynamicTexture(() -> "Inky browser", fw, fh, true);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            textureW = fw;
            textureH = fh;
        }
    }

    /** Closes the page for good; called when the game stops. */
    public static void closeBrowser() {
        if (browser != null) {
            browser.close(true);
            browser = null;
        }
    }

    // -- Drawing ------------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        Font font = Minecraft.getInstance().font;
        buttons.clear();
        Draw.fill(g, 0, 0, width, height, 0xFF0E0F13);

        // Toolbar.
        int x = PAD;
        x = button(g, font, x, 4, "<", () -> { if (browser != null) browser.goBack(); }, mx, my);
        x = button(g, font, x, 4, ">", () -> { if (browser != null) browser.goForward(); }, mx, my);
        button(g, font, x, 4, loading ? "x" : "↻", () -> {
            if (browser == null) return;
            if (loading) browser.stopLoad(); else browser.reload();
        }, mx, my);
        // Left to right after the address bar: the sites, the ad blocker, and the way back.
        int sx = addressBox.getX() + addressBox.getWidth() + 6;
        for (String[] site : SITES) sx = button(g, font, sx, 4, shortNames ? site[2] : site[0], () -> go(site[1]), mx, my);
        sx = button(g, font, sx, 4, adLabel(shortNames), () -> {
            dev.inky.client.browser.AdBlocker.setEnabled(!dev.inky.client.browser.AdBlocker.enabled());
            if (browser != null) browser.reload();
        }, mx, my);
        button(g, font, sx, 4, "Schematics", this::onClose, mx, my);

        // The page.
        ensureBrowser();
        if (WebBrowser.state() == WebBrowser.State.READY && browser != null && texture != null) {
            if (FRAME.upload(texture.getPixels())) texture.upload();
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, viewX, viewY, 0, 0, viewW, viewH, textureW, textureH, textureW, textureH);
            sendMouseMove(mx, my);
        } else {
            Draw.round(g, viewX, viewY, viewW, viewH, 6, 0xFF16181F);
            String status = WebBrowser.status();
            float pct = WebBrowser.percent();
            if (WebBrowser.state() == WebBrowser.State.INSTALLING && pct >= 0) status += "  " + Math.round(pct) + "%";
            int tw = Draw.width(font, status);
            Draw.str(g, font, status, viewX + (viewW - tw) / 2, viewY + viewH / 2 - 4,
                WebBrowser.state() == WebBrowser.State.FAILED ? Palette.WARN : Palette.TEXT_HI);
            if (WebBrowser.state() == WebBrowser.State.INSTALLING && pct >= 0) {
                int bw = Math.min(300, viewW - 40), bx = viewX + (viewW - bw) / 2, by = viewY + viewH / 2 + 10;
                Draw.round(g, bx, by, bw, 4, 2, 0x40FFFFFF);
                Draw.round(g, bx, by, Math.round(bw * Math.min(1f, pct / 100f)), 4, 2, 0xFF3A6FD8);
            }
        }

        // Status line.
        String left = lastDownload != null ? lastDownload : (loading ? "Loading..." : title);
        Draw.str(g, font, left == null ? "" : left, PAD, height - STATUS + 3, lastDownload != null ? Palette.SUCCESS : Palette.TEXT_LO);
        String right = "Downloads go to your schematics folder";
        Draw.str(g, font, right, width - PAD - Draw.width(font, right), height - STATUS + 3, Palette.TEXT_LO);

        super.extractRenderState(g, mx, my, a); // the address box
    }

    private boolean shortNames;

    /** The ad blocker's label: what it stopped on this page, or that it is off. */
    private static String adLabel(boolean shortName) {
        if (!dev.inky.client.browser.AdBlocker.enabled()) return shortName ? "Ads on" : "Ads allowed";
        return (shortName ? "Blocked " : "Ads blocked: ") + dev.inky.client.browser.AdBlocker.blockedOnPage();
    }

    /** Width of everything right of the address bar, laid out as the toolbar draws it. */
    private static int rightWidth(Font font, boolean shortName) {
        int w = 6;
        for (String[] s : SITES) w += Math.max(18, Draw.width(font, shortName ? s[2] : s[0]) + 12) + 4;
        w += Math.max(18, Draw.width(font, adLabel(shortName) + "000") + 12) + 4; // room for the count to grow
        w += Math.max(18, Draw.width(font, "Schematics") + 12);
        return w;
    }

    private int button(GuiGraphicsExtractor g, Font font, int x, int y, String label, Runnable action, int mx, int my) {
        int w = Math.max(18, Draw.width(font, label) + 12), h = 16;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        Draw.round(g, x, y, w, h, 4, hover ? 0xFF3A6FD8 : 0xFF2A2F3A);
        Draw.str(g, font, label, x + (w - Draw.width(font, label)) / 2, y + 4, Palette.TEXT_HI);
        buttons.add(new Button(x, y, w, h, action));
        return x + w + 4;
    }

    private void go(String url) {
        String u = url.trim();
        if (u.isEmpty()) return;
        if (!u.contains("://")) u = u.contains(".") && !u.contains(" ") ? "https://" + u : "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(u, java.nio.charset.StandardCharsets.UTF_8);
        address = u;
        addressBox.setValue(u);
        addressBox.setFocused(false);
        if (browser != null) browser.loadURL(u);
    }

    // -- Input to the page --------------------------------------------------------------------------

    private boolean inView(double mx, double my) {
        return mx >= viewX && mx < viewX + viewW && my >= viewY && my < viewY + viewH;
    }

    /** Game coordinates to page pixels. */
    private int px(double mx) { return (int) ((mx - viewX) * Minecraft.getInstance().getWindow().getGuiScale() / deviceScale()); }
    private int py(double my) { return (int) ((my - viewY) * Minecraft.getInstance().getWindow().getGuiScale() / deviceScale()); }

    private static final java.awt.Component SOURCE = new java.awt.Component() { };
    static java.awt.Component source() { return SOURCE; }

    private int modifiers() {
        long window = Minecraft.getInstance().getWindow().handle();
        int m = 0;
        if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS) m |= InputEvent.SHIFT_DOWN_MASK;
        if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS) m |= InputEvent.CTRL_DOWN_MASK;
        if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS) m |= InputEvent.ALT_DOWN_MASK;
        return m | heldButtons;
    }

    private static int awtButton(int glfw) {
        return switch (glfw) {
            case 1 -> java.awt.event.MouseEvent.BUTTON3;
            case 2 -> java.awt.event.MouseEvent.BUTTON2;
            default -> java.awt.event.MouseEvent.BUTTON1;
        };
    }

    private static int buttonMask(int glfw) {
        return switch (glfw) {
            case 1 -> InputEvent.BUTTON3_DOWN_MASK;
            case 2 -> InputEvent.BUTTON2_DOWN_MASK;
            default -> InputEvent.BUTTON1_DOWN_MASK;
        };
    }

    private void sendMouseMove(double mx, double my) {
        if (browser == null || (mx == lastMouseX && my == lastMouseY)) return;
        lastMouseX = mx;
        lastMouseY = my;
        if (!inView(mx, my)) return;
        int id = heldButtons != 0 ? java.awt.event.MouseEvent.MOUSE_DRAGGED : java.awt.event.MouseEvent.MOUSE_MOVED;
        browser.mouse(new java.awt.event.MouseEvent(SOURCE, id, System.currentTimeMillis(), modifiers(), px(mx), py(my), 0, false));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        for (Button b : List.copyOf(buttons)) {
            if (event.button() == 0 && b.contains(event.x(), event.y())) { b.action().run(); return true; }
        }
        if (browser != null && inView(event.x(), event.y())) {
            addressBox.setFocused(false);
            setFocused(null);
            browser.setFocus(true);
            heldButtons |= buttonMask(event.button());
            browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                modifiers(), px(event.x()), py(event.y()), doubleClick ? 2 : 1, false, awtButton(event.button())));
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (browser != null && (heldButtons & buttonMask(event.button())) != 0) {
            heldButtons &= ~buttonMask(event.button());
            browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                modifiers(), px(event.x()), py(event.y()), 1, false, awtButton(event.button())));
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (browser != null && inView(x, y)) {
            // JCEF hands Chromium the amount as pixels, and a negative rotation scrolls down: the
            // game's wheel gives -1 for down, so it passes straight through, 100 pixels a notch.
            int rotation = (int) Math.signum(scrollY);
            if (rotation == 0) return true;
            browser.wheel(new java.awt.event.MouseWheelEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                modifiers(), px(x), py(y), 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, SCROLL_PIXELS, rotation));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (addressBox.isFocused()) {
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) { go(addressBox.getValue()); return true; }
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) { addressBox.setFocused(false); return true; }
            return super.keyPressed(event);
        }
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (browser != null) {
            int vk = awtKey(event.key());
            if (vk != 0) {
                browser.key(dev.inky.client.browser.AwtKeys.withScancode(new java.awt.event.KeyEvent(SOURCE, java.awt.event.KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), modifiers(), vk, enterOrTab(vk), java.awt.event.KeyEvent.KEY_LOCATION_STANDARD), event.scancode()));
                // Enter, Tab and Backspace also type, the way a real keyboard does.
                if (vk == java.awt.event.KeyEvent.VK_ENTER || vk == java.awt.event.KeyEvent.VK_TAB || vk == java.awt.event.KeyEvent.VK_BACK_SPACE) {
                    browser.key(new java.awt.event.KeyEvent(SOURCE, java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), modifiers(),
                        java.awt.event.KeyEvent.VK_UNDEFINED, enterOrTab(vk), java.awt.event.KeyEvent.KEY_LOCATION_UNKNOWN));
                }
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private static char enterOrTab(int vk) {
        return switch (vk) {
            case java.awt.event.KeyEvent.VK_ENTER -> '\r';
            case java.awt.event.KeyEvent.VK_TAB -> '\t';
            case java.awt.event.KeyEvent.VK_BACK_SPACE -> '\b';
            default -> java.awt.event.KeyEvent.CHAR_UNDEFINED;
        };
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (!addressBox.isFocused() && browser != null) {
            int vk = awtKey(event.key());
            if (vk != 0) {
                browser.key(dev.inky.client.browser.AwtKeys.withScancode(new java.awt.event.KeyEvent(SOURCE, java.awt.event.KeyEvent.KEY_RELEASED,
                    System.currentTimeMillis(), modifiers(), vk, java.awt.event.KeyEvent.CHAR_UNDEFINED, java.awt.event.KeyEvent.KEY_LOCATION_STANDARD), event.scancode()));
                return true;
            }
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!addressBox.isFocused() && browser != null) {
            browser.key(new java.awt.event.KeyEvent(SOURCE, java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), modifiers(),
                java.awt.event.KeyEvent.VK_UNDEFINED, (char) event.codepoint(), java.awt.event.KeyEvent.KEY_LOCATION_UNKNOWN));
            return true;
        }
        return super.charTyped(event);
    }

    /** GLFW's key codes to AWT's. Letters, digits and most punctuation share their codes. */
    private static int awtKey(int glfw) {
        if (glfw >= GLFW.GLFW_KEY_A && glfw <= GLFW.GLFW_KEY_Z) return glfw;
        if (glfw >= GLFW.GLFW_KEY_0 && glfw <= GLFW.GLFW_KEY_9) return glfw;
        if (glfw >= GLFW.GLFW_KEY_F1 && glfw <= GLFW.GLFW_KEY_F12) return java.awt.event.KeyEvent.VK_F1 + (glfw - GLFW.GLFW_KEY_F1);
        return switch (glfw) {
            case GLFW.GLFW_KEY_SPACE -> java.awt.event.KeyEvent.VK_SPACE;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> java.awt.event.KeyEvent.VK_ENTER;
            case GLFW.GLFW_KEY_TAB -> java.awt.event.KeyEvent.VK_TAB;
            case GLFW.GLFW_KEY_BACKSPACE -> java.awt.event.KeyEvent.VK_BACK_SPACE;
            case GLFW.GLFW_KEY_DELETE -> java.awt.event.KeyEvent.VK_DELETE;
            case GLFW.GLFW_KEY_INSERT -> java.awt.event.KeyEvent.VK_INSERT;
            case GLFW.GLFW_KEY_LEFT -> java.awt.event.KeyEvent.VK_LEFT;
            case GLFW.GLFW_KEY_RIGHT -> java.awt.event.KeyEvent.VK_RIGHT;
            case GLFW.GLFW_KEY_UP -> java.awt.event.KeyEvent.VK_UP;
            case GLFW.GLFW_KEY_DOWN -> java.awt.event.KeyEvent.VK_DOWN;
            case GLFW.GLFW_KEY_HOME -> java.awt.event.KeyEvent.VK_HOME;
            case GLFW.GLFW_KEY_END -> java.awt.event.KeyEvent.VK_END;
            case GLFW.GLFW_KEY_PAGE_UP -> java.awt.event.KeyEvent.VK_PAGE_UP;
            case GLFW.GLFW_KEY_PAGE_DOWN -> java.awt.event.KeyEvent.VK_PAGE_DOWN;
            case GLFW.GLFW_KEY_MINUS -> java.awt.event.KeyEvent.VK_MINUS;
            case GLFW.GLFW_KEY_EQUAL -> java.awt.event.KeyEvent.VK_EQUALS;
            case GLFW.GLFW_KEY_COMMA -> java.awt.event.KeyEvent.VK_COMMA;
            case GLFW.GLFW_KEY_PERIOD -> java.awt.event.KeyEvent.VK_PERIOD;
            case GLFW.GLFW_KEY_SLASH -> java.awt.event.KeyEvent.VK_SLASH;
            case GLFW.GLFW_KEY_SEMICOLON -> java.awt.event.KeyEvent.VK_SEMICOLON;
            case GLFW.GLFW_KEY_APOSTROPHE -> java.awt.event.KeyEvent.VK_QUOTE;
            case GLFW.GLFW_KEY_LEFT_BRACKET -> java.awt.event.KeyEvent.VK_OPEN_BRACKET;
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> java.awt.event.KeyEvent.VK_CLOSE_BRACKET;
            case GLFW.GLFW_KEY_BACKSLASH -> java.awt.event.KeyEvent.VK_BACK_SLASH;
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> java.awt.event.KeyEvent.VK_BACK_QUOTE;
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> java.awt.event.KeyEvent.VK_SHIFT;
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> java.awt.event.KeyEvent.VK_CONTROL;
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> java.awt.event.KeyEvent.VK_ALT;
            default -> 0;
        };
    }

    /** For the self-test: load a page in the shared browser. */
    public static void debugGo(String url) {
        address = url;
        if (browser != null) browser.loadURL(url);
    }

    /** For the self-test: a wheel event with explicit type, amount and rotation, at page pixels. */
    public static void debugWheel(int x, int y, int type, int amount, int rotation) {
        if (browser == null) return;
        browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false));
        browser.wheel(new java.awt.event.MouseWheelEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, x, y, 0, false, type, amount, rotation));
    }

    /** For the self-test: a real left click at page pixels (a user gesture, unlike a scripted click). */
    public static void debugClick(int x, int y) {
        if (browser == null) return;
        long t = System.currentTimeMillis();
        browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_MOVED, t, 0, x, y, 0, false));
        browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_PRESSED, t, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1));
        browser.mouse(new java.awt.event.MouseEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_RELEASED, t + 60, 0, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    /** For the self-test: run a script in the page. */
    public static void debugScript(String js) {
        if (browser != null) browser.executeJavaScript(js, "inky://debug", 0);
    }

    /** For the self-test: whether a page is loading, and the last download message. */
    public static boolean debugLoading() { return loading; }
    public static String debugLastDownload() { return lastDownload; }
    public static String debugTitle() { return title; }
    public static String debugAddress() { return address; }

    // -- Leaving ------------------------------------------------------------------------------------

    @Override
    public void onClose() {
        if (browser != null) browser.setWindowVisibility(false);
        WebBrowser.setListener(null);
        lastDownload = null;
        if (parent instanceof SchematicScreen) {
            Minecraft.getInstance().gui.setScreen(new SchematicScreen()); // fresh, so new downloads are listed
        } else {
            Minecraft.getInstance().gui.setScreen(parent);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
}
