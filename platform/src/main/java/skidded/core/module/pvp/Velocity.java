package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.Supported;
import skidded.core.net.PacketEvent;
import skidded.core.net.VelocityPacket;

/**
 * Réduit le recul que le serveur impose au joueur : chaque paquet de vélocité est multiplié par velocity.horizontal et velocity.vertical
 * (pourcentages, 0 par défaut : pas de recul). À 0 et 0 le paquet est ignoré.
 *
 * <p>shortcut : seul le paquet de vélocité du joueur est visé ; le recul des explosions passe par un autre paquet et reste intact.
 */
@Supported(from = "1.8.9")
public final class Velocity extends Module {
    private Setting<Integer> horizontal;
    private Setting<Integer> vertical;

    public Velocity() {
        super(Category.PVP, "Reduit le recul recu (velocity.horizontal, velocity.vertical en pourcent)", Capability.VELOCITY);
    }

    @Override
    protected void init() {
        horizontal = setting(Setting.integer("velocity.horizontal", 0, 0, 100));
        vertical = setting(Setting.integer("velocity.vertical", 0, 0, 100));
    }

    @Override
    protected void packet(PacketEvent event) {
        if (event.direction() != PacketEvent.Direction.INBOUND || !(event.packet() instanceof VelocityPacket)) return;
        VelocityPacket v = (VelocityPacket) event.packet();
        double h = horizontal.get().intValue() / 100.0;
        double y = vertical.get().intValue() / 100.0;
        if (h == 0 && y == 0) event.cancel();
        else v.set(v.x() * h, v.y() * y, v.z() * h);
    }
}
