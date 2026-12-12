package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.event.EventBus;
import skidded.core.module.AttackEvent;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * N'attaque pas une cible encore sonnée par un coup : si son temps de blessure (hurtTime, 10 ticks après un coup, 0 quand elle est prête)
 * dépasse hitselect.maxhurt, l'attaque est annulée avant de partir. Évite de gaspiller les clics sur une cible protégée par sa fenêtre
 * d'invulnérabilité, et garde le rythme des coups qui font reculer.
 *
 * <p>shortcut : le temps de blessure est celui du dernier tick vu ; une cible absente de la liste des entités (hors de portée du rendu) n'est pas filtrée.
 */
@Supported(from = "1.8.9")
public final class HitSelect extends Module {
    private Setting<Integer> maxHurt;

    public HitSelect() {
        super(Category.PVP, "Annule les attaques sur une cible dont le temps de blessure depasse hitselect.maxhurt", Capability.ATTACK, Capability.ENTITIES);
    }

    @Override
    protected void init() {
        maxHurt = setting(Setting.integer("hitselect.maxhurt", 0, 0, 10));
    }

    @Override
    protected void onEnable() {
        listen(AttackEvent.class, EventBus.HIGH, e -> {
            for (EntityView target : host().entities()) {
                if (target.id == e.entityId) {
                    if (target.hurtTime > maxHurt.get().intValue()) e.cancel();
                    return;
                }
            }
        });
    }
}
