package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Key;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Blocks right after each hit, sword in hand: after the attack the module presses right click for blockhit.ticks ticks, which raises the
 * sword guard (1.8.9) and reduces the damage taken during the riposte, then releases. 1.8.9 only: from 1.9 the sword no longer blocks
 * (that is the shield).
 *
 * <p>shortcut: "sword in hand" is read from the item identifier (it contains "sword"); see {@link Taps#pulse} for the right click
 * released during the pulse.
 */
@Supported(from = "1.8.9", to = "1.8.9")
public final class BlockHit extends AfterHit {
    private Setting<Integer> ticks;

    public BlockHit() {
        super("Blocks after each hit, sword in hand (1.8.9)", Capability.INPUT, Capability.PLAYER);
    }

    @Override
    protected void init() {
        ticks = setting(Setting.integer("blockhit.ticks", 3, 1, 10));
    }

    @Override
    void afterHit() {
        PlayerView me = host().player();
        if (me != null && me.held().id.contains("sword")) Taps.pulse(host(), scheduler(), Key.USE, true, ticks.get().intValue());
    }
}
