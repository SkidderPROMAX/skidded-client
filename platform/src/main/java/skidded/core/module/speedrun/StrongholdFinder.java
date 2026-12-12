package skidded.core.module.speedrun;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import skidded.core.config.Setting;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.WorldWatch;
import skidded.core.render.Renderer2D;

/**
 * Triangule la forteresse (stronghold) avec les yeux d'ender. Un œil lancé vole en ligne droite, à l'horizontale, vers la forteresse
 * la plus proche : la droite qui passe par son point de départ et sa position quelques blocs plus loin la contient. Deux lancers
 * (ou plus) depuis des endroits différents donnent le point de croisement, au sens des moindres carrés.
 *
 * <p>Le point trouvé est le centre du chunk de départ de la forteresse que l'œil vise ; la salle du portail peut en être à plus de
 * cent blocs. shortcut : les lancers se gardent jusqu'à ce qu'on quitte la partie ; changer de forteresse visée (lancers très
 * éloignés) donne un croisement faux, « .stronghold clear » repart de zéro.
 */
@Supported(from = "1.8.9")
public final class StrongholdFinder extends Module {
    /** Distance horizontale minimale parcourue par l'œil pour que sa direction soit lue. */
    static final double MIN_FLIGHT = 3.0;
    /** Au-delà, la direction est assez précise : on n'attend pas la fin du vol. */
    static final double DONE_FLIGHT = 8.0;
    /** Déterminant (sin² de l'angle, pour deux droites) sous lequel les droites sont jugées parallèles : environ 2,9 degrés. */
    static final double PARALLEL_DET = 0.0025;

    private static final class Flight {
        final double x0;
        final double z0;
        double x1;
        double z1;
        boolean done;

        Flight(Vec3 start) {
            x0 = start.x;
            z0 = start.z;
            x1 = x0;
            z1 = z0;
        }

        double length() {
            return Math.sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0));
        }
    }

    private final Map<Integer, Flight> flights = new HashMap<Integer, Flight>();
    private final List<double[]> lines = new ArrayList<double[]>();
    private final WorldWatch watch = new WorldWatch();
    private Vec3 estimate;
    private Setting<Boolean> hud;

    public StrongholdFinder() {
        super(Category.SPEEDRUN, "Triangule la forteresse avec les yeux d'ender lances", Capability.ENTITIES, Capability.PLAYER, Capability.PRINT, Capability.COMMANDS);
    }

    /**
     * Le point qui minimise la somme des carrés des distances aux droites {ox, oz, dx, dz} (d unitaire). Null si une seule droite,
     * si les droites sont presque parallèles, ou si le point est derrière un des lancers (un œil vole vers la forteresse, pas à l'opposé).
     */
    public static Vec3 intersect(List<double[]> lines) {
        double a00 = 0;
        double a01 = 0;
        double a11 = 0;
        double b0 = 0;
        double b1 = 0;
        for (double[] l : lines) {
            double p00 = 1 - l[2] * l[2];
            double p01 = -l[2] * l[3];
            double p11 = 1 - l[3] * l[3];
            a00 += p00;
            a01 += p01;
            a11 += p11;
            b0 += p00 * l[0] + p01 * l[1];
            b1 += p01 * l[0] + p11 * l[1];
        }
        double det = a00 * a11 - a01 * a01;
        if (lines.size() < 2 || det < PARALLEL_DET) return null;
        double x = (a11 * b0 - a01 * b1) / det;
        double z = (a00 * b1 - a01 * b0) / det;
        for (double[] l : lines) {
            if ((x - l[0]) * l[2] + (z - l[1]) * l[3] <= 0) return null;
        }
        return new Vec3(x, 0, z);
    }

    /** L'anneau de forteresses (1 : trois forteresses entre 1408 et 2688 blocs de l'origine, 2 : six entre 4480 et 5760), marge de 112 blocs pour le biome ; 0 hors des deux. */
    public static int ring(double distance) {
        if (distance >= 1296 && distance <= 2800) return 1;
        if (distance >= 4368 && distance <= 5872) return 2;
        return 0;
    }

    /** Le dernier point trouvé, ou null. */
    public Vec3 estimate() {
        return estimate;
    }

    @Override
    protected void init() {
        hud = setting(Setting.bool("strongholdfinder.hud", true));
        command("stronghold", "[clear]", args -> {
            if (args.length > 0 && args[0].equalsIgnoreCase("clear")) {
                forget();
                print("lancers oublies");
            } else if (lines.isEmpty()) {
                print("aucun lancer : lancez un oeil d'ender, avancez d'une centaine de blocs sur le cote, relancez");
            } else {
                report();
            }
        });
    }

    @Override
    protected void onDisable() {
        forget();
    }

    @Override
    protected void tick() {
        if (watch.left(host().inWorld())) forget();
        Set<Integer> present = new HashSet<Integer>();
        for (EntityView e : host().entities()) {
            if (e.kind != EntityKind.EYE_OF_ENDER) continue;
            present.add(e.id);
            Flight f = flights.get(e.id);
            if (f == null) {
                flights.put(e.id, new Flight(e.pos));
            } else if (!f.done) {
                f.x1 = e.pos.x;
                f.z1 = e.pos.z;
                if (f.length() >= DONE_FLIGHT) finish(f);
            }
        }
        for (Iterator<Map.Entry<Integer, Flight>> it = flights.entrySet().iterator(); it.hasNext();) {
            Map.Entry<Integer, Flight> entry = it.next();
            if (present.contains(entry.getKey())) continue;
            if (!entry.getValue().done) finish(entry.getValue());
            it.remove();
        }
    }

    @Override
    protected void render2D(Renderer2D renderer) {
        if (estimate == null || !hud.get().booleanValue()) return;
        PlayerView me = host().player();
        String where = "Forteresse x=" + Math.round(estimate.x) + " z=" + Math.round(estimate.z);
        if (me != null) where += " (" + Math.round(Math.hypot(estimate.x - me.pos.x, estimate.z - me.pos.z)) + " blocs)";
        renderer.drawText(where, 4, 4, 0xFFFFFFFF, true);
    }

    private void forget() {
        flights.clear();
        lines.clear();
        estimate = null;
    }

    private void finish(Flight f) {
        f.done = true;
        double length = f.length();
        if (length < MIN_FLIGHT) {
            print("lancer trop court (" + Math.round(length) + " blocs), ignore");
            return;
        }
        lines.add(new double[] {f.x0, f.z0, (f.x1 - f.x0) / length, (f.z1 - f.z0) / length});
        estimate = intersect(lines);
        report();
    }

    private void report() {
        double[] last = lines.get(lines.size() - 1);
        if (lines.size() == 1) {
            print("1 lancer : cap " + Math.round(Rotation.fromDirection(new Vec3(last[2], 0, last[3])).yaw) + " degres ; avancez sur le cote et relancez");
        } else if (estimate == null) {
            print(lines.size() + " lancers presque paralleles, ou croisement derriere un lancer : deplacez-vous perpendiculairement avant de relancer");
        } else {
            double d = Math.hypot(estimate.x, estimate.z);
            int ring = ring(d);
            print("forteresse vers x=" + Math.round(estimate.x) + " z=" + Math.round(estimate.z) + " (chunk " + Math.floorDiv(Math.round(estimate.x), 16L) + ", "
                    + Math.floorDiv(Math.round(estimate.z), 16L) + "), " + lines.size() + " lancers, "
                    + (ring == 0 ? "hors des anneaux 1 et 2 : verifiez les lancers" : "anneau " + ring));
        }
    }
}
