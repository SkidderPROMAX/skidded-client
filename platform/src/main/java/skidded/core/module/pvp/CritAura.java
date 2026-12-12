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
 * Frappe la cible visée au moment où le coup est critique : le joueur est en chute (ni au sol, ni dans l'eau, vitesse verticale vers le bas)
 * et la cible est sous le réticule à moins de critaura.range blocs. Avec critaura.jump, le module saute seul quand une cible est visée et
 * proche, pour enchaîner les critiques. Au moins critaura.delay ticks entre deux coups (12 : la jauge d'attaque de 1.9 se recharge en une
 * douzaine de ticks avec une épée).
 *
 * <p>Règle de version : avant 1.9 on peut sprinter et faire un critique ; depuis 1.9 le sprint l'empêche, donc le module attend alors que le
 * joueur ne sprinte pas. shortcut : l'échelle, la liane et la toile (qui annulent le critique) ne sont pas vues, et le délai est un nombre
 * de ticks fixe, pas la jauge réelle.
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
