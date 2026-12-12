package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * Clique à la place du joueur tant que le bouton d'attaque est maintenu : autoclicker.cps clics par seconde, avec une gigue de
 * autoclicker.jitter (pourcentage de l'intervalle, tirée au hasard à chaque clic) pour que les intervalles ne soient pas réguliers.
 * Par défaut le module ne clique que lorsque le réticule est sur une entité.
 *
 * <p>shortcut : un clic par tick au plus (20 par seconde). Depuis 1.9 la jauge d'attaque rend les coups au-delà de 4 par seconde presque
 * inutiles : le module reste utilisable, mais son intérêt est celui du combat de 1.8.
 */
@Supported(from = "1.8.9")
public final class AutoClicker extends Module {
    private Setting<Integer> cps;
    private Setting<Integer> jitter;
    private Setting<Boolean> onlyEntity;
    private double clock;
    private double next;

    public AutoClicker() {
        super(Category.PVP, "Clique a autoclicker.cps clics par seconde tant que l'attaque est maintenue", Capability.INPUT, Capability.ENTITIES, Capability.PLAYER);
    }

    @Override
    protected void init() {
        cps = setting(Setting.integer("autoclicker.cps", 10, 1, 20));
        jitter = setting(Setting.integer("autoclicker.jitter", 20, 0, 80));
        onlyEntity = setting(Setting.bool("autoclicker.onlyentity", true));
    }

    @Override
    protected void onEnable() {
        clock = 0;
        next = 1;
    }

    @Override
    protected void tick() {
        clock++;
        if (!host().isDown(Key.ATTACK) || (onlyEntity.get().booleanValue() && host().crosshairEntity() == null)) {
            next = clock + 1;   // au repos : le premier clic suit l'appui, puis un intervalle plein
            return;
        }
        if (clock < next) return;
        host().click(Key.ATTACK);
        double spread = jitter.get().intValue() / 100.0;
        next += Math.max(1.0, 20.0 / cps.get().intValue() * (1 + spread * (random().nextDouble() * 2 - 1)));   // la phase fractionnaire se garde : le débit moyen est cps
    }
}
