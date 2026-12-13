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
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.WorldWatch;
import skidded.core.render.Renderer2D;

/**
 * Triangulates the stronghold with eyes of ender. A thrown eye flies in a straight line, horizontally, toward the
 * nearest stronghold: the line through its starting point and its position a few blocks further contains it. Two throws
 * (or more) from different places give the crossing point, in the least-squares sense.
 *
 * <p>The point found is the centre of the start chunk of the stronghold the eye aims at; the portal room can be more than
 * a hundred blocks away from it. shortcut: throws are kept until the game is left; switching the aimed stronghold (very
 * distant throws) gives a wrong crossing, ".stronghold clear" starts over from zero.
 */
@Supported(from = "1.8.9")
public final class StrongholdFinder extends Module {
    private static final McVersion RINGS_SINCE = McVersion.parse("1.9");   // 128 strongholds in 8 rings since 1.9, 3 before

    /** Minimum horizontal distance travelled by the eye for its direction to be read. */
    static final double MIN_FLIGHT = 3.0;
    /** Beyond this, the direction is precise enough: we do not wait for the end of the flight. */
    static final double DONE_FLIGHT = 8.0;
    /** Determinant (sin^2 of the angle, for two lines) below which the lines are judged parallel: about 2.9 degrees. */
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
        super(Category.SPEEDRUN, "Triangulates the stronghold from thrown eyes of ender", Capability.ENTITIES, Capability.PLAYER, Capability.PRINT, Capability.COMMANDS);
    }

    /**
     * The point that minimises the sum of squared distances to the lines {ox, oz, dx, dz} (d unit). Null if a single line,
     * if the lines are almost parallel, or if the point is behind one of the throws (an eye flies toward the stronghold, not away from it).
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

    /**
     * The stronghold ring (1: three strongholds between 1408 and 2688 blocks from the origin, 2: six between 4480 and 5760), margin of 112 blocks for the
     * biome; 0 outside both. Before 1.9 there are only three strongholds, between 640 and 1152 blocks: ring 1 only.
     */
    public static int ring(double distance, boolean legacy) {
        if (legacy) return distance >= 528 && distance <= 1264 ? 1 : 0;
        if (distance >= 1296 && distance <= 2800) return 1;
        if (distance >= 4368 && distance <= 5872) return 2;
        return 0;
    }

    /** The last point found, or null. */
    public Vec3 estimate() {
        return estimate;
    }

    @Override
    protected void init() {
        hud = setting(Setting.bool("strongholdfinder.hud", true));
        command("stronghold", "[clear]", args -> {
            if (args.length > 0 && args[0].equalsIgnoreCase("clear")) {
                forget();
                print("throws forgotten");
            } else if (lines.isEmpty()) {
                print("no throws: throw an eye of ender, move about a hundred blocks sideways, throw again");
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
        String where = "Stronghold x=" + Math.round(estimate.x) + " z=" + Math.round(estimate.z);
        if (me != null) where += " (" + Math.round(Math.hypot(estimate.x - me.pos.x, estimate.z - me.pos.z)) + " blocks)";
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
            print("throw too short (" + Math.round(length) + " blocks), ignored");
            return;
        }
        lines.add(new double[] {f.x0, f.z0, (f.x1 - f.x0) / length, (f.z1 - f.z0) / length});
        estimate = intersect(lines);
        report();
    }

    private void report() {
        double[] last = lines.get(lines.size() - 1);
        if (lines.size() == 1) {
            print("1 throw: heading " + Math.round(Rotation.fromDirection(new Vec3(last[2], 0, last[3])).yaw) + " degrees; move sideways and throw again");
        } else if (estimate == null) {
            print(lines.size() + " throws almost parallel, or crossing behind a throw: move perpendicular to them before throwing again");
        } else {
            double d = Math.hypot(estimate.x, estimate.z);
            boolean legacy = !manager().version().isAtLeast(RINGS_SINCE);
            int ring = ring(d, legacy);
            print("stronghold near x=" + Math.round(estimate.x) + " z=" + Math.round(estimate.z) + " (chunk " + Math.floorDiv(Math.round(estimate.x), 16L) + ", "
                    + Math.floorDiv(Math.round(estimate.z), 16L) + "), " + lines.size() + " throws, "
                    + (ring == 0 ? (legacy ? "outside the 640-1152 block ring" : "outside rings 1 and 2") + ": check the throws" : "ring " + ring));
        }
    }
}
