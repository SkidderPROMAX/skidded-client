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

/** Mixin specific to 1.8.9 (Feather names): the velocity the server imposes on the local player (hit received), readable and modifiable by modules. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class VelocityMixin {
    @Inject(method = "handleEntityVelocity", at = @At("HEAD"), cancellable = true)
    private void skidded$velocity(EntityVelocityS2CPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // the packet passes here twice: on the network thread (the game then re-queues it) then on the main thread, the only one that counts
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
