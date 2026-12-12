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
 * Does not attack a target still stunned by a hit: if its hurt time (hurtTime, 10 ticks after a hit, 0 when it is ready)
 * exceeds hitselect.maxhurt, the attack is cancelled before it goes out. Avoids wasting clicks on a target protected by its
 * invulnerability window, and keeps the rhythm of the hits that cause knockback.
 *
 * <p>shortcut: the hurt time is that of the last tick seen; a target absent from the entity list (out of render range) is not filtered.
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
