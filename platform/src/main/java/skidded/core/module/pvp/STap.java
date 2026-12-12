package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.Supported;

/**
 * Recule d'un pas après chaque coup : lâche la marche avant et appuie sur la marche arrière stap.ticks ticks, pour casser la distance et
 * éviter la riposte, puis remet les touches comme elles étaient.
 *
 * <p>shortcut : voir {@link Taps#pulse} pour les touches relâchées pendant l'impulsion.
 */
@Supported(from = "1.8.9")
public final class STap extends AfterHit {
    private Setting<Integer> ticks;

    public STap() {
        super("Recule d'un pas apres chaque coup (marche arriere breve)", Capability.INPUT);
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
