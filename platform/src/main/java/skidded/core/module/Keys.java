package skidded.core.module;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The keys the client reads by name, common to all five versions: F1 to F12 and INSERT. They are keys that do not type anything
 * and that the game's text fields do not use (no letters, no shift, no delete, no cursor movement): a key bound to a module
 * therefore never fires while a message is being typed. The names are those of LWJGL 2 (1.8.9); GLFW (1.13 and
 * later) has the codes that {@link #glfw(String)} gives.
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

    /** The allowed names, in display order. */
    public static List<String> names() {
        return NAMES;
    }

    public static boolean valid(String name) {
        return name != null && NAMES.contains(name);
    }

    /** The key's GLFW code (F1 = 290 ... F12 = 301, INSERT = 260); IllegalArgumentException if the name is not allowed. */
    public static int glfw(String name) {
        if (!valid(name)) throw new IllegalArgumentException("unknown key: " + name + " (allowed: " + NAMES + ")");
        return name.equals("INSERT") ? 260 : 289 + Integer.parseInt(name.substring(1));
    }
}
