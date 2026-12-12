package skidded.core.math;

/** Ray-box intersection, to aim at an entity: the core has no world, it only needs the box the host gives it. Strict Java 8. */
public final class Boxes {
    private Boxes() {
    }

    /**
     * Distance along the ray (origin o, unit direction d) to the axis-aligned box [min, max]: 0 if the origin is
     * inside, -1 if the ray misses it or if the box is behind the origin.
     */
    public static double rayHit(Vec3 o, Vec3 d, Vec3 min, Vec3 max) {
        double[] origin = {o.x, o.y, o.z};
        double[] dir = {d.x, d.y, d.z};
        double[] lo = {min.x, min.y, min.z};
        double[] hi = {max.x, max.y, max.z};
        double tmin = 0;
        double tmax = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(dir[i]) < 1.0E-12) {
                if (origin[i] < lo[i] || origin[i] > hi[i]) return -1;
                continue;
            }
            double t1 = (lo[i] - origin[i]) / dir[i];
            double t2 = (hi[i] - origin[i]) / dir[i];
            tmin = Math.max(tmin, Math.min(t1, t2));
            tmax = Math.min(tmax, Math.max(t1, t2));
            if (tmin > tmax) return -1;
        }
        return tmin;
    }
}
