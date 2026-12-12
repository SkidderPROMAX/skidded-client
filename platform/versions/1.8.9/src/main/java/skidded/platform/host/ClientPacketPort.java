package skidded.platform.host;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerMovementActionC2SPacket;
import skidded.core.net.PacketPort;
import skidded.core.net.PlayerAction;

/**
 * Hote de 1.8.9, noms Feather : le gestionnaire reseau du client (NetHandlerPlayClient) envoie le paquet d'action d'entite
 * (C0BPacketEntityAction). Meme nom de classe que le fichier partage des versions a noms Mojang, qui est inactif ici.
 */
public final class ClientPacketPort implements PacketPort {
    @Override
    public boolean isConnected() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.getNetworkHandler() != null;
    }

    @Override
    public void sendChat(String message) {
        player().sendChat(message);   // sendChat() envoie aussi une commande "/" telle quelle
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
                throw new IllegalArgumentException("action inconnue : " + action);
        }
    }

    private static LocalClientPlayerEntity player() {
        LocalClientPlayerEntity player = Minecraft.getInstance().player;
        if (player == null || player.networkHandler == null) throw new IllegalStateException("hors partie");
        return player;
    }
}
