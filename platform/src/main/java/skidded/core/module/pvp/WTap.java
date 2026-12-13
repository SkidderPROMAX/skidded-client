package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.Supported;

/**
 * Restores sprint right after each hit. A hit landed while sprinting cuts the sprint; the next hit only knocks the target back further
 * if you sprint again. After each attack the module presses the sprint key for wtap.ticks ticks, which restarts the sprint
 * right away if moving forward.
 *
 * <p>shortcut: the sprint key is forced, not released then re-pressed on W as by hand; the server-side effect is the same
 * (sprint restarted before the next hit).
 */
@Supported(from = "1.8.9")
public final class WTap extends AfterHit {
    private Setting<Integer> ticks;

    public WTap() {
        super("Restarts the sprint after each hit (maximum knockback on the next hit)", Capability.INPUT);
    }

    @Override
    protected void init() {
        ticks = setting(Setting.integer("wtap.ticks", 2, 1, 10));
    }

    @Override
    void afterHit() {
        Taps.pulse(host(), scheduler(), Key.SPRINT, true, ticks.get().intValue());
    }
}
