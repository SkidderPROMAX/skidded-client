package skidded.core;

/**
 * Identifiant « espace:chemin » (minecraft:diamond_ore). Valeur immuable, sans registre : valable aussi sous 1.8.9,
 * qui n'a pas de registres de données. Mêmes jeux de caractères que Minecraft : espace [a-z0-9_.-], chemin [a-z0-9_.-/].
 */
public final class Identifier implements Comparable<Identifier> {
    public static final String DEFAULT_NAMESPACE = "minecraft";

    private final String namespace;
    private final String path;

    private Identifier(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    public static Identifier of(String namespace, String path) {
        if (!validNamespace(namespace)) throw new IllegalArgumentException("espace invalide : " + namespace);
        if (!validPath(path)) throw new IllegalArgumentException("chemin invalide : " + path);
        return new Identifier(namespace, path);
    }

    /** « espace:chemin », ou « chemin » seul qui prend l'espace minecraft. */
    public static Identifier parse(String id) {
        Identifier parsed = tryParse(id);
        if (parsed == null) throw new IllegalArgumentException("identifiant invalide : " + id);
        return parsed;
    }

    /** Comme {@link #parse}, mais renvoie null au lieu de lever une exception. */
    public static Identifier tryParse(String id) {
        if (id == null) return null;
        int colon = id.indexOf(':');
        String ns = colon < 0 ? DEFAULT_NAMESPACE : id.substring(0, colon);
        String path = colon < 0 ? id : id.substring(colon + 1);
        return validNamespace(ns) && validPath(path) ? new Identifier(ns, path) : null;
    }

    public String getNamespace() {
        return namespace;
    }

    public String getPath() {
        return path;
    }

    private static boolean validNamespace(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-')) return false;
        }
        return true;
    }

    private static boolean validPath(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-' || c == '/')) return false;
        }
        return true;
    }

    @Override
    public int compareTo(Identifier other) {
        int byNamespace = namespace.compareTo(other.namespace);
        return byNamespace != 0 ? byNamespace : path.compareTo(other.path);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Identifier)) return false;
        Identifier other = (Identifier) o;
        return namespace.equals(other.namespace) && path.equals(other.path);
    }

    @Override
    public int hashCode() {
        return 31 * namespace.hashCode() + path.hashCode();
    }

    @Override
    public String toString() {
        return namespace + ':' + path;
    }
}
