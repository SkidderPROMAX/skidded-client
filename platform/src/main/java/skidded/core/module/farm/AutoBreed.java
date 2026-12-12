package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Supported;

/**
 * Gives the chosen food (autobreed.item, "wheat" by default) to adult animals in range that can enter love mode: the host says
 * "can breed" for an adult that is not already in love. A fed animal is not touched again before autobreed.cooldown ticks
 * (600, the duration of love mode), which spares those that refuse the food.
 *
 * <p>shortcut: one food at a time, to choose according to the pen (wheat for cows, sheep and mooshrooms, carrot or potato for
 * pigs, seeds for chickens) with ".set autobreed.item carrot"; the module does not pair animals up and does not limit
 * their number.
 */
@Supported(from = "1.8.9")
public final class AutoBreed extends UseOnAnimals {
    private Setting<String> item;

    public AutoBreed() {
        super("Nourrit les animaux adultes a portee pour les faire se reproduire", 10, 600, Capability.PLAYER, Capability.ENTITIES, Capability.INTERACT, Capability.SLOT);
    }

    @Override
    void moreSettings(String prefix) {
        item = setting(Setting.string(prefix + "item", "wheat"));
    }

    @Override
    boolean wants(EntityView animal) {
        return (animal.kind == EntityKind.ANIMAL || animal.kind == EntityKind.SHEEP) && animal.canBreed && !animal.baby;
    }

    @Override
    boolean holds(String itemId) {
        return itemId.equals(item.get());
    }
}
