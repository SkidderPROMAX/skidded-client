package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.math.MathUtil;
import skidded.core.math.Rotation;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.Targets;

/**
 * Tire doucement le regard vers la cible la plus proche du champ de vision. À chaque tick le module avance d'une fraction (aimassist.speed)
 * de l'écart jusqu'au centre de la cible, sans jamais tourner de plus de aimassist.maxstep degrés par tick ; il ne vise que dans un cône
 * de aimassist.fov degrés autour du regard et à moins de aimassist.range blocs. Par défaut il n'agit que pendant que le bouton d'attaque
 * est maintenu.
 *
 * <p>shortcut : pas de bruit humain sur la trajectoire, le mouvement est une approche exponentielle bornée ; la position visée est celle
 * de LagCompensation si ce module est actif.
 */
@Supported(from = "1.8.9")
public final class AimAssist extends Module {
    private static final double DEAD_ZONE = 0.05;
    private Setting<Double> range;
    private Setting<Integer> fov;
    private Setting<Double> speed;
    private Setting<Double> maxStep;
    private Setting<Boolean> onlyAttacking;

    public AimAssist() {
        super(Category.PVP, "Tire le regard vers la cible la plus proche du champ de vision", Capability.PLAYER, Capability.ENTITIES, Capability.ROTATE, Capability.INPUT);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("aimassist.range", 4.5, 1.0, 8.0));
        fov = setting(Setting.integer("aimassist.fov", 60, 10, 180));
        speed = setting(Setting.decimal("aimassist.speed", 0.3, 0.05, 1.0));
        maxStep = setting(Setting.decimal("aimassist.maxstep", 3.0, 0.5, 20.0));
        onlyAttacking = setting(Setting.bool("aimassist.onlyattacking", true));
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null || (onlyAttacking.get().booleanValue() && !host().isDown(Key.ATTACK))) return;
        EntityView target = Targets.inCone(me, LagCompensation.view(manager(), host().entities()), range.get().doubleValue(), fov.get().intValue());
        if (target == null) return;
        Rotation want = Rotation.fromDirection(target.center().subtract(me.eye()));
        double limit = maxStep.get().doubleValue();
        double dYaw = MathUtil.clamp(me.rotation.yawDeltaTo(want) * speed.get().doubleValue(), -limit, limit);
        double dPitch = MathUtil.clamp(me.rotation.pitchDeltaTo(want) * speed.get().doubleValue(), -limit, limit);
        if (Math.abs(dYaw) < DEAD_ZONE && Math.abs(dPitch) < DEAD_ZONE) return;
        host().setRotation(me.rotation.yaw + dYaw, me.rotation.pitch + dPitch);
    }
}
