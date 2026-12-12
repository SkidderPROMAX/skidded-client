package skidded.core.module.farm;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Hotbar;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;

/**
 * The base of AutoBreed and AutoShear: the nearest suitable animal (wants), in range, gets a right-click with the suitable item
 * (holds), taken from the hotbar then given back when there are no more animals. Once handled, an animal is not touched again before the
 * cooldown: an animal that refuses the item is not retried every tick.
 *
 * <p>Settings, prefixed by the module name: range (3 blocks, the game's interaction reach), delay (ticks between two animals), cooldown
 * (ticks before touching the same animal again).
 */
abstract class UseOnAnimals extends Module {
    private static final int IDLE_TICKS = 5;
    private static final int FORGET_ABOVE = 512;
    private final int defaultDelay;
    private final int defaultCooldown;
    private Setting<Double> range;
    private Setting<Integer> delay;
    private Setting<Integer> cooldown;
    private final Hotbar hotbar = new Hotbar();
    private final Map<Integer, Integer> used = new HashMap<Integer, Integer>();
    private int clock;
    private int wait;
    private int idle;

    UseOnAnimals(String description, int defaultDelay, int defaultCooldown, Capability... requires) {
        super(Category.FARM, description, requires);
        this.defaultDelay = defaultDelay;
        this.defaultCooldown = defaultCooldown;
    }

    /** The animal is to be handled. */
    abstract boolean wants(EntityView animal);

    /** The item with this id is the one to hold in hand. */
    abstract boolean holds(String itemId);

    /** The module's own settings, declared after the three common ones. */
    void moreSettings(String prefix) {
    }

    @Override
    protected final void init() {
        String prefix = name().toLowerCase(Locale.ROOT) + ".";
        range = setting(Setting.decimal(prefix + "range", 3.0, 1.0, 4.5));
        delay = setting(Setting.integer(prefix + "delay", defaultDelay, 1, 100));
        cooldown = setting(Setting.integer(prefix + "cooldown", defaultCooldown, 1, 6000));
        moreSettings(prefix);
    }

    @Override
    protected final void onEnable() {
        used.clear();
        clock = 0;
        wait = 0;
        idle = 0;
    }

    @Override
    protected final void onDisable() {
        PlayerView me = host().player();
        if (me != null) hotbar.restore(host(), me);
    }

    @Override
    protected final void tick() {
        clock++;
        PlayerView me = host().player();
        if (me == null) return;
        if (wait > 0) {
            wait--;
            return;
        }
        EntityView target = nearest(me);
        if (target == null) {
            if (hotbar.active() && ++idle >= IDLE_TICKS) {
                hotbar.restore(host(), me);
                idle = 0;
            }
            return;
        }
        idle = 0;
        int slot = holds(me.held().id) ? me.selectedSlot : Hotbar.find(me, id -> holds(id));
        if (slot < 0) return;
        if (slot != me.selectedSlot) {
            hotbar.select(host(), me, slot);
            return;
        }
        host().useEntity(target.id);
        if (used.size() > FORGET_ABOVE) used.clear();
        used.put(target.id, clock);
        wait = delay.get().intValue() - 1;
    }

    private EntityView nearest(PlayerView me) {
        double reach = range.get().doubleValue();
        EntityView best = null;
        double bestDistance = reach * reach;
        for (EntityView e : host().entities()) {
            double d = e.center().subtract(me.eye()).lengthSquared();
            Integer last = used.get(e.id);
            if (d > bestDistance || !wants(e) || (last != null && clock - last.intValue() < cooldown.get().intValue())) continue;
            best = e;
            bestDistance = d;
        }
        return best;
    }
}
