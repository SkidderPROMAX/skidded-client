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
 * Reels in the line when the bobber dips: the module tracks the height of the nearest bobber (within 40 blocks) and, if it drops by
 * more than autofish.threshold block in one tick, clicks once (the use key reels in the rod). With autofish.cast, it then
 * casts again, autofish.delay ticks later, as long as the rod is in hand.
 *
 * <p>shortcut: the height is measured from the bobber's successive positions (the velocity the host gives is not reliable for a
 * remote entity); the first 40 ticks of a bobber are ignored, because it falls in flight before reaching the water. Another
 * player's bobber closer than one's own fools it: bobber ownership is not read.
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
        super(Category.FARM, "Reels in the line when the bobber dips, then casts again", Capability.PLAYER, Capability.ENTITIES, Capability.INPUT);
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
        boolean bite = seen > SETTLE_TICKS && lastY - bobber.pos.y > threshold.get().doubleValue();   // false while lastY is NaN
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
