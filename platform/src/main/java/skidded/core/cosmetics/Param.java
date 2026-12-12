package skidded.core.cosmetics;

import java.util.List;
import skidded.core.json.Json;

/**
 * Un paramètre de config.json : son chemin (« auras/ground_ring/intensity »), son type, son défaut, ses bornes et sa documentation.
 * La lecture d'une valeur passe par {@link Values} avec ce descripteur : un accès par tableau, sans texte ni boîte, donc sans
 * allocation dans une boucle de rendu. On obtient le descripteur une fois, au rechargement, par {@link Schema#find(String)}.
 */
public final class Param {
    public enum Kind { FLAG, INT, NUM, TEXT }

    public final int index;
    public final String path;
    public final String[] segments;
    public final Kind kind;
    /** Défaut d'un FLAG (0 ou 1), d'un INT ou d'un NUM. */
    public final double def;
    public final double min;
    public final double max;
    /** Défaut d'un TEXT. */
    public final String defText;
    /** Les valeurs permises d'un TEXT, ou null : un identifiant libre ([a-z0-9_], 48 caractères au plus). */
    public final List<String> choices;
    /** Vrai : réglage de l'ensemble, qu'un preset ne peut pas redéfinir (touche, rechargement, sécurité). */
    public final boolean global;
    public final String doc;

    Param(int index, String path, Kind kind, double def, double min, double max, String defText, List<String> choices, boolean global, String doc) {
        this.index = index;
        this.path = path;
        this.segments = path.split("/");
        this.kind = kind;
        this.def = def;
        this.min = min;
        this.max = max;
        this.defText = defText;
        this.choices = choices;
        this.global = global;
        this.doc = doc;
    }

    /** « false », « 0.6 », « "F9" » : le défaut tel qu'on l'écrit dans le fichier. */
    public String defaultText() {
        switch (kind) {
            case FLAG:
                return def != 0 ? "true" : "false";
            case TEXT:
                return Json.write(defText, false);
            default:
                return number(def);
        }
    }

    /** « [0 ; 1] » pour un nombre, « true ou false », « F1, F2, … » pour un texte à choix. */
    public String expected() {
        switch (kind) {
            case FLAG:
                return "true ou false";
            case TEXT:
                return choices == null ? "un identifiant [a-z0-9_] de 48 caracteres au plus" : "l'une de " + choices;
            case INT:
                return "un entier dans [" + number(min) + " ; " + number(max) + "]";
            default:
                return "un nombre dans [" + number(min) + " ; " + number(max) + "]";
        }
    }

    static String number(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    @Override
    public String toString() {
        return path;
    }
}
