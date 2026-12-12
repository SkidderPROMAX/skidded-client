package skidded.core.module.farm;

import java.util.List;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Relève la ligne quand le flotteur plonge : le module suit la hauteur du flotteur le plus proche (à moins de 40 blocs) et, si elle baisse de
 * plus de autofish.threshold bloc en un tick, clique une fois (la touche d'utilisation relève la canne). Avec autofish.cast, il relance
 * ensuite, autofish.delay ticks plus tard, tant que la canne est en main.
 *
 * <p>shortcut : la hauteur est mesurée par les positions successives du flotteur (la vitesse que donne l'hôte n'est pas fiable pour une
 * entité distante) ; les 40 premiers ticks d'un flotteur sont ignorés, car il tombe en vol avant d'atteindre l'eau. Le flotteur d'un autre
 * joueur plus proche que le sien le trompe : l'appartenance du flotteur n'est pas lue.
 */
@Supported(from = "1.8.9")
public final class AutoFish extends Module {
    private static final int SETTLE_TICKS = 40;
    private static final double REACH_SQUARED = 40.0 * 40.0;
    private Setting<Double> threshold;
    private Setting<Integer> delay;
    private Setting<Boolean> cast;
    private double lastY = Double.NaN;
    private int seen;
    private int cooldown;

    public AutoFish() {
        super(Category.FARM, "Releve la ligne quand le flotteur plonge, puis relance", Capability.PLAYER, Capability.ENTITIES, Capability.INPUT);
    }

    @Override
    protected void init() {
        threshold = setting(Setting.decimal("autofish.threshold", 0.15, 0.05, 1.0));
        delay = setting(Setting.integer("autofish.delay", 20, 5, 100));
        cast = setting(Setting.bool("autofish.cast", true));
    }

    @Override
    protected void onEnable() {
        lastY = Double.NaN;
        seen = 0;
        cooldown = 0;
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null) return;
        if (cooldown > 0) cooldown--;
        EntityView bobber = nearestBobber(me);
        if (bobber == null) {
            lastY = Double.NaN;
            seen = 0;
            if (cast.get().booleanValue() && cooldown == 0 && me.held().id.equals("fishing_rod")) {
                host().click(Key.USE);
                cooldown = delay.get().intValue();
            }
            return;
        }
        seen++;
        boolean bite = seen > SETTLE_TICKS && lastY - bobber.pos.y > threshold.get().doubleValue();   // faux tant que lastY est NaN
        lastY = bobber.pos.y;
        if (bite && cooldown == 0) {
            host().click(Key.USE);
            cooldown = delay.get().intValue();
            lastY = Double.NaN;
        }
    }

    private EntityView nearestBobber(PlayerView me) {
        List<EntityView> all = host().entities();
        EntityView best = null;
        double bestDistance = REACH_SQUARED;
        for (EntityView e : all) {
            double d = e.pos.subtract(me.pos).lengthSquared();
            if (e.kind == EntityKind.FISHING_BOBBER && d <= bestDistance) {
                best = e;
                bestDistance = d;
            }
        }
        return best;
    }
}
