package skidded.platform.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.16.5 (Mojang names): a line typed by the player, before sending; a ".name" command is handled here and does not go to the server. */
@Mixin(LocalPlayer.class)
public abstract class ChatSendMixin {
    @Inject(method = "chat", at = @At("HEAD"), cancellable = true)
    private void skidded$chat(String message, CallbackInfo ci) {
        if (Platform.command(message)) ci.cancel();
    }
}
