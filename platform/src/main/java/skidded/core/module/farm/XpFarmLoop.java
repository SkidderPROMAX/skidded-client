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
 * La boucle d'une ferme à expérience où le joueur reste en place : toutes les xpfarmloop.delay ticks (12 : le rythme d'une épée en 1.9+),
 * le module attaque le monstre vivant le plus proche à moins de xpfarmloop.range blocs. Il s'arrête seul, avec un message, quand la vie du
 * joueur tombe à xpfarmloop.minhealth ou en dessous (6, trois coeurs) ou après xpfarmloop.minutes minutes (30) : un joueur qui tourne sans
 * surveillance ne doit pas mourir ni rester branché indéfiniment.
 *
 * <p>shortcut : seuls les monstres sont attaqués (ni joueurs ni animaux) ; le module n'oriente pas le joueur, ne se soigne pas et ne ramasse
 * rien ; la durée est comptée en ticks du module actif, pas en temps réel (un jeu qui rame dure plus longtemps).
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
