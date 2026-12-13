package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.Supported;

/**
 * Steps back after each hit: releases forward and presses backward for stap.ticks ticks, to break the distance and
 * avoid the riposte, then restores the keys as they were.
 *
 * <p>shortcut: see {@link Taps#pulse} for the keys released during the pulse.
 */
@Supported(from = "1.8.9")
public final class STap extends AfterHit {
    private Setting<Integer> ticks;

    public STap() {
        super("Steps back after each hit (brief backward walk)", Capability.INPUT);
    }

    @Override
    protected void init() {
        ticks = setting(Setting.integer("stap.ticks", 2, 1, 10));
    }

    @Override
    void afterHit() {
        Taps.pulse(host(), scheduler(), Key.FORWARD, false, ticks.get().intValue());
        Taps.pulse(host(), scheduler(), Key.BACK, true, ticks.get().intValue());
    }
}
