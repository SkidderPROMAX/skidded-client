package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Hotbar;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Eats when hunger drops to autoeat.hunger (out of 20) or less: takes the best food from the autoeat.foods list out of the hotbar
 * (the first one in the list that is there), holds right-click until hunger exceeds the threshold (at most 40 ticks in a row),
 * releases, and gives back the original slot.
 *
 * <p>shortcut: the list is comma-separated ids (1.8.9 and 1.13 names: "cooked_fish", "cooked_cod",
 * "cooked_salmon"), with no golden apples or food with unwanted effects; only the hotbar is read; the module looks at neither combat nor
 * open screens.
 */
@Supported(from = "1.8.9")
public final class AutoEat extends Module {
    static final String FOODS = "golden_carrot,cooked_beef,cooked_porkchop,cooked_mutton,cooked_salmon,cooked_cod,cooked_fish,cooked_chicken,"
            + "cooked_rabbit,baked_potato,bread,pumpkin_pie,mushroom_stew,rabbit_stew,beetroot_soup,carrot,apple,melon_slice,melon,sweet_berries,"
            + "dried_kelp,cookie";
    private static final int EAT_TICKS = 40;
    private Setting<Integer> hunger;
    private Setting<String> foods;
    private final Hotbar hotbar = new Hotbar();
    private boolean eating;
    private int ticks;

    public AutoEat() {
        super(Category.FARM, "Mange la nourriture de la barre quand la faim est basse", Capability.PLAYER, Capability.INPUT, Capability.SLOT);
    }

    @Override
    protected void init() {
        hunger = setting(Setting.integer("autoeat.hunger", 14, 1, 19));
        foods = setting(Setting.string("autoeat.foods", FOODS));
    }

    @Override
    protected void onEnable() {
        eating = false;
        ticks = 0;
    }

    @Override
    protected void onDisable() {
        stop();
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null) {
            stop();   // releases right-click if it was forced: hold(USE) is game state that outlives the player
            return;
        }
        if (!eating) {
            if (me.food > hunger.get().intValue()) return;
            int slot = bestFood(me);
            if (slot < 0) return;
            if (slot != me.selectedSlot) {
                hotbar.select(host(), me, slot);
                return;
            }
            host().hold(Key.USE, true);
            eating = true;
            ticks = 0;
            return;
        }
        ticks++;
        if (me.food > hunger.get().intValue() || ticks > EAT_TICKS || !isFood(me.held().id)) stop();
    }

    private void stop() {
        if (eating) host().hold(Key.USE, false);
        eating = false;
        PlayerView me = host().player();
        if (me != null) hotbar.restore(host(), me);
    }

    private int bestFood(PlayerView me) {
        for (String food : foods.get().split(",")) {
            String wanted = food.trim();
            int slot = Hotbar.find(me, id -> id.equals(wanted));
            if (slot >= 0) return slot;
        }
        return -1;
    }

    private boolean isFood(String id) {
        for (String food : foods.get().split(",")) {
            if (food.trim().equals(id)) return true;
        }
        return false;
    }
}
