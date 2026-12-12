package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Supported;

/**
 * Donne l'aliment choisi (autobreed.item, « wheat » par défaut) aux animaux adultes à portée qui peuvent entrer en amour : l'hôte dit
 * « peut se reproduire » pour un adulte qui n'est pas déjà en amour. Un animal nourri n'est pas retouché avant autobreed.cooldown ticks
 * (600, la durée de l'amour), ce qui épargne ceux qui refusent l'aliment.
 *
 * <p>shortcut : un seul aliment à la fois, à choisir selon l'enclos (blé pour vaches, moutons et champignaches, carotte ou pomme de terre pour
 * les cochons, graines pour les poules) avec « .set autobreed.item carrot » ; le module n'apparie pas les animaux et ne limite pas
 * leur nombre.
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
