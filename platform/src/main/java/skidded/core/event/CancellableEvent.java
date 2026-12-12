package skidded.core.event;

/** Base of cancellable events: a listener calls cancel(), the emitter reads isCancelled() after post(). */
public abstract class CancellableEvent {
    private boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
