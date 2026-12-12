package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * The loop of an experience farm where the player stays in place: every xpfarmloop.delay ticks (12: the pace of a sword in 1.9+),
 * the module attacks the nearest living monster within xpfarmloop.range blocks. It stops by itself, with a message, when the player's
 * health drops to xpfarmloop.minhealth or below (6, three hearts) or after xpfarmloop.minutes minutes (30): a player running
 * unattended must not die nor stay plugged in indefinitely.
 *
 * <p>shortcut: only monsters are attacked (no players or animals); the module does not orient the player, does not heal and does not pick up
 * anything; the duration is counted in ticks of the active module, not real time (a laggy game lasts longer).
 */
@Supported(from = "1.8.9")
public final class XpFarmLoop extends Module {
    private static final int TICKS_PER_MINUTE = 1200;
    private Setting<Double> range;
    private Setting<Integer> delay;
    private Setting<Double> minHealth;
    private Setting<Integer> minutes;
    private int wait;
    private int elapsed;

    public XpFarmLoop() {
        super(Category.FARM, "Attaque les monstres a portee en boucle, s'arrete si la vie est basse", Capability.PLAYER, Capability.ENTITIES, Capability.ATTACK, Capability.PRINT);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("xpfarmloop.range", 3.0, 1.0, 6.0));
        delay = setting(Setting.integer("xpfarmloop.delay", 12, 1, 40));
        minHealth = setting(Setting.decimal("xpfarmloop.minhealth", 6.0, 1.0, 20.0));
        minutes = setting(Setting.integer("xpfarmloop.minutes", 30, 1, 600));
    }

    @Override
    protected void onEnable() {
        wait = 0;
        elapsed = 0;
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null) return;
        elapsed++;
        if (me.health <= minHealth.get().doubleValue()) {
            stop("vie basse");
            return;
        }
        if (elapsed >= minutes.get().intValue() * TICKS_PER_MINUTE) {
            stop("duree maximale");
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        EntityView target = nearestMonster(me);
        if (target == null) return;
        host().attack(target.id);
        wait = delay.get().intValue() - 1;
    }

    private void stop(String why) {
        print("XpFarmLoop : arret (" + why + ")");
        manager().disable(name());
    }

    private EntityView nearestMonster(PlayerView me) {
        double reach = range.get().doubleValue();
        EntityView best = null;
        double bestDistance = reach * reach;
        for (EntityView e : host().entities()) {
            double d = e.center().subtract(me.eye()).lengthSquared();
            if (e.kind == EntityKind.MONSTER && e.health > 0 && d <= bestDistance) {
                best = e;
                bestDistance = d;
            }
        }
        return best;
    }
}
