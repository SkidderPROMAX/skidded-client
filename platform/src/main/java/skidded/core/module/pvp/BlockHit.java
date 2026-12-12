package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Pare juste après chaque coup, épée en main : après l'attaque le module appuie blockhit.ticks ticks sur le clic droit, ce qui lève la
 * garde de l'épée (1.8.9) et réduit les dégâts reçus pendant la riposte, puis relâche. Uniquement en 1.8.9 : dès 1.9 l'épée ne pare plus
 * (c'est le bouclier).
 *
 * <p>shortcut : « épée en main » se lit à l'identifiant de l'objet (il contient « sword ») ; voir {@link Taps#pulse} pour le clic droit
 * relâché pendant l'impulsion.
 */
@Supported(from = "1.8.9", to = "1.8.9")
public final class BlockHit extends AfterHit {
    private Setting<Integer> ticks;

    public BlockHit() {
        super("Pare apres chaque coup, epee en main (1.8.9)", Capability.INPUT, Capability.PLAYER);
    }

    @Override
    protected void init() {
        ticks = setting(Setting.integer("blockhit.ticks", 3, 1, 10));
    }

    @Override
    void afterHit() {
        PlayerView me = host().player();
        if (me != null && me.held().id.contains("sword")) Taps.pulse(host(), scheduler(), Key.USE, true, ticks.get().intValue());
    }
}
