package skidded.core.module.pvp;

import java.util.Collections;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Key;
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.Targets;

/**
 * Hits the aimed target at the moment the hit is critical: the player is falling (not on the ground, not in water, vertical speed downward)
 * and the target is under the crosshair within critaura.range blocks. With critaura.jump, the module jumps by itself when a target is aimed at and
 * close, to chain criticals. At least critaura.delay ticks between two hits (12: the 1.9 attack cooldown recharges in about
 * a dozen ticks with a sword).
 *
 * <p>Version rule: before 1.9 you can sprint and land a critical; since 1.9 sprinting prevents it, so the module then waits for the
 * player not to sprint. shortcut: ladders, vines and cobwebs (which cancel the critical) are not seen, and the delay is a fixed number
 * of ticks, not the real cooldown.
 */
@Supported(from = "1.8.9")
public final class CritAura extends Module {
    private static final McVersion SPRINT_BLOCKS_CRIT_SINCE = McVersion.parse("1.9");
    private Setting<Double> range;
    private Setting<Integer> delay;
    private Setting<Boolean> jump;
    private int sinceHit = 1000;

    public CritAura() {
        super(Category.PVP, "Frappe la cible visee quand le coup est critique (en chute)", Capability.PLAYER, Capability.ENTITIES, Capability.ATTACK, Capability.INPUT);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("critaura.range", 3.0, 1.0, 6.0));
        delay = setting(Setting.integer("critaura.delay", 12, 0, 40));
        jump = setting(Setting.bool("critaura.jump", true));
    }

    @Override
    protected void onEnable() {
        sinceHit = 1000;
    }

    @Override
    protected void tick() {
        sinceHit++;
        PlayerView me = host().player();
        EntityView aimed = host().crosshairEntity();
        if (me == null || aimed == null || !Targets.hostile(aimed)) return;
        EntityView target = LagCompensation.view(manager(), Collections.singletonList(aimed)).get(0);
        if (me.eye().distanceTo(target.center()) > range.get().doubleValue() || sinceHit < delay.get().intValue()) return;
        if (me.onGround) {
            if (jump.get().booleanValue() && !host().isDown(Key.JUMP)) Taps.pulse(host(), scheduler(), Key.JUMP, true, 1);
            return;
        }
        boolean sprintBlocks = manager().version().isAtLeast(SPRINT_BLOCKS_CRIT_SINCE) && me.sprinting;
        if (me.velocity.y < 0 && !me.inWater && !sprintBlocks) {
            host().attack(aimed.id);
            sinceHit = 0;
        }
    }
}
