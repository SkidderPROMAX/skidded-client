package skidded.core.cosmetics;

import java.util.List;
import skidded.core.json.Json;

/**
 * A config.json parameter: its path ("auras/ground_ring/intensity"), type, default, bounds and documentation.
 * A value is read through {@link Values} with this descriptor: an array access, with no text or boxing, hence no
 * allocation in a render loop. The descriptor is obtained once, at reload, through {@link Schema#find(String)}.
 */
public final class Param {
    public enum Kind { FLAG, INT, NUM, TEXT }

    public final int index;
    public final String path;
    public final String[] segments;
    public final Kind kind;
    /** Default of a FLAG (0 or 1), an INT or a NUM. */
    public final double def;
    public final double min;
    public final double max;
    /** Default of a TEXT. */
    public final String defText;
    /** The allowed values of a TEXT, or null: a free identifier ([a-z0-9_], 48 characters at most). */
    public final List<String> choices;
    /** True: a whole-module setting that a preset cannot redefine (key, reload, safety). */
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

    /** "false", "0.6", "\"F9\"": the default as written in the file. */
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

    /** "[0 ; 1]" for a number, "true ou false", "F1, F2, ..." for a text with choices. */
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
