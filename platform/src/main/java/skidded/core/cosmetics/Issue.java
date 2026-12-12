package skidded.core.cosmetics;

/** Un problème trouvé en lisant un fichier du module cosmétique : une erreur le refuse, un avertissement le laisse passer. */
public final class Issue {
    public final boolean error;
    /** L'emplacement dans le fichier : « auras/ground_ring/intensity », « presets/max », « cubes[12] », « » pour la racine. */
    public final String path;
    public final String message;

    public Issue(boolean error, String path, String message) {
        this.error = error;
        this.path = path;
        this.message = message;
    }

    @Override
    public String toString() {
        // un message qui commence par « = valeur » se lit « chemin = valeur : ... », les autres « chemin : ... »
        return (error ? "erreur " : "avertissement ") + (path.isEmpty() ? "" : path + (message.startsWith("= ") ? " " : " : ")) + message;
    }
}
