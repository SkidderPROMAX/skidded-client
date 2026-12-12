package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.math.BlockPos;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Hotbar;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Prend dans la barre l'outil qui convient au bloc visé tant que le bouton d'attaque est maintenu (pioche, hache, pelle ou cisailles, le
 * meilleur matériau d'abord : voir {@link Tools}), puis rend la case d'origine cinq ticks après la fin (autotool.restore).
 *
 * <p>shortcut : le choix se lit aux identifiants, il ne mesure pas la vitesse de casse ; en créatif ou à la main nue le module change
 * d'outil pour rien, c'est sans effet. Si le joueur prend lui-même une autre case, le module ne la lui reprend pas.
 */
@Supported(from = "1.8.9")
public final class AutoTool extends Module {
    private static final int IDLE_TICKS = 5;
    private Setting<Boolean> restore;
    private final Hotbar hotbar = new Hotbar();
    private int idle;

    public AutoTool() {
        super(Category.FARM, "Prend l'outil de la barre qui convient au bloc vise", Capability.PLAYER, Capability.BLOCKS, Capability.SLOT, Capability.INPUT);
    }

    @Override
    protected void init() {
        restore = setting(Setting.bool("autotool.restore", true));
    }

    @Override
    protected void onEnable() {
        idle = 0;
    }

    @Override
    protected void onDisable() {
        PlayerView me = host().player();
        if (me != null) hotbar.restore(host(), me);
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null) return;
        BlockPos at = host().crosshairBlock();
        if (at != null && host().isDown(Key.ATTACK)) {
            BlockView block = host().block(at);
            int slot = block == null || block.isAir() ? -1 : Tools.best(me, block.id);
            if (slot >= 0) {
                hotbar.select(host(), me, slot);
                idle = 0;
                return;
            }
        }
        if (restore.get().booleanValue() && hotbar.active() && ++idle >= IDLE_TICKS) {
            hotbar.restore(host(), me);
            idle = 0;
        }
    }
}
