package skidded.core.module.pvp;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.Supported;
import skidded.core.net.PacketEvent;
import skidded.core.net.VelocityPacket;

/**
 * Reduces the knockback the server imposes on the player: each velocity packet is multiplied by velocity.horizontal and velocity.vertical
 * (percentages, 0 by default: no knockback). At 0 and 0 the packet is ignored.
 *
 * <p>shortcut: only the player's velocity packet is targeted; explosion knockback goes through another packet and stays intact.
 */
@Supported(from = "1.8.9")
public final class Velocity extends Module {
    private Setting<Integer> horizontal;
    private Setting<Integer> vertical;

    public Velocity() {
        super(Category.PVP, "Reduces knockback taken (velocity.horizontal, velocity.vertical in percent)", Capability.VELOCITY);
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
