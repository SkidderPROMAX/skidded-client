package skidded.core.module;

import java.util.function.Predicate;

/**
 * The active hotbar slot: a module changes it for an action, then gives it back. If the player picked another slot in the meantime,
 * theirs is the one that counts and nothing is given back.
 */
public final class Hotbar {
    private int original = -1;
    private int forced = -1;

    /** The first hotbar slot whose item id passes the test, -1 if there is none. */
    public static int find(PlayerView me, Predicate<String> test) {
        for (int i = 0; i < 9; i++) {
            ItemView item = me.hotbar(i);
            if (!item.isEmpty() && test.test(item.id)) return i;
        }
        return -1;
    }

    /** Switches to the given slot while remembering the previous one; nothing to do if it is already active. */
    public void select(Host host, PlayerView me, int slot) {
        if (me.selectedSlot == slot) return;
        if (original >= 0 && me.selectedSlot != forced) original = -1;   // the player changed slot: the previous one is no longer theirs
        if (original < 0) original = me.selectedSlot;
        host.selectSlot(slot);
        forced = slot;
    }

    /** True while an original slot is remembered. */
    public boolean active() {
        return original >= 0;
    }

    /** Gives back the original slot, unless the player picked another; forgets in every case. */
    public void restore(Host host, PlayerView me) {
        if (original >= 0 && me.selectedSlot == forced) host.selectSlot(original);
        original = -1;
        forced = -1;
    }
}
