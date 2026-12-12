package skidded.core.net;

/**
 * The velocity the server imposes on the local player (INBOUND in a PacketEvent), in blocks per tick. A listener can cancel
 * the event (the velocity is ignored) or change the vector with set(): the host then applies the modified vector.
 */
public final class VelocityPacket {
    private double x;
    private double y;
    private double z;
    private boolean changed;

    public VelocityPacket(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public void set(double nx, double ny, double nz) {
        x = nx;
        y = ny;
        z = nz;
        changed = true;
    }

    public boolean changed() {
        return changed;
    }
}
