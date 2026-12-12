package skidded.platform.mixin;

import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.8.9 (Feather names): a line typed by the player, before sending; a ".name" command is handled here and does not go to the server. */
@Mixin(LocalClientPlayerEntity.class)
public abstract class ChatSendMixin {
    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void skidded$chat(String message, CallbackInfo ci) {
        if (Platform.command(message)) ci.cancel();
    }
}
