package skidded.core.math;

/**
 * Orientation en degrés, convention Minecraft : yaw 0 regarde vers +z (sud), yaw 90 vers -x (ouest), yaw -90 vers +x (est) ;
 * pitch -90 regarde vers le haut, +90 vers le bas. Yaw dans [-180, 180), pitch dans [-90, 90]. Immuable, Java 8 strict.
 */
public final class Rotation {
    public final double yaw;
    public final double pitch;

    private Rotation(double yaw, double pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /** Normalise : yaw ramené dans [-180, 180), pitch borné. Le « + 0.0 » écarte -0.0. */
    public static Rotation of(double yaw, double pitch) {
        return new Rotation(MathUtil.wrapDegrees(yaw) + 0.0, MathUtil.clamp(pitch, -90.0, 90.0) + 0.0);
    }

    public static Rotation fromDirection(Vec3 direction) {
        double yaw = Math.toDegrees(Math.atan2(-direction.x, direction.z));
        double pitch = Math.toDegrees(-Math.atan2(direction.y, direction.horizontalLength()));
        return of(yaw, pitch);
    }

    /** Vecteur unitaire du regard. */
    public Vec3 toDirection() {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * horizontal, -Math.sin(pitchRad), Math.cos(yawRad) * horizontal);
    }

    /** Rotation de yaw à faire pour aller vers target, par le chemin le plus court : dans [-180, 180). */
    public double yawDeltaTo(Rotation target) {
        return MathUtil.wrapDegrees(target.yaw - yaw);
    }

    public double pitchDeltaTo(Rotation target) {
        return target.pitch - pitch;
    }

    /** Écart angulaire total (norme du couple yaw, pitch), pour un test de champ de vision. */
    public double angleTo(Rotation target) {
        double dYaw = yawDeltaTo(target);
        double dPitch = pitchDeltaTo(target);
        return Math.sqrt(dYaw * dYaw + dPitch * dPitch);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Rotation)) return false;
        Rotation other = (Rotation) o;
        return Double.compare(yaw, other.yaw) == 0 && Double.compare(pitch, other.pitch) == 0;
    }

    @Override
    public int hashCode() {
        long bits = 31 * Double.doubleToLongBits(yaw) + Double.doubleToLongBits(pitch);
        return (int) (bits ^ (bits >>> 32));
    }

    @Override
    public String toString() {
        return "yaw " + yaw + ", pitch " + pitch;
    }
}
