package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.Targets;

/**
 * Attacks the target the gaze touches beyond the game's reach (3 blocks), up to reach.distance. On click, if the crosshair has nothing
 * (so the game does not attack), the module searches along the gaze ray for a target whose box is within reach.distance, with no solid block
 * between it and the eye, and attacks it. The range is capped at 6 blocks: that is what the vanilla 1.8.9 and 1.16.5 server accepts
 * (squared distance 36; 9 without line of sight in 1.8.9, read from the bytecode); 1.20.4 and 1.21.11 were not measured.
 *
 * <p>shortcut: a server with anti-cheat refuses or flags hits beyond 3 blocks; this module hides nothing. One click per press, no
 * repeat while the button stays down (use AutoClicker for that).
 */
@Supported(from = "1.8.9")
public final class Reach extends Module {
    private Setting<Double> distance;
    private boolean wasDown;

    public Reach() {
        super(Category.PVP, "Attacks the aimed target up to reach.distance blocks away (6 at most)", Capability.PLAYER, Capability.ENTITIES, Capability.BLOCKS,
                Capability.ATTACK, Capability.INPUT);
    }

    @Override
    protected void init() {
        distance = setting(Setting.decimal("reach.distance", 4.0, 3.0, 6.0));
    }

    @Override
    protected void onEnable() {
        wasDown = host().isDown(Key.ATTACK);
    }

    @Override
    protected void tick() {
        boolean down = host().isDown(Key.ATTACK);
        boolean pressed = down && !wasDown;
        wasDown = down;
        PlayerView me = host().player();
        if (!pressed || me == null || host().crosshairEntity() != null) return;
        EntityView target = Targets.onRay(host(), me, LagCompensation.view(manager(), host().entities()), distance.get().doubleValue());
        if (target != null) host().attack(target.id);
    }
}
