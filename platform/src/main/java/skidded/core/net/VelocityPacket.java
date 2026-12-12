package skidded.core.net;

/**
 * La vélocité que le serveur impose au joueur local (INBOUND dans un PacketEvent), en blocs par tick. Un écouteur peut annuler
 * l'événement (la vélocité est ignorée) ou changer le vecteur avec set() : l'hôte applique alors le vecteur modifié.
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
