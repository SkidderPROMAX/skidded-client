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
 * Gently pulls the gaze toward the target closest to the field of view. Each tick the module advances by a fraction (aimassist.speed)
 * of the gap to the centre of the target, never turning more than aimassist.maxstep degrees per tick; it only aims within a cone
 * of aimassist.fov degrees around the gaze and within aimassist.range blocks. By default it only acts while the attack button
 * is held.
 *
 * <p>shortcut: no human noise on the trajectory, the movement is a bounded exponential approach; the aimed position is that
 * of LagCompensation if that module is active.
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
