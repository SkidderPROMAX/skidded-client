package skidded.platform.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.16.1 (Mojang names): a message displayed in the chat, read by modules as an incoming chat packet. */
@Mixin(ChatComponent.class)
public abstract class ChatInMixin {
    // the full signature: addMessage has private overloads, and without it the hook would catch them all (a message counts once)
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void skidded$received(Component message, CallbackInfo ci) {
        Platform.chatReceived(message.getString());
    }
}
