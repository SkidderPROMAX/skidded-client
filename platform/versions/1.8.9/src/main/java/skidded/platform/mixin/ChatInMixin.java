package skidded.platform.mixin;

import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.8.9 (Feather names): a message displayed in the chat, read by modules as an incoming chat packet. */
@Mixin(ChatGui.class)
public abstract class ChatInMixin {
    // the full signature: addMessage has private overloads, and without it the hook would catch them all (a message counts once)
    @Inject(method = "addMessage(Lnet/minecraft/text/Text;)V", at = @At("HEAD"))
    private void skidded$received(Text message, CallbackInfo ci) {
        Platform.chatReceived(message.getString());
    }
}
