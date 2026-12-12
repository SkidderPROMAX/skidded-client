package skidded.platform.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin propre à 1.16.1 (noms Mojang) : un message qui s'affiche dans le chat, lu par les modules comme un paquet de chat entrant. */
@Mixin(ChatComponent.class)
public abstract class ChatInMixin {
    // la signature complete : addMessage a des surcharges privees, et sans elle le crochet les prendrait toutes (un message compte une fois)
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void skidded$received(Component message, CallbackInfo ci) {
        Platform.chatReceived(message.getString());
    }
}
