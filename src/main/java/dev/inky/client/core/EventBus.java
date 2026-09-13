package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.event.Event;
import dev.inky.client.module.Module;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Annotation-free, reflection-discovered publish/subscribe bus. Listeners register with
 * {@link #subscribe(Object)}; any public {@code onEvent(SomeEvent)} method is wired up
 * automatically. Dispatch goes through {@link MethodHandle}s bound once at subscribe time rather
 * than reflective invocation on the tick path, and stops early once an event is cancelled.
 *
 * <p>The listener lists are copy-on-write. The previous implementation iterated a synchronized
 * list while holding its monitor, so a listener that subscribed or unsubscribed during dispatch
 * (or disabled a module that did) raised a ConcurrentModificationException from inside the tick.
 * Iteration here is over an immutable snapshot, so mutation during dispatch is safe and simply
 * takes effect on the next post.
 *
 * <p>Dispatch is keyed on the exact runtime class of the event. There is deliberately no
 * supertype walk: every event type in this client is concrete and posted directly, and an
 * inheritance search on the hot path would cost more than it is worth. A listener for an
 * abstract event type will not be called.
 */
public class EventBus {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    private final Map<Class<? extends Event>, CopyOnWriteArrayList<ListenerEntry>> listeners = new ConcurrentHashMap<>();

    public void subscribe(Object listener) {
        for (Method method : listener.getClass().getMethods()) {
            if (!method.getName().equals("onEvent")) continue;
            if (method.isSynthetic() || method.isBridge()) continue; // covariant overrides duplicate otherwise
            Class<?>[] params = method.getParameterTypes();
            if (params.length != 1) continue;
            if (!Event.class.isAssignableFrom(params[0])) continue;

            @SuppressWarnings("unchecked")
            Class<? extends Event> eventType = (Class<? extends Event>) params[0];
            try {
                MethodHandle handle = LOOKUP.unreflect(method);
                listeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                         .add(new ListenerEntry(listener, handle));
            } catch (IllegalAccessException e) {
                InkyClient.LOG.error("Failed to bind listener {}", method, e);
            }
        }
    }

    public void unsubscribe(Object listener) {
        for (List<ListenerEntry> list : listeners.values()) {
            list.removeIf(e -> e.target == listener);
        }
    }

    public <T extends Event> T post(T event) {
        List<ListenerEntry> entries = listeners.get(event.getClass());
        if (entries == null || entries.isEmpty()) return event;

        for (ListenerEntry entry : entries) {
            // Only deliver to enabled modules; lifecycle is driven directly, not through the bus.
            if (entry.target instanceof Module m && !m.isEnabled()) continue;
            try {
                entry.handle.invoke(entry.target, event);
            } catch (Throwable ex) {
                // One misbehaving listener must not abort dispatch or crash the tick.
                InkyClient.LOG.error("EventBus dispatch error in {}",
                        entry.target.getClass().getSimpleName(), ex);
            }
            if (event.isCancelled()) break;
        }
        return event;
    }

    /** Listener count for a given event type, for diagnostics. */
    public int listenerCount(Class<? extends Event> type) {
        List<ListenerEntry> l = listeners.get(type);
        return l == null ? 0 : l.size();
    }

    private static final class ListenerEntry {
        final Object target;
        final MethodHandle handle;

        ListenerEntry(Object target, MethodHandle handle) {
            this.target = target;
            this.handle = handle;
        }
    }
}
