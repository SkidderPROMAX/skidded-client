package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.core.net.VelocityPacket;
import skidded.platform.Platform;

/** Mixin specific to 1.16.5 (Mojang names): the velocity the server imposes on the local player (hit received), readable and modifiable by modules. */
@Mixin(ClientPacketListener.class)
public abstract class VelocityMixin {
    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"), cancellable = true)
    private void skidded$velocity(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // the packet passes here twice: on the network thread (the game then re-queues it) then on the main thread, the only one that counts
        if (!mc.isSameThread() || mc.player == null || packet.getId() != mc.player.getId()) return;
        VelocityPacket velocity = new VelocityPacket(packet.getXa() / 8000.0, packet.getYa() / 8000.0, packet.getZa() / 8000.0);
        int action = Platform.velocity(velocity);
        if (action == Platform.VELOCITY_KEEP) return;
        ci.cancel();
        if (action == Platform.VELOCITY_REPLACE) mc.player.lerpMotion(velocity.x(), velocity.y(), velocity.z());
    }
}
