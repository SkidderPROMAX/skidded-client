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
 * Takes from the hotbar the tool that suits the targeted block while the attack button is held (pickaxe, axe, shovel or shears, the
 * best material first: see {@link Tools}), then gives back the original slot five ticks after the end (autotool.restore).
 *
 * <p>shortcut: the choice is read from the ids, it does not measure break speed; in creative or bare-handed the module switches
 * tool for nothing, which is harmless. If the player picks another slot themselves, the module does not take it back from them.
 */
@Supported(from = "1.8.9")
public final class AutoTool extends Module {
    private static final int IDLE_TICKS = 5;
    private Setting<Boolean> restore;
    private final Hotbar hotbar = new Hotbar();
    private int idle;

    public AutoTool() {
        super(Category.FARM, "Picks the hotbar tool that suits the targeted block", Capability.PLAYER, Capability.BLOCKS, Capability.SLOT, Capability.INPUT);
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
