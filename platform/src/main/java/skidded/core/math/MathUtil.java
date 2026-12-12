package skidded.core.math;

/** Fonctions numériques communes. Java 8 strict. */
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

    /** Partie entière par le bas : floor(-0.5) vaut -1, pas 0 comme un simple (int). */
    public static int floor(double value) {
        int truncated = (int) value;
        return value < truncated ? truncated - 1 : truncated;
    }

    /** Ramène un angle en degrés dans [-180, 180) : 180 vaut -180, comme dans Minecraft. */
    public static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }
}
