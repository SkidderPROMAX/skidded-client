package skidded.core.module.farm;

import skidded.core.module.Capability;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Supported;

/**
 * Shears sheep in range with the shears from the hotbar: the host says "shearable" for an adult sheep that is not already sheared.
 * A sheared sheep is not touched again before autoshear.cooldown ticks (20).
 *
 * <p>shortcut: only shears are used (no bowl for mooshrooms); the color is not read.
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
