package skidded.core.schedule;

import java.util.PriorityQueue;

/**
 * Planificateur par ticks, piloté par l'hôte : il appelle tick() une fois par tick du jeu, sur le fil principal. Sert aussi de
 * passerelle vers ce fil : runLater peut être appelé depuis n'importe quel fil (le réseau, par exemple), la tâche s'exécute
 * dans tick(). Une tâche demandée avec un délai d s'exécute au d-ième tick() suivant, au moins le prochain (0 vaut 1) ; une
 * tâche demandée pendant tick() ne s'exécute jamais dans ce même tick(). Une tâche qui lève une exception est annulée, l'erreur
 * est transmise au gestionnaire et les autres tâches continuent.
 */
public final class Scheduler {
    public interface Task {
        void cancel();

        boolean isCancelled();
    }

    public interface ErrorHandler {
        void onError(Throwable error);
    }

    private static final class Entry implements Task, Comparable<Entry> {
        final Runnable action;
        final int period;   // 0 : une seule fois
        long due;
        long order;
        volatile boolean cancelled;

        Entry(Runnable action, int period) {
            this.action = action;
            this.period = period;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public int compareTo(Entry o) {
            return due != o.due ? (due < o.due ? -1 : 1) : (order < o.order ? -1 : (order == o.order ? 0 : 1));
        }
    }

    private final Object lock = new Object();
    private final PriorityQueue<Entry> queue = new PriorityQueue<Entry>();
    private long now;
    private long nextOrder;
    private volatile ErrorHandler errors = new ErrorHandler() {
        @Override
        public void onError(Throwable error) {
            System.err.println("[skidded-core] erreur de tache");
            error.printStackTrace();
        }
    };

    public void setErrorHandler(ErrorHandler handler) {
        errors = handler;
    }

    public Task runLater(int delayTicks, Runnable action) {
        return schedule(new Entry(action, 0), Math.max(delayTicks, 1));
    }

    /** Première exécution après delayTicks, puis toutes les periodTicks (au moins 1). */
    public Task runEvery(int delayTicks, int periodTicks, Runnable action) {
        return schedule(new Entry(action, Math.max(periodTicks, 1)), Math.max(delayTicks, 1));
    }

    private Task schedule(Entry entry, int delay) {
        synchronized (lock) {
            entry.due = now + delay;
            entry.order = nextOrder++;
            queue.add(entry);
        }
        return entry;
    }

    public int pending() {
        synchronized (lock) {
            return queue.size();
        }
    }

    public void tick() {
        long current;
        synchronized (lock) {
            current = ++now;
        }
        while (true) {
            Entry entry;
            synchronized (lock) {
                entry = queue.peek();
                if (entry == null || entry.due > current) return;
                queue.poll();
            }
            if (entry.cancelled) continue;
            try {
                entry.action.run();
            } catch (RuntimeException e) {
                entry.cancelled = true;
                errors.onError(e);
                continue;
            }
            if (entry.period > 0 && !entry.cancelled) {
                synchronized (lock) {
                    entry.due = current + entry.period;
                    entry.order = nextOrder++;
                    queue.add(entry);
                }
            }
        }
    }
}
