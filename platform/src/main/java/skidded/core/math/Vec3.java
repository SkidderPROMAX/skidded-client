package skidded.core.math;

/** Vecteur immuable de trois doubles. Java 8 strict, sans type Minecraft : les hôtes de version convertissent aux frontières. */
public final class Vec3 {
    public static final Vec3 ZERO = new Vec3(0, 0, 0);

    public final double x;
    public final double y;
    public final double z;

    public Vec3(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Vec3 add(Vec3 o) {
        return new Vec3(x + o.x, y + o.y, z + o.z);
    }

    public Vec3 add(double dx, double dy, double dz) {
        return new Vec3(x + dx, y + dy, z + dz);
    }

    public Vec3 subtract(Vec3 o) {
        return new Vec3(x - o.x, y - o.y, z - o.z);
    }

    public Vec3 scale(double factor) {
        return new Vec3(x * factor, y * factor, z * factor);
    }

    public Vec3 negate() {
        return new Vec3(-x, -y, -z);
    }

    public double dot(Vec3 o) {
        return x * o.x + y * o.y + z * o.z;
    }

    public Vec3 cross(Vec3 o) {
        return new Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
    }

    public double lengthSquared() {
        return x * x + y * y + z * z;
    }

    public double length() {
        return Math.sqrt(lengthSquared());
    }

    /** Longueur dans le plan horizontal (x, z). */
    public double horizontalLength() {
        return Math.sqrt(x * x + z * z);
    }

    public double distanceTo(Vec3 o) {
        return subtract(o).length();
    }

    public double distanceSquaredTo(Vec3 o) {
        return subtract(o).lengthSquared();
    }

    /** Vecteur unitaire de même direction ; le vecteur nul reste nul. */
    public Vec3 normalize() {
        double length = length();
        return length < 1.0E-9 ? ZERO : new Vec3(x / length, y / length, z / length);
    }

    public Vec3 lerp(Vec3 to, double t) {
        return new Vec3(MathUtil.lerp(x, to.x, t), MathUtil.lerp(y, to.y, t), MathUtil.lerp(z, to.z, t));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Vec3)) return false;
        Vec3 other = (Vec3) o;
        return Double.compare(x, other.x) == 0 && Double.compare(y, other.y) == 0 && Double.compare(z, other.z) == 0;
    }

    @Override
    public int hashCode() {
        long bits = Double.doubleToLongBits(x);
        bits = 31 * bits + Double.doubleToLongBits(y);
        bits = 31 * bits + Double.doubleToLongBits(z);
        return (int) (bits ^ (bits >>> 32));
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }
}
