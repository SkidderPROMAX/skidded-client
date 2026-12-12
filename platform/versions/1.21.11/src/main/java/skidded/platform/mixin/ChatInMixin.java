package skidded.platform.mixin;

import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.21.11 (Mojang names): a message displayed in the chat, read by modules as an incoming chat packet. */
@Mixin(ChatComponent.class)
public abstract class ChatInMixin {
    // the full signature: addMessage has private overloads, and without it the hook would catch them all (a message counts once)
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V", at = @At("HEAD"))
    private void skidded$received(Component message, MessageSignature signature, GuiMessageTag tag, CallbackInfo ci) {
        Platform.chatReceived(message.getString());
    }
}
