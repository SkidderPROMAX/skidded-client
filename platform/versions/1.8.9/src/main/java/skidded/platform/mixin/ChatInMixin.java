package skidded.platform.mixin;

import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin propre à 1.8.9 (noms Feather) : un message qui s'affiche dans le chat, lu par les modules comme un paquet de chat entrant. */
@Mixin(ChatGui.class)
public abstract class ChatInMixin {
    // la signature complete : addMessage a des surcharges privees, et sans elle le crochet les prendrait toutes (un message compte une fois)
    @Inject(method = "addMessage(Lnet/minecraft/text/Text;)V", at = @At("HEAD"))
    private void skidded$received(Text message, CallbackInfo ci) {
        Platform.chatReceived(message.getString());
    }
}
