package skidded.core.event;

/** Base des événements annulables : un écouteur appelle cancel(), l'émetteur lit isCancelled() après post(). */
public abstract class CancellableEvent {
    private boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
