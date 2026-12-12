package skidded.core.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Les touches que le client lit par leur nom, communes aux cinq versions : F1 à F12 et INSERT. Ce sont des touches qui ne s'écrivent pas
 * et que les champs de texte du jeu n'utilisent pas (ni lettres, ni majuscule, ni suppression, ni déplacement du curseur) : une touche
 * liée à un module ne se déclenche donc jamais pendant qu'on tape un message. Les noms sont ceux de LWJGL 2 (1.8.9) ; GLFW (1.13 et
 * après) a les codes que {@link #glfw(String)} donne.
 */
public final class Keys {
    private static final List<String> NAMES;

    static {
        List<String> names = new ArrayList<String>();
        for (int i = 1; i <= 12; i++) names.add("F" + i);
        names.add("INSERT");
        NAMES = Collections.unmodifiableList(names);
    }

    private Keys() {
    }

    /** Les noms permis, dans l'ordre d'affichage. */
    public static List<String> names() {
        return NAMES;
    }

    public static boolean valid(String name) {
        return name != null && NAMES.contains(name);
    }

    /** Le code GLFW de la touche (F1 = 290 … F12 = 301, INSERT = 260) ; IllegalArgumentException si le nom n'est pas permis. */
    public static int glfw(String name) {
        if (!valid(name)) throw new IllegalArgumentException("touche inconnue : " + name + " (permises : " + NAMES + ")");
        return name.equals("INSERT") ? 260 : 289 + Integer.parseInt(name.substring(1));
    }
}
