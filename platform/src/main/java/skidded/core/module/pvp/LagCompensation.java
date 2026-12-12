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
 * Compense la latence en visant où les cibles sont probablement côté serveur. On voit une cible là où elle était il y a une demi-latence,
 * et notre coup n'arrive qu'après une autre demi-latence : le serveur la voit donc plus loin, de sa vitesse fois la latence. Le module
 * mesure cette vitesse lui-même (déplacement d'un tick à l'autre : l'hôte ne la donne pas pour les joueurs distants), lisse la latence, et
 * fournit {@link #view} à Reach, AimAssist et CritAura, qui visent la position corrigée quand le module est actif.
 *
 * <p>Réglages : facteur de la latence compensée (0,5 par défaut : on ne compense que l'aller) et décalage maximal en blocs.
 * shortcut : la vitesse est celle du dernier tick, sans accélération ; un joueur qui change de direction est mal prédit.
 */
@Supported(from = "1.8.9")
public final class LagCompensation extends Module {
    private final Map<Integer, Vec3> last = new HashMap<Integer, Vec3>();
    private final Map<Integer, Vec3> speed = new HashMap<Integer, Vec3>();
    private double ping = -1;
    private Setting<Double> factor;
    private Setting<Double> max;

    public LagCompensation() {
        super(Category.PVP, "Vise la position probable des cibles cote serveur (vitesse mesuree x latence)", Capability.PING, Capability.ENTITIES);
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

    /** La latence lissée en millisecondes, -1 tant qu'elle est inconnue. */
    public double ping() {
        return ping;
    }

    /** Où l'entité est probablement côté serveur ; sa position vue tant que la vitesse ou la latence sont inconnues. */
    public Vec3 predicted(EntityView e) {
        Vec3 v = speed.get(e.id);
        if (v == null || ping < 0) return e.pos;
        Vec3 shift = v.scale(ping / 50.0 * factor.get().doubleValue());
        double length = shift.length();
        if (length > max.get().doubleValue()) shift = shift.scale(max.get().doubleValue() / length);
        return e.pos.add(shift);
    }

    /** Les entités avec leur position corrigée si LagCompensation est actif, sinon la liste telle quelle. */
    public static List<EntityView> view(ModuleManager manager, List<EntityView> entities) {
        Module m = manager.find("LagCompensation");
        if (m == null || !m.isEnabled()) return entities;
        LagCompensation lag = (LagCompensation) m;
        List<EntityView> shifted = new ArrayList<EntityView>(entities.size());
        for (EntityView e : entities) shifted.add(e.withPos(lag.predicted(e)));
        return shifted;
    }
}
