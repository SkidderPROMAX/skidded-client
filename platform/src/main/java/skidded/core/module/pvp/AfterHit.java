package skidded.core.module.pvp;

import skidded.core.event.EventBus;
import skidded.core.module.AttackEvent;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;

/** Base of WTap, STap and BlockHit: reacts to each player attack that was not cancelled (listens last, after HitSelect). */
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

    /** The attack goes out: act on the keys. */
    abstract void afterHit();
}
