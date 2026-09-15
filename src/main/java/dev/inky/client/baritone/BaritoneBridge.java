package dev.inky.client.baritone;

import dev.inky.client.InkyClient;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Talks to Baritone without depending on it.
 *
 * <p>The client never links against Baritone: everything goes through reflection on the public
 * {@code baritone.api} interfaces, which Baritone keeps unobfuscated and which the 26.2 builds
 * keep unchanged. Without a Baritone jar in the mods folder {@link #available()} is false and
 * the Baritone modules are never registered.
 *
 * <p>Tasks are started with Baritone's own command strings ({@code mine 64 diamond_ore},
 * {@code goto 100 64 -20}), the most stable surface it has. Settings are written straight into
 * {@code Settings} fields, because the {@code set} command prints a chat line for every change.
 */
public final class BaritoneBridge {

    private static Boolean available;
    private static Class<?> baritoneInterface;
    private static Method getProvider, getSettings, getPrimaryBaritone, getCommandManager, execute;
    private static Method getPathingBehavior, isPathing, isActive;
    private static final Map<String, Method> PROCESS_GETTERS = new HashMap<>();
    private static final Set<String> WARNED = new HashSet<>();

    private BaritoneBridge() {}

    /** True when a Baritone jar with its API is installed. Checked once, without initialising Baritone. */
    public static boolean available() {
        if (available != null) return available;
        try {
            ClassLoader loader = BaritoneBridge.class.getClassLoader();
            Class<?> api = Class.forName("baritone.api.BaritoneAPI", false, loader);
            Class<?> provider = Class.forName("baritone.api.IBaritoneProvider", false, loader);
            baritoneInterface = Class.forName("baritone.api.IBaritone", false, loader);
            Class<?> commands = Class.forName("baritone.api.command.manager.ICommandManager", false, loader);
            Class<?> pathing = Class.forName("baritone.api.behavior.IPathingBehavior", false, loader);
            Class<?> process = Class.forName("baritone.api.process.IBaritoneProcess", false, loader);
            getProvider = api.getMethod("getProvider");
            getSettings = api.getMethod("getSettings");
            getPrimaryBaritone = provider.getMethod("getPrimaryBaritone");
            getCommandManager = baritoneInterface.getMethod("getCommandManager");
            execute = commands.getMethod("execute", String.class);
            getPathingBehavior = baritoneInterface.getMethod("getPathingBehavior");
            isPathing = pathing.getMethod("isPathing");
            isActive = process.getMethod("isActive");
            available = true;
            InkyClient.LOG.info("Baritone found: adding the Baritone category");
        } catch (Throwable t) {
            available = false;
        }
        return available;
    }

    private static Object baritone() throws ReflectiveOperationException {
        return getPrimaryBaritone.invoke(getProvider.invoke(null));
    }

    /** Runs a Baritone command without its prefix, for example {@code mine 16 iron_ore}. */
    public static boolean command(String command) {
        if (!available()) return false;
        try {
            Object result = execute.invoke(getCommandManager.invoke(baritone()), command);
            return !(result instanceof Boolean ok) || ok;
        } catch (Throwable t) {
            warn("command", "command \"" + command + "\" failed", t);
            return false;
        }
    }

    public static boolean isPathing() {
        if (!available()) return false;
        try {
            return (Boolean) isPathing.invoke(getPathingBehavior.invoke(baritone()));
        } catch (Throwable t) {
            warn("isPathing", "could not read the pathing state", t);
            return false;
        }
    }

    /** Whether the process behind an {@code IBaritone} getter (such as {@code getMineProcess}) is running. */
    public static boolean processActive(String getter) {
        if (!available()) return false;
        try {
            Method m = PROCESS_GETTERS.get(getter);
            if (m == null) {
                m = baritoneInterface.getMethod(getter);
                PROCESS_GETTERS.put(getter, m);
            }
            return (Boolean) isActive.invoke(m.invoke(baritone()));
        } catch (Throwable t) {
            warn(getter, "could not read " + getter, t);
            return false;
        }
    }

    /** Sets a Baritone setting quietly. Numbers are converted to the setting's own type. */
    public static boolean set(String name, Object value) {
        if (!available()) return false;
        try {
            Object settings = getSettings.invoke(null);
            Object setting = settings.getClass().getField(name).get(settings);
            Field valueField = setting.getClass().getField("value");
            valueField.set(setting, convert(value, valueField.get(setting)));
            return true;
        } catch (Throwable t) {
            warn("set:" + name, "could not set " + name, t);
            return false;
        }
    }

    /** Current value of a Baritone setting, or null. */
    public static Object get(String name) {
        if (!available()) return null;
        try {
            Object settings = getSettings.invoke(null);
            Object setting = settings.getClass().getField(name).get(settings);
            return setting.getClass().getField("value").get(setting);
        } catch (Throwable t) {
            warn("get:" + name, "could not read " + name, t);
            return null;
        }
    }

    private static Object convert(Object value, Object current) {
        if (!(value instanceof Number n)) return value;
        if (current instanceof Integer) return n.intValue();
        if (current instanceof Long) return n.longValue();
        if (current instanceof Float) return n.floatValue();
        if (current instanceof Double) return n.doubleValue();
        return value;
    }

    private static void warn(String key, String message, Throwable t) {
        Throwable cause = t instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t;
        if (WARNED.add(key)) InkyClient.LOG.warn("[Baritone] {}: {}", message, cause.toString());
    }
}
