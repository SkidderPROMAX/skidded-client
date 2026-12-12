package skidded.core.math;

/** Intersection rayon-boîte, pour viser une entité : le coeur n'a pas de monde, il lui suffit de la boîte que l'hôte lui donne. Java 8 strict. */
public final class Boxes {
    private Boxes() {
    }

    /**
     * Distance le long du rayon (origine o, direction d unitaire) jusqu'à la boîte alignée sur les axes [min, max] : 0 si l'origine est
     * dedans, -1 si le rayon la rate ou si la boîte est derrière l'origine.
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
