package skidded.platform.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin propre à 1.21.11 (noms Mojang) : une ligne tapée par le joueur, avant l'envoi ; une commande « .nom » est traitée ici et ne part pas au serveur. */
@Mixin(ClientPacketListener.class)
public abstract class ChatSendMixin {
    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void skidded$chat(String message, CallbackInfo ci) {
        if (Platform.command(message)) ci.cancel();
    }
}
