package org.cef.browser;

import org.cef.CefClient;
import org.cef.callback.CefDragData;
import org.cef.handler.CefRenderHandler;
import org.cef.handler.CefScreenInfo;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * An off-screen Chromium browser that hands its frames to the game instead of drawing into a window.
 *
 * <p>JCEF's own off-screen browser ({@code CefBrowserOsr}) renders through a JOGL canvas, an AWT
 * window component, which cannot exist in a game that runs AWT headless and draws with its own
 * OpenGL. This does what that class does minus the canvas: the browser is created windowless with
 * no component, the same way JCEF creates its dev-tools browser, and every frame Chromium paints
 * arrives in {@link #onPaint} as a block of BGRA pixels, which go to the {@link Sink}.
 *
 * <p>It lives in {@code org.cef.browser} because the class it builds on, {@code CefBrowser_N}, is
 * package-private there.
 */
public class InkyOsrBrowser extends CefBrowser_N implements CefRenderHandler {

    /** Where frames and popups go: called on Chromium's thread, so copy what is needed and return. */
    public interface Sink {
        void paint(boolean popup, ByteBuffer bgra, int width, int height);
        void popupShow(boolean show);
        void popupSize(Rectangle rect);
        default void cursor(int type) { }
    }

    private final boolean transparent;
    private final Sink sink;
    /** Size in device-independent pixels, and how many real pixels each one is. */
    private volatile Rectangle view = new Rectangle(0, 0, 800, 600);
    private volatile double scale = 1.0;
    private final CopyOnWriteArrayList<Consumer<CefPaintEvent>> listeners = new CopyOnWriteArrayList<>();

    public InkyOsrBrowser(CefClient client, String url, boolean transparent, CefRequestContext context, Sink sink) {
        super(client, url, context, null, null, null);
        this.transparent = transparent;
        this.sink = sink;
    }

    // -- CefBrowser ---------------------------------------------------------------------------------

    @Override
    public void createImmediately() {
        if (getNativeRef("CefBrowser") == 0) {
            createBrowser(getClient(), 0L, getUrl(), true, transparent, null, getRequestContext());
        }
    }

    /**
     * JCEF's own focus and window code asks every browser for its component on the AWT thread and
     * uses it without checking; a plain component with no window behind it answers those calls
     * harmlessly.
     */
    private static final Component NO_WINDOW = new Component() { };

    @Override public Component getUIComponent() { return NO_WINDOW; }
    @Override public CefRenderHandler getRenderHandler() { return this; }

    @Override
    protected CefBrowser_N createDevToolsBrowser(CefClient client, String url, CefRequestContext context, CefBrowser_N parent, Point inspectAt) {
        return null;
    }

    @Override
    public CompletableFuture<BufferedImage> createScreenshot(boolean nativeResolution) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("Not available off-screen"));
    }

    // -- What the game calls ------------------------------------------------------------------------

    /**
     * The area to render, in real pixels, and the scale to render at: 2 makes a page lay out as if
     * the area were half as wide and draws it at twice the detail, the way a browser does on a
     * high-resolution screen. Frames arrive at the real pixel size.
     */
    public void resize(int pixelWidth, int pixelHeight, double deviceScale) {
        int w = Math.max(1, (int) Math.round(pixelWidth / deviceScale));
        int h = Math.max(1, (int) Math.round(pixelHeight / deviceScale));
        if (deviceScale == scale && view.width == w && view.height == h) return;
        // Chromium reads the scale when it sizes the page; this JCEF has no way to tell it the
        // scale changed later, so a changed scale takes effect when the browser is next made.
        scale = deviceScale;
        view = new Rectangle(0, 0, w, h);
        wasResized(w, h);
    }

    public double scale() { return scale; }

    public void mouse(MouseEvent event) { sendMouseEvent(event); }
    public void wheel(MouseWheelEvent event) { sendMouseWheelEvent(event); }
    public void key(KeyEvent event) { sendKeyEvent(event); }

    // -- CefRenderHandler ---------------------------------------------------------------------------

    @Override public Rectangle getViewRect(CefBrowser browser) { return view; }

    @Override
    public boolean getScreenInfo(CefBrowser browser, CefScreenInfo info) {
        info.Set(scale, 32, 8, false, view, view);
        return true;
    }

    @Override public Point getScreenPoint(CefBrowser browser, Point viewPoint) { return new Point(viewPoint); }
    @Override public void onPopupShow(CefBrowser browser, boolean show) { sink.popupShow(show); }
    @Override public void onPopupSize(CefBrowser browser, Rectangle size) { sink.popupSize(size); }

    @Override
    public void onPaint(CefBrowser browser, boolean popup, Rectangle[] dirtyRects, ByteBuffer buffer, int width, int height) {
        sink.paint(popup, buffer, width, height);
        if (!listeners.isEmpty()) {
            CefPaintEvent event = new CefPaintEvent(browser, popup, dirtyRects, buffer, width, height);
            for (Consumer<CefPaintEvent> l : listeners) l.accept(event);
        }
    }

    @Override public void addOnPaintListener(Consumer<CefPaintEvent> listener) { listeners.add(listener); }
    @Override public void setOnPaintListener(Consumer<CefPaintEvent> listener) { listeners.clear(); listeners.add(listener); }
    @Override public void removeOnPaintListener(Consumer<CefPaintEvent> listener) { listeners.remove(listener); }

    @Override
    public boolean onCursorChange(CefBrowser browser, int cursorType) {
        sink.cursor(cursorType);
        return true;
    }

    @Override public boolean startDragging(CefBrowser browser, CefDragData dragData, int mask, int x, int y) { return false; }
    @Override public void updateDragCursor(CefBrowser browser, int operation) { }
}
