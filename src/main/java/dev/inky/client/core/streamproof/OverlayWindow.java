package dev.inky.client.core.streamproof;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import dev.inky.client.InkyClient;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * A borderless, click-through, always-on-top layered window that Windows leaves out of every
 * capture (OBS display and window capture, Discord, the Snipping Tool, PrintScreen).
 *
 * <p>It runs on its own thread, which owns the window and pumps its messages. The render thread
 * hands over finished frames through a one-slot mailbox: a newer frame simply replaces one that
 * has not been shown yet, so a slow present never backs up the game.
 */
final class OverlayWindow implements Runnable {

    private interface User32Ext extends StdCallLibrary {
        User32Ext INSTANCE = Native.load("user32", User32Ext.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean SetWindowDisplayAffinity(WinDef.HWND hwnd, int affinity);

        /** hWndInsertAfter as a raw pointer-sized value: JNA's HWND wrapper rejected HWND_TOPMOST (-1). */
        boolean SetWindowPos(WinDef.HWND hwnd, long insertAfter, int x, int y, int cx, int cy, int flags);
    }

    private static final String CLASS_NAME = "InkyStreamProofOverlay";
    private static final int WDA_EXCLUDEFROMCAPTURE = 0x11;

    private static final int WS_POPUP = 0x80000000;
    private static final int WS_EX_TOPMOST = 0x8, WS_EX_TRANSPARENT = 0x20, WS_EX_TOOLWINDOW = 0x80;
    private static final int WS_EX_LAYERED = 0x80000, WS_EX_NOACTIVATE = 0x08000000;
    private static final int SWP_NOSIZE = 0x1, SWP_NOMOVE = 0x2, SWP_NOACTIVATE = 0x10, SWP_SHOWWINDOW = 0x40;
    private static final long HWND_TOPMOST = -1L;
    private static final int SW_HIDE = 0, SW_SHOWNOACTIVATE = 4, PM_REMOVE = 1, ULW_ALPHA = 2;
    /** Re-assert always-on-top this often, so a fullscreen game raising itself cannot bury the overlay. */
    private static final long TOPMOST_EVERY_NANOS = 500_000_000L;

    private final Object lock = new Object();
    private final Thread thread;
    private volatile boolean running = true;
    /** Set when the window could not be created or excluded from capture. */
    volatile boolean failed;

    // Mailbox, guarded by lock.
    private ByteBuffer incoming, working;
    private boolean hasFrame, wantVisible;
    private int inW, inH, inX, inY;

    // Owned by the overlay thread.
    private WinUser.WindowProc proc;
    private WinDef.HWND hwnd;
    private WinDef.HINSTANCE hInstance;
    private WinDef.HDC memDc;
    private WinDef.HBITMAP bitmap;
    private Pointer bits;
    private int dibW, dibH;
    private boolean shown;
    private int[] scratch = new int[0];
    private long presented;
    private boolean loggedFirst, warnedUlw, warnedShow;
    private long lastTopmostNanos;

    OverlayWindow() {
        thread = new Thread(this, "Inky StreamProof Overlay");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Queues a frame. {@code rgba} holds bottom-up RGBA8 rows with premultiplied colour, exactly as
     * the GPU readback returns them. Called on the render thread; copies, so the source may be
     * unmapped straight after.
     */
    void submit(ByteBuffer rgba, int width, int height, int screenX, int screenY) {
        int bytes = width * height * 4;
        synchronized (lock) {
            if (incoming == null || incoming.capacity() < bytes) {
                incoming = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
            }
            ByteBuffer src = rgba.duplicate();
            src.position(0).limit(bytes);
            incoming.clear();
            incoming.put(src);
            incoming.flip();
            inW = width;
            inH = height;
            inX = screenX;
            inY = screenY;
            hasFrame = true;
            wantVisible = true;
            lock.notifyAll();
        }
    }

    /** Hides the window and drops any frame not yet shown. */
    void hide() {
        synchronized (lock) {
            hasFrame = false;
            wantVisible = false;
            lock.notifyAll();
        }
    }

    void close() {
        running = false;
        synchronized (lock) { lock.notifyAll(); }
    }

    @Override
    public void run() {
        try {
            if (!create()) {
                failed = true;
                destroy();
                return;
            }
            WinUser.MSG msg = new WinUser.MSG();
            while (running) {
                while (User32.INSTANCE.PeekMessage(msg, null, 0, 0, PM_REMOVE)) {
                    User32.INSTANCE.TranslateMessage(msg);
                    User32.INSTANCE.DispatchMessage(msg);
                }

                int w, h, x, y;
                boolean frame, visible;
                synchronized (lock) {
                    if (!hasFrame && wantVisible == shown && running) lock.wait(8);
                    frame = hasFrame;
                    visible = wantVisible;
                    w = inW; h = inH; x = inX; y = inY;
                    if (frame) {
                        ByteBuffer t = working;
                        working = incoming;
                        incoming = t;
                        hasFrame = false;
                    }
                }

                if (frame && visible) present(w, h, x, y);
                if (!visible && shown) {
                    User32.INSTANCE.ShowWindow(hwnd, SW_HIDE);
                    shown = false;
                }
            }
        } catch (Throwable t) {
            InkyClient.LOG.error("StreamProof overlay window failed", t);
            failed = true;
        } finally {
            destroy();
        }
    }

    private boolean create() {
        hInstance = Kernel32.INSTANCE.GetModuleHandle(null);
        proc = (h, msg, wParam, lParam) -> User32.INSTANCE.DefWindowProc(h, msg, wParam, lParam);

        WinUser.WNDCLASSEX wc = new WinUser.WNDCLASSEX();
        wc.cbSize = wc.size();
        wc.lpfnWndProc = proc;
        wc.hInstance = hInstance;
        wc.lpszClassName = CLASS_NAME;
        User32.INSTANCE.RegisterClassEx(wc); // may already exist from an earlier enable; that is fine

        int exStyle = WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
        hwnd = User32.INSTANCE.CreateWindowEx(exStyle, CLASS_NAME, "Inky Overlay", WS_POPUP,
                0, 0, 1, 1, null, null, hInstance, null);
        if (hwnd == null) {
            InkyClient.LOG.error("StreamProof: could not create the overlay window (error {})", Native.getLastError());
            return false;
        }
        // Without this the overlay would be captured like any other window, so it is mandatory.
        // (-Dinky.streamProofNoAffinity=true skips it, only to check the overlay in a screenshot.)
        boolean skipAffinity = Boolean.getBoolean("inky.streamProofNoAffinity");
        InkyClient.LOG.info("StreamProof: overlay window created{}", skipAffinity ? " (capture exclusion SKIPPED for debugging)" : "");
        if (!skipAffinity && !User32Ext.INSTANCE.SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE)) {
            InkyClient.LOG.error("StreamProof: capture exclusion unavailable (error {}); needs Windows 10 2004 or newer",
                    Native.getLastError());
            return false;
        }
        memDc = GDI32.INSTANCE.CreateCompatibleDC(null);
        return memDc != null;
    }

    private void present(int w, int h, int x, int y) {
        if (w <= 0 || h <= 0 || working == null) return;
        ensureDib(w, h);
        if (bits == null) return;

        // RGBA (read as little-endian 0xAABBGGRR) to the DIB's BGRA (0xAARRGGBB). Colour is
        // already premultiplied by the translucent blend, which is what layered windows expect.
        int n = w * h;
        if (scratch.length < n) scratch = new int[n];
        IntBuffer src = working.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        src.get(scratch, 0, n);
        for (int i = 0; i < n; i++) {
            int v = scratch[i];
            scratch[i] = (v & 0xFF00FF00) | ((v >>> 16) & 0xFF) | ((v & 0xFF) << 16);
        }
        bits.getByteBuffer(0, (long) n * 4).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(scratch, 0, n);

        WinUser.BLENDFUNCTION blend = new WinUser.BLENDFUNCTION();
        blend.BlendOp = 0;                      // AC_SRC_OVER
        blend.SourceConstantAlpha = (byte) 255;
        blend.AlphaFormat = 1;                  // AC_SRC_ALPHA
        boolean ok = User32.INSTANCE.UpdateLayeredWindow(hwnd, null, new WinDef.POINT(x, y), new WinUser.SIZE(w, h),
                memDc, new WinDef.POINT(0, 0), 0, blend, ULW_ALPHA);
        int err = ok ? 0 : Kernel32.INSTANCE.GetLastError();
        presented++;
        if (!loggedFirst) {
            loggedFirst = true;
            InkyClient.LOG.info("StreamProof: first overlay frame {}x{} at {},{} ok={} err={}", w, h, x, y, ok, err);
        }
        if (!ok && !warnedUlw) {
            warnedUlw = true;
            InkyClient.LOG.error("StreamProof: UpdateLayeredWindow failed, error {}", err);
        }
        if (presented % 300 == 0) InkyClient.LOG.info("StreamProof: {} overlay frames presented", presented);

        // Show explicitly: SWP_SHOWWINDOW alone left the layered window hidden. Then keep it
        // topmost, re-asserting periodically because a fullscreen game window raises itself.
        long now = System.nanoTime();
        if (!shown || !User32.INSTANCE.IsWindowVisible(hwnd)) {
            User32.INSTANCE.ShowWindow(hwnd, SW_SHOWNOACTIVATE);
            lastTopmostNanos = 0;
        }
        if (now - lastTopmostNanos >= TOPMOST_EVERY_NANOS) {
            lastTopmostNanos = now;
            boolean placed = User32Ext.INSTANCE.SetWindowPos(hwnd, HWND_TOPMOST, 0, 0, 0, 0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
            if (!placed && !warnedShow) {
                warnedShow = true;
                InkyClient.LOG.error("StreamProof: SetWindowPos failed, error {}", Kernel32.INSTANCE.GetLastError());
            }
        }
        if (!shown) {
            InkyClient.LOG.info("StreamProof: overlay window visible={}", User32.INSTANCE.IsWindowVisible(hwnd));
            shown = true;
        }
    }

    private void ensureDib(int w, int h) {
        if (bitmap != null && dibW == w && dibH == h) return;
        if (bitmap != null) GDI32.INSTANCE.DeleteObject(bitmap);
        WinGDI.BITMAPINFO bmi = new WinGDI.BITMAPINFO();
        bmi.bmiHeader.biSize = bmi.bmiHeader.size();
        bmi.bmiHeader.biWidth = w;
        bmi.bmiHeader.biHeight = h; // positive: bottom-up rows, the same order as the GPU readback
        bmi.bmiHeader.biPlanes = 1;
        bmi.bmiHeader.biBitCount = 32;
        bmi.bmiHeader.biCompression = WinGDI.BI_RGB;
        PointerByReference out = new PointerByReference();
        bitmap = GDI32.INSTANCE.CreateDIBSection(memDc, bmi, WinGDI.DIB_RGB_COLORS, out, null, 0);
        bits = bitmap != null ? out.getValue() : null;
        if (bitmap != null) GDI32.INSTANCE.SelectObject(memDc, bitmap);
        dibW = w;
        dibH = h;
    }

    private void destroy() {
        if (bitmap != null) { GDI32.INSTANCE.DeleteObject(bitmap); bitmap = null; }
        if (memDc != null) { GDI32.INSTANCE.DeleteDC(memDc); memDc = null; }
        if (hwnd != null) { User32.INSTANCE.DestroyWindow(hwnd); hwnd = null; }
        if (hInstance != null) User32.INSTANCE.UnregisterClass(CLASS_NAME, hInstance);
        shown = false;
    }
}
