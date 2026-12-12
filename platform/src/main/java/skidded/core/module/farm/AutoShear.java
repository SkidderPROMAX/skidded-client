package skidded.core.module.farm;

import skidded.core.module.Capability;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Supported;

/**
 * Tond les moutons à portée avec les cisailles de la barre d'objets : l'hôte dit « tondable » pour un mouton adulte qui n'est pas déjà tondu.
 * Un mouton tondu n'est pas retouché avant autoshear.cooldown ticks (20).
 *
 * <p>shortcut : seules les cisailles sont utilisées (pas de bol pour les champignaches) ; la couleur n'est pas lue.
 */
@Supported(from = "1.8.9")
public final class AutoShear extends UseOnAnimals {
    public AutoShear() {
        super("Tond les moutons a portee avec les cisailles de la barre", 5, 20, Capability.PLAYER, Capability.ENTITIES, Capability.INTERACT, Capability.SLOT);
    }

    @Override
    boolean wants(EntityView animal) {
        return animal.kind == EntityKind.SHEEP && animal.shearable;
    }

    @Override
    boolean holds(String itemId) {
        return itemId.equals("shears");
    }
}
