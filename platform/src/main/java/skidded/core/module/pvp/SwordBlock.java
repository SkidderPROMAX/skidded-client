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
 * Keeps the sword raised while an opponent is within swordblock.range blocks: the module holds right click, and releases it as soon
 * as nobody is left, the sword changes hands or the module stops. 1.8.9 only, where the sword blocks: since 1.9 there is
 * nothing to raise (the shield is a different item).
 *
 * <p>shortcut: "sword in hand" is read from the identifier (it contains "sword"); if the player holds right click themselves, the module does not
 * touch anything as long as it has not forced it.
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
