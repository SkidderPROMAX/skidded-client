package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.core.net.VelocityPacket;
import skidded.platform.Platform;

/** Mixin propre à 1.21.11 (noms Mojang) : la vélocité que le serveur impose au joueur local (coup reçu), lisible et modifiable par les modules. */
@Mixin(ClientPacketListener.class)
public abstract class VelocityMixin {
    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"), cancellable = true)
    private void skidded$velocity(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // le paquet passe ici deux fois : sur le fil réseau (le jeu le remet alors en file) puis sur le fil principal, le seul qui compte
        if (!mc.isSameThread() || mc.player == null || packet.getId() != mc.player.getId()) return;
        Vec3 movement = packet.getMovement();
        VelocityPacket velocity = new VelocityPacket(movement.x, movement.y, movement.z);
        int action = Platform.velocity(velocity);
        if (action == Platform.VELOCITY_KEEP) return;
        ci.cancel();
        if (action == Platform.VELOCITY_REPLACE) mc.player.lerpMotion(new Vec3(velocity.x(), velocity.y(), velocity.z()));
    }
}
