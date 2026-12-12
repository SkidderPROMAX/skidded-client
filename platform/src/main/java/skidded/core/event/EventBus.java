package skidded.core.event;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Event bus. A listener subscribes to an exact event class (not to its supertypes); the listeners of a same
 * class are called by decreasing priority, then in subscription order. No reflection on emission: a
 * lookup by class, then an array walk. Subscribing or unsubscribing during an emission is allowed and only
 * affects the current emission from the next one on. A listener exception is passed to the error handler and
 * does not stop the following listeners.
 *
 * <p>shortcut: no subscription by supertype, to be added the day a module listens to a common interface.
 */
public final class EventBus {
    public static final int HIGHEST = 200;
    public static final int HIGH = 100;
    public static final int NORMAL = 0;
    public static final int LOW = -100;
    public static final int LOWEST = -200;

    public interface Listener<E> {
        void on(E event);
    }

    /** Unsubscribe handle, with no effect the second time. */
    public interface Subscription {
        void cancel();
    }

    public interface ErrorHandler {
        void onError(Object event, Throwable error);
    }

    private static final class Entry {
        final int priority;
        final long order;
        final Listener<Object> listener;

        Entry(int priority, long order, Listener<Object> listener) {
            this.priority = priority;
            this.order = order;
            this.listener = listener;
        }
    }

    private static final Entry[] NONE = new Entry[0];

    private final ConcurrentHashMap<Class<?>, Entry[]> byType = new ConcurrentHashMap<Class<?>, Entry[]>();
    private long nextOrder;
    private volatile ErrorHandler errors = new ErrorHandler() {
        @Override
        public void onError(Object event, Throwable error) {
            System.err.println("[skidded-core] listener error on " + event.getClass().getName());
            error.printStackTrace();
        }
    };

    public void setErrorHandler(ErrorHandler handler) {
        errors = handler;
    }

    public <E> Subscription subscribe(Class<E> type, Listener<? super E> listener) {
        return subscribe(type, NORMAL, listener);
    }

    public synchronized <E> Subscription subscribe(final Class<E> type, int priority, Listener<? super E> listener) {
        final Entry entry = new Entry(priority, nextOrder++, erase(listener));
        Entry[] old = byType.get(type);
        if (old == null) old = NONE;
        int at = old.length;
        while (at > 0 && old[at - 1].priority < priority) at--;   // after the listeners of priority >=: subscription order breaks ties
        Entry[] updated = new Entry[old.length + 1];
        System.arraycopy(old, 0, updated, 0, at);
        updated[at] = entry;
        System.arraycopy(old, at, updated, at + 1, old.length - at);
        byType.put(type, updated);
        return new Subscription() {
            @Override
            public void cancel() {
                remove(type, entry);
            }
        };
    }

    private synchronized void remove(Class<?> type, Entry entry) {
        Entry[] old = byType.get(type);
        if (old == null) return;
        int index = -1;
        for (int i = 0; i < old.length; i++) {
            if (old[i] == entry) index = i;
        }
        if (index < 0) return;
        Entry[] updated = new Entry[old.length - 1];
        System.arraycopy(old, 0, updated, 0, index);
        System.arraycopy(old, index + 1, updated, index, old.length - index - 1);
        byType.put(type, updated);
    }

    /** Calls the listeners of the event's exact class, then returns it (to read isCancelled() or the result). */
    public <E> E post(E event) {
        Entry[] entries = byType.get(event.getClass());
        if (entries != null) {
            for (Entry entry : entries) {
                try {
                    entry.listener.on(event);
                } catch (RuntimeException e) {
                    errors.onError(event, e);
                }
            }
        }
        return event;
    }

    // The type is guaranteed by subscribe(Class<E>, Listener<? super E>): post() only delivers an event to the listeners of its class.
    @SuppressWarnings("unchecked")
    private static Listener<Object> erase(Listener<?> listener) {
        return (Listener<Object>) listener;
    }
}
