package skidded.platform.host;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerMovementActionC2SPacket;
import skidded.core.net.PacketPort;
import skidded.core.net.PlayerAction;

/**
 * Host of 1.8.9, Feather names: the client's network handler (NetHandlerPlayClient) sends the entity action packet
 * (C0BPacketEntityAction). Same class name as the shared file of the Mojang-named versions, which is inactive here.
 */
public final class ClientPacketPort implements PacketPort {
    @Override
    public boolean isConnected() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.getNetworkHandler() != null;
    }

    @Override
    public void sendChat(String message) {
        player().sendChat(message);   // sendChat() also sends a "/" command as is
    }

    @Override
    public void sendAction(PlayerAction action) {
        LocalClientPlayerEntity player = player();
        player.networkHandler.sendPacket(new PlayerMovementActionC2SPacket(player, map(action)));
    }

    private static PlayerMovementActionC2SPacket.Action map(PlayerAction action) {
        switch (action) {
            case START_SPRINTING:
                return PlayerMovementActionC2SPacket.Action.START_SPRINTING;
            case STOP_SPRINTING:
                return PlayerMovementActionC2SPacket.Action.STOP_SPRINTING;
            case START_SNEAKING:
                return PlayerMovementActionC2SPacket.Action.START_SNEAKING;
            case STOP_SNEAKING:
                return PlayerMovementActionC2SPacket.Action.STOP_SNEAKING;
            default:
                throw new IllegalArgumentException("unknown action: " + action);
        }
    }

    private static LocalClientPlayerEntity player() {
        LocalClientPlayerEntity player = Minecraft.getInstance().player;
        if (player == null || player.networkHandler == null) throw new IllegalStateException("not in game");
        return player;
    }
}
