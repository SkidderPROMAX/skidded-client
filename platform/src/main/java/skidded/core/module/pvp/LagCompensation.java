package skidded.core.module.pvp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import skidded.core.config.Setting;
import skidded.core.math.Vec3;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityView;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Supported;

/**
 * Compensates latency by aiming where targets probably are on the server side. We see a target where it was half a latency ago,
 * and our hit only arrives after another half latency: the server therefore sees it further along, by its speed times the latency. The module
 * measures this speed itself (displacement from one tick to the next: the host does not provide it for remote players), smooths the latency, and
 * provides {@link #view} to Reach, AimAssist and CritAura, which aim at the corrected position when the module is active.
 *
 * <p>Settings: factor of the compensated latency (0.5 by default: only the outbound leg is compensated) and maximum offset in blocks.
 * shortcut: the speed is that of the last tick, without acceleration; a player who changes direction is mispredicted.
 */
@Supported(from = "1.8.9")
public final class LagCompensation extends Module {
    private final Map<Integer, Vec3> last = new HashMap<Integer, Vec3>();
    private final Map<Integer, Vec3> speed = new HashMap<Integer, Vec3>();
    private double ping = -1;
    private Setting<Double> factor;
    private Setting<Double> max;

    public LagCompensation() {
        super(Category.PVP, "Aims at the likely server-side position of targets (measured speed x latency)", Capability.PING, Capability.ENTITIES);
    }

    @Override
    protected void init() {
        factor = setting(Setting.decimal("lagcompensation.factor", 0.5, 0.0, 2.0));
        max = setting(Setting.decimal("lagcompensation.max", 3.0, 0.0, 6.0));
    }

    @Override
    protected void onDisable() {
        last.clear();
        speed.clear();
        ping = -1;
    }

    @Override
    protected void tick() {
        int latency = host().latencyMillis();
        if (latency >= 0) ping = ping < 0 ? latency : ping * 0.9 + latency * 0.1;
        Set<Integer> seen = new HashSet<Integer>();
        for (EntityView e : host().entities()) {
            seen.add(e.id);
            Vec3 before = last.put(e.id, e.pos);
            if (before != null) speed.put(e.id, e.pos.subtract(before));
        }
        last.keySet().retainAll(seen);
        speed.keySet().retainAll(seen);
    }

    /** The smoothed latency in milliseconds, -1 while unknown. */
    public double ping() {
        return ping;
    }

    /** Where the entity probably is on the server side; its seen position while the speed or latency are unknown. */
    public Vec3 predicted(EntityView e) {
        Vec3 v = speed.get(e.id);
        if (v == null || ping < 0) return e.pos;
        Vec3 shift = v.scale(ping / 50.0 * factor.get().doubleValue());
        double length = shift.length();
        if (length > max.get().doubleValue()) shift = shift.scale(max.get().doubleValue() / length);
        return e.pos.add(shift);
    }

    /** The entities with their corrected position if LagCompensation is active, otherwise the list as is. */
    public static List<EntityView> view(ModuleManager manager, List<EntityView> entities) {
        Module m = manager.find("LagCompensation");
        if (m == null || !m.isEnabled()) return entities;
        LagCompensation lag = (LagCompensation) m;
        List<EntityView> shifted = new ArrayList<EntityView>(entities.size());
        for (EntityView e : entities) shifted.add(e.withPos(lag.predicted(e)));
        return shifted;
    }
}
