package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * Clicks in place of the player while the attack button is held: autoclicker.cps clicks per second, with a jitter of
 * autoclicker.jitter (percentage of the interval, drawn at random on each click) so that intervals are not regular.
 * By default the module only clicks when the crosshair is on an entity.
 *
 * <p>shortcut: at most one click per tick (20 per second). Since 1.9 the attack cooldown makes hits beyond 4 per second almost
 * useless: the module remains usable, but its value is that of 1.8 combat.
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
            next = clock + 1;   // at rest: the first click follows the press, then a full interval
            return;
        }
        if (clock < next) return;
        host().click(Key.ATTACK);
        double spread = jitter.get().intValue() / 100.0;
        next += Math.max(1.0, 20.0 / cps.get().intValue() * (1 + spread * (random().nextDouble() * 2 - 1)));   // the fractional phase is kept: the average rate is cps
    }
}
