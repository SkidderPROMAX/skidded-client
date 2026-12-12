package skidded.core.module.pvp;

import skidded.core.event.EventBus;
import skidded.core.module.AttackEvent;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;

/** Base de WTap, STap et BlockHit : réagit à chaque attaque du joueur qui n'a pas été annulée (écoute en dernier, après HitSelect). */
abstract class AfterHit extends Module {
    AfterHit(String description, Capability... requires) {
        super(Category.PVP, description, requires);
    }

    @Override
    protected void onEnable() {
        listen(AttackEvent.class, EventBus.LOWEST, e -> {
            if (!e.isCancelled()) afterHit();
        });
    }

    /** L'attaque part : agir sur les touches. */
    abstract void afterHit();
}
