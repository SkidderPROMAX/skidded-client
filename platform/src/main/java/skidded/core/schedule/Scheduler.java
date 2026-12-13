package skidded.core.schedule;

import java.util.PriorityQueue;

/**
 * Tick-based scheduler, driven by the host: it calls tick() once per game tick, on the main thread. It also serves as a
 * gateway to that thread: runLater can be called from any thread (the network, for example), the task runs
 * in tick(). A task requested with a delay d runs on the d-th following tick(), at least the next one (0 counts as 1); a
 * task requested during tick() never runs in that same tick(). A task that throws an exception is canceled, the error
 * is passed to the handler and the other tasks continue.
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
        final int period;   // 0: only once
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
            System.err.println("[skidded-core] task error");
            error.printStackTrace();
        }
    };

    public void setErrorHandler(ErrorHandler handler) {
        errors = handler;
    }

    public Task runLater(int delayTicks, Runnable action) {
        return schedule(new Entry(action, 0), Math.max(delayTicks, 1));
    }

    /** First run after delayTicks, then every periodTicks (at least 1). */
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
            } catch (RuntimeException | LinkageError e) {   // a missing class in one task must not stop the game cycle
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
