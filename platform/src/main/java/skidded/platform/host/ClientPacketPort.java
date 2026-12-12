package skidded.platform.host;

//? if >=1.16 {
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
//? if >=1.21.2 {
/*import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.entity.player.Input;
*///?}
import skidded.core.net.PacketPort;
import skidded.core.net.PlayerAction;

// Hote des versions a noms Mojang, 1.16 a 1.21. 1.8.9 (noms Feather) a son propre fichier du meme nom dans versions/1.8.9 :
// sous 1.8.9, ce fichier-ci est tout entier inactif (la premiere condition). Pas de Javadoc dans les blocs conditionnels.
public final class ClientPacketPort implements PacketPort {
    @Override
    public boolean isConnected() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.getConnection() != null;
    }

    @Override
    public void sendChat(String message) {
        LocalPlayer player = player();
        //? if >=1.19.1 {
        /*if (message.startsWith("/")) player.connection.sendCommand(message.substring(1));
        else player.connection.sendChat(message);
        *///?} else {
        player.chat(message);   // chat() envoie aussi une commande "/" telle quelle
        //?}
    }

    @Override
    public void sendAction(PlayerAction action) {
        LocalPlayer player = player();
        switch (action) {
            case START_SPRINTING:
                command(player, ServerboundPlayerCommandPacket.Action.START_SPRINTING);
                break;
            case STOP_SPRINTING:
                command(player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING);
                break;
            case START_SNEAKING:
                sneak(player, true);
                break;
            case STOP_SNEAKING:
                sneak(player, false);
                break;
            default:
                throw new IllegalArgumentException("action inconnue : " + action);
        }
    }

    private static void command(LocalPlayer player, ServerboundPlayerCommandPacket.Action action) {
        player.connection.send(new ServerboundPlayerCommandPacket(player, action));
    }

    private static void sneak(LocalPlayer player, boolean on) {
        //? if >=1.21.2 {
        /*Input now = player.input.keyPresses;
        player.connection.send(new ServerboundPlayerInputPacket(
                new Input(now.forward(), now.backward(), now.left(), now.right(), now.jump(), on, now.sprint())));
        *///?} else {
        command(player, on ? ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY : ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY);
        //?}
    }

    private static LocalPlayer player() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.connection == null) throw new IllegalStateException("hors partie");
        return player;
    }
}
//?}
