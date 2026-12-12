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
 * Mange quand la faim descend à autoeat.hunger (sur 20) ou moins : prend dans la barre la meilleure nourriture de la liste autoeat.foods
 * (la première de la liste qui s'y trouve), maintient le clic droit jusqu'à ce que la faim dépasse le seuil (au plus 40 ticks d'affilée),
 * relâche, et rend la case d'origine.
 *
 * <p>shortcut : la liste est celle des identifiants séparés par des virgules (noms de 1.8.9 et de 1.13 : « cooked_fish », « cooked_cod »,
 * « cooked_salmon »), sans pommes d'or ni nourriture à effet fâcheux ; la barre seule est lue ; le module ne regarde ni le combat ni les
 * écrans ouverts.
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
            eating = false;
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
