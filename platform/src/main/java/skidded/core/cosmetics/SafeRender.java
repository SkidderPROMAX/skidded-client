package skidded.core.cosmetics;

/**
 * Wraps each of the module's render hooks: GL section isolated by the {@link RenderBridge}, and a cosmetic exception never escapes,
 * it is counted. Beyond maxErrors rendering shuts off ({@link #tripped()}) until the next {@link #reset(int)} (the config
 * reload): a visual defect never crashes the client and does not repeat on every frame.
 */
public final class SafeRender {
    /** A render hook: to be reused from one frame to the next so as to allocate nothing. */
    public interface Hook {
        void run();
    }

    private final RenderBridge bridge;
    private int maxErrors;
    private int errors;
    private boolean tripped;
    private String lastError = "";

    public SafeRender(RenderBridge bridge, int maxErrors) {
        this.bridge = bridge;
        this.maxErrors = maxErrors;
    }

    /** Runs the hook in an isolated section; false if rendering is shut off (the hook then did not run). */
    public boolean run(String where, Hook hook) {
        if (tripped) return false;
        boolean begun = false;
        try {
            bridge.begin();
            begun = true;
            hook.run();
        } catch (RuntimeException | LinkageError e) {
            fault(where, e);
        } finally {
            if (begun) {
                try {
                    bridge.end();
                } catch (RuntimeException | LinkageError e) {
                    fault(where + "/end", e);
                }
            }
        }
        return !tripped;
    }

    private void fault(String where, Throwable e) {
        errors++;
        lastError = where + " : " + e;
        if (errors >= maxErrors) tripped = true;
    }

    public boolean tripped() {
        return tripped;
    }

    public int errors() {
        return errors;
    }

    public String lastError() {
        return lastError;
    }

    /** Resets the count to zero and turns rendering back on, with a new limit. */
    public void reset(int maxErrors) {
        this.maxErrors = maxErrors;
        errors = 0;
        tripped = false;
        lastError = "";
    }
}
