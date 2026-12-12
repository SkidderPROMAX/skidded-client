package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.Supported;

/**
 * Remet le sprint juste après chaque coup. Un coup donné en sprintant coupe le sprint ; le coup suivant ne fait reculer davantage la cible
 * que si on sprinte de nouveau. Après chaque attaque le module appuie wtap.ticks ticks sur la touche de sprint, ce qui relance le sprint
 * tout de suite si on avance.
 *
 * <p>shortcut : la touche de sprint est forcée, pas relâchée puis ré-appuyée sur W comme à la main ; l'effet côté serveur est le même
 * (sprint relancé avant le coup suivant).
 */
@Supported(from = "1.8.9")
public final class WTap extends AfterHit {
    private Setting<Integer> ticks;

    public WTap() {
        super("Relance le sprint apres chaque coup (recul maximal au coup suivant)", Capability.INPUT);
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
