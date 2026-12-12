package skidded.core.module;

/**
 * Detects that the game was really left: the game has not been "in a world" for {@link #LEFT_AFTER} ticks in a row. A
 * dimension or server change cuts the game for a moment without the world changing; this delay stops a module from forgetting
 * its state (seed, throws, timer) over a cut of a few ticks.
 */
public final class WorldWatch {
    public static final int LEFT_AFTER = 60;
    private int outside;

    /** To call every tick; true only once per absence, on the tick where it reaches LEFT_AFTER. */
    public boolean left(boolean inWorld) {
        if (inWorld) {
            outside = 0;
            return false;
        }
        return outside < LEFT_AFTER && ++outside == LEFT_AFTER;
    }
}
