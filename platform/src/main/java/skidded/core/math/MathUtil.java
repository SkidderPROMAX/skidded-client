package skidded.core.math;

/** Common numeric functions. Strict Java 8. */
public final class MathUtil {
    private MathUtil() {
    }

    public static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    public static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

    public static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    /** Floor: floor(-0.5) is -1, not 0 as with a plain (int). */
    public static int floor(double value) {
        int truncated = (int) value;
        return value < truncated ? truncated - 1 : truncated;
    }

    /** Brings an angle in degrees into [-180, 180): 180 becomes -180, as in Minecraft. */
    public static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    /** The angle equal to {@code target} modulo 360 that is nearest to {@code current}: a turn never jumps by a full circle. */
    public static double continuousYaw(double current, double target) {
        return current + wrapDegrees(target - current);
    }
}
