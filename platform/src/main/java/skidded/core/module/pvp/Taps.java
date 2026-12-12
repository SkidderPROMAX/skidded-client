package skidded.core.module.pvp;

import skidded.core.module.Host;
import skidded.core.module.Key;
import skidded.core.schedule.Scheduler;

/** Les touches forcées un instant par WTap, STap, BlockHit et CritAura. */
final class Taps {
    private Taps() {
    }

    /**
     * Force la touche à value pendant ticks ticks, puis la remet comme elle était. Rien à faire si elle est déjà ainsi.
     * shortcut : si le joueur relâche la touche pendant l'impulsion, elle reste enfoncée jusqu'à sa prochaine pression.
     */
    static void pulse(final Host host, Scheduler scheduler, final Key key, boolean value, int ticks) {
        final boolean before = host.isDown(key);
        if (before == value) return;
        host.hold(key, value);
        scheduler.runLater(ticks, () -> host.hold(key, before));
    }
}
