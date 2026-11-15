package dev.inky.client.browser;

import dev.inky.client.InkyClient;

import java.awt.event.KeyEvent;
import java.lang.reflect.Field;

/**
 * Puts a key's hardware scancode on an AWT key event.
 *
 * <p>On Windows, JCEF ignores a key press's key code and works the key out from the event's
 * scancode instead ({@code MapVirtualKey} on the private {@code scancode} field). AWT has no public
 * way to set that field, so an event made by hand says "no key", and Chromium drops the press:
 * letters still type (they come as characters), but Enter, Backspace, the arrows and Ctrl
 * shortcuts do nothing. The game already has the real scancode from GLFW, so it is written into the
 * field here. The field is private to the java.desktop module, which is not opened to mods, so
 * this goes through {@code sun.misc.Unsafe}, the one supported way to reach it without launch flags.
 */
public final class AwtKeys {

    private static final Object UNSAFE;
    private static final long OFFSET;
    private static final java.lang.reflect.Method PUT_LONG;

    static {
        Object unsafe = null;
        long offset = -1;
        java.lang.reflect.Method putLong = null;
        try {
            Class<?> type = Class.forName("sun.misc.Unsafe");
            Field the = type.getDeclaredField("theUnsafe");
            the.setAccessible(true);
            unsafe = the.get(null);
            Field scancode = KeyEvent.class.getDeclaredField("scancode");
            offset = (long) type.getMethod("objectFieldOffset", Field.class).invoke(unsafe, scancode);
            putLong = type.getMethod("putLong", Object.class, long.class, long.class);
        } catch (Throwable e) {
            InkyClient.LOG.warn("[browser] cannot set key scancodes; Enter and arrow keys may not reach pages", e);
        }
        UNSAFE = unsafe;
        OFFSET = offset;
        PUT_LONG = putLong;
    }

    private AwtKeys() {}

    /**
     * {@code event} with GLFW's scancode on it. GLFW marks extended keys (the arrows, Delete, Home)
     * with 0x100; Windows' own lookup wants the plain code, which maps to the same keys.
     */
    public static KeyEvent withScancode(KeyEvent event, int glfwScancode) {
        if (PUT_LONG == null || glfwScancode <= 0) return event;
        try {
            PUT_LONG.invoke(UNSAFE, event, OFFSET, (long) (glfwScancode & 0xFF));
        } catch (Throwable ignored) {
            // The press still goes out, just without a scancode.
        }
        return event;
    }
}
