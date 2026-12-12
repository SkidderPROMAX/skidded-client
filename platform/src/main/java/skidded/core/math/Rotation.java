package skidded.core.math;

/**
 * Orientation in degrees, Minecraft convention: yaw 0 looks toward +z (south), yaw 90 toward -x (west), yaw -90 toward +x (east);
 * pitch -90 looks up, +90 down. Yaw in [-180, 180), pitch in [-90, 90]. Immutable, strict Java 8.
 */
public final class Rotation {
    public final double yaw;
    public final double pitch;

    private Rotation(double yaw, double pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /** Normalizes: yaw brought into [-180, 180), pitch clamped. The "+ 0.0" gets rid of -0.0. */
    public static Rotation of(double yaw, double pitch) {
        return new Rotation(MathUtil.wrapDegrees(yaw) + 0.0, MathUtil.clamp(pitch, -90.0, 90.0) + 0.0);
    }

    public static Rotation fromDirection(Vec3 direction) {
        double yaw = Math.toDegrees(Math.atan2(-direction.x, direction.z));
        double pitch = Math.toDegrees(-Math.atan2(direction.y, direction.horizontalLength()));
        return of(yaw, pitch);
    }

    /** Unit vector of the gaze. */
    public Vec3 toDirection() {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * horizontal, -Math.sin(pitchRad), Math.cos(yawRad) * horizontal);
    }

    /** Yaw rotation needed to go toward target, by the shortest path: in [-180, 180). */
    public double yawDeltaTo(Rotation target) {
        return MathUtil.wrapDegrees(target.yaw - yaw);
    }

    public double pitchDeltaTo(Rotation target) {
        return target.pitch - pitch;
    }

    /** Total angular gap (norm of the yaw, pitch pair), for a field-of-view test. */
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
