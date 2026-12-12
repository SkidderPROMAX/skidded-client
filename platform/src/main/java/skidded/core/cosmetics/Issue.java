package skidded.core.cosmetics;

/** A problem found while reading a cosmetics module file: an error rejects the file, a warning lets it through. */
public final class Issue {
    public final boolean error;
    /** The location in the file: "auras/ground_ring/intensity", "presets/max", "cubes[12]", "" for the root. */
    public final String path;
    public final String message;

    public Issue(boolean error, String path, String message) {
        this.error = error;
        this.path = path;
        this.message = message;
    }

    @Override
    public String toString() {
        // a message starting with "= value" reads "path = value : ...", the others "path : ..."
        return (error ? "erreur " : "avertissement ") + (path.isEmpty() ? "" : path + (message.startsWith("= ") ? " " : " : ")) + message;
    }
}
