package skidded.core.module.pvp;

import skidded.core.module.Host;
import skidded.core.module.Key;
import skidded.core.schedule.Scheduler;

/** Keys forced for an instant by WTap, STap, BlockHit and CritAura. */
final class Taps {
    private Taps() {
    }

    /**
     * Forces the key to value for ticks ticks, then restores it as it was. Nothing to do if it is already so.
     * shortcut: if the player releases the key during the pulse, it stays down until its next press.
     */
    static void pulse(final Host host, Scheduler scheduler, final Key key, boolean value, int ticks) {
        final boolean before = host.isDown(key);
        if (before == value) return;
        host.hold(key, value);
        scheduler.runLater(ticks, () -> host.hold(key, before));
    }
}
