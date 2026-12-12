package skidded.platform.mixin;

import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin propre à 1.8.9 (noms Feather) : le joueur local attaque une entité (clic ou module) ; un module peut annuler l'attaque. */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class AttackMixin {
    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    private void skidded$attack(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (Platform.attack(target.getNetworkId())) ci.cancel();
    }
}
