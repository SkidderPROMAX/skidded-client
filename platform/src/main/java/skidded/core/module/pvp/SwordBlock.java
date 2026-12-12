package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.Targets;

/**
 * Garde l'épée levée tant qu'un adversaire est à moins de swordblock.range blocs : le module maintient le clic droit, et le relâche dès
 * qu'il n'y a plus personne, que l'épée change de main ou que le module s'arrête. Uniquement en 1.8.9, où l'épée pare : depuis 1.9 il n'y a
 * rien à lever (le bouclier est un autre objet).
 *
 * <p>shortcut : « épée en main » se lit à l'identifiant (il contient « sword ») ; si le joueur tient lui-même le clic droit, le module ne
 * touche à rien tant qu'il ne l'a pas forcé.
 */
@Supported(from = "1.8.9", to = "1.8.9")
public final class SwordBlock extends Module {
    private Setting<Double> range;
    private boolean holding;

    public SwordBlock() {
        super(Category.PVP, "Garde l'epee levee quand un adversaire est proche (1.8.9)", Capability.INPUT, Capability.PLAYER, Capability.ENTITIES);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("swordblock.range", 4.0, 1.0, 8.0));
    }

    @Override
    protected void onDisable() {
        release();
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        boolean want = me != null && me.held().id.contains("sword") && Targets.anyWithin(me, host().entities(), range.get().doubleValue());
        if (want && !holding && !host().isDown(Key.USE)) {
            host().hold(Key.USE, true);
            holding = true;
        } else if (!want) {
            release();
        }
    }

    private void release() {
        if (!holding) return;
        host().hold(Key.USE, false);
        holding = false;
    }
}
