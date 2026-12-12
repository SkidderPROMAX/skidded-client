package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityVelocityS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.core.net.VelocityPacket;
import skidded.platform.Platform;

/** Mixin propre à 1.8.9 (noms Feather) : la vélocité que le serveur impose au joueur local (coup reçu), lisible et modifiable par les modules. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class VelocityMixin {
    @Inject(method = "handleEntityVelocity", at = @At("HEAD"), cancellable = true)
    private void skidded$velocity(EntityVelocityS2CPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // le paquet passe ici deux fois : sur le fil réseau (le jeu le remet alors en file) puis sur le fil principal, le seul qui compte
        if (!mc.isOnSameThread() || mc.player == null || packet.getId() != mc.player.getNetworkId()) return;
        VelocityPacket velocity = new VelocityPacket(packet.getVelocityX() / 8000.0, packet.getVelocityY() / 8000.0, packet.getVelocityZ() / 8000.0);
        int action = Platform.velocity(velocity);
        if (action == Platform.VELOCITY_KEEP) return;
        ci.cancel();
        if (action == Platform.VELOCITY_REPLACE) {
            mc.player.velocityX = velocity.x();
            mc.player.velocityY = velocity.y();
            mc.player.velocityZ = velocity.z();
        }
    }
}
