package skidded.core.math;

/** Position entière d'un bloc, immuable. Java 8 strict. */
public final class BlockPos {
    public final int x;
    public final int y;
    public final int z;

    public BlockPos(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Le bloc qui contient ce point (arrondi par le bas sur chaque axe). */
    public static BlockPos containing(Vec3 point) {
        return new BlockPos(MathUtil.floor(point.x), MathUtil.floor(point.y), MathUtil.floor(point.z));
    }

    public BlockPos offset(int dx, int dy, int dz) {
        return new BlockPos(x + dx, y + dy, z + dz);
    }

    /** Centre du bloc. */
    public Vec3 center() {
        return new Vec3(x + 0.5, y + 0.5, z + 0.5);
    }

    /** Distance au carré entre blocs, en long pour ne pas déborder sur de grandes coordonnées. */
    public double distanceSquared(BlockPos o) {
        double dx = (long) x - o.x;
        double dy = (long) y - o.y;
        double dz = (long) z - o.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public int chunkX() {
        return x >> 4;
    }

    public int chunkZ() {
        return z >> 4;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BlockPos)) return false;
        BlockPos other = (BlockPos) o;
        return x == other.x && y == other.y && z == other.z;
    }

    @Override
    public int hashCode() {
        return (y + z * 31) * 31 + x;
    }

    @Override
    public String toString() {
        return "[" + x + ", " + y + ", " + z + "]";
    }
}
