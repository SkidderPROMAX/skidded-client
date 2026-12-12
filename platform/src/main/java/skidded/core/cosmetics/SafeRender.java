package skidded.core.cosmetics;

/**
 * Encadre chaque crochet de rendu du module : section GL isolée par le {@link RenderBridge}, et une exception cosmétique ne sort jamais,
 * elle est comptée. Au-delà de maxErrors le rendu se coupe ({@link #tripped()}) jusqu'au prochain {@link #reset(int)} (le rechargement
 * de la config) : un défaut visuel ne plante jamais le client et ne se répète pas à chaque image.
 */
public final class SafeRender {
    /** Un crochet de rendu : à réutiliser d'une image à l'autre pour ne rien allouer. */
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

    /** Joue le crochet dans une section isolée ; faux si le rendu est coupé (le crochet n'a alors pas tourné). */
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

    /** Remet le compte à zéro et rallume le rendu, avec une nouvelle limite. */
    public void reset(int maxErrors) {
        this.maxErrors = maxErrors;
        errors = 0;
        tripped = false;
        lastError = "";
    }
}
