package skidded.core.event;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Bus d'événements. Un écouteur s'abonne à une classe d'événement exacte (pas à ses supertypes) ; les écouteurs d'une même
 * classe sont appelés par priorité décroissante, puis dans l'ordre d'abonnement. Aucune réflexion à l'émission : une
 * recherche par classe, puis un parcours de tableau. S'abonner ou se désabonner pendant une émission est permis et ne
 * touche l'émission en cours qu'à partir de la suivante. Une exception d'écouteur est transmise au gestionnaire d'erreurs et
 * n'empêche pas les écouteurs suivants.
 *
 * <p>shortcut : pas d'abonnement par supertype, à ajouter le jour où un module écoute une interface commune.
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

    /** Poignée de désabonnement, sans effet la seconde fois. */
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
            System.err.println("[skidded-core] erreur d'ecouteur sur " + event.getClass().getName());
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
        while (at > 0 && old[at - 1].priority < priority) at--;   // après les écouteurs de priorité >= : l'ordre d'abonnement départage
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

    /** Appelle les écouteurs de la classe exacte de l'événement, puis le rend (pour lire isCancelled() ou le résultat). */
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

    // Le type est garanti par subscribe(Class<E>, Listener<? super E>) : post() ne livre un événement qu'aux écouteurs de sa classe.
    @SuppressWarnings("unchecked")
    private static Listener<Object> erase(Listener<?> listener) {
        return (Listener<Object>) listener;
    }
}
