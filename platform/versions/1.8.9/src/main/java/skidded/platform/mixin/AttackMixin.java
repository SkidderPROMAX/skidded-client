package skidded.platform.mixin;

import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.8.9 (Feather names): the local player attacks an entity (click or module); a module can cancel the attack. */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class AttackMixin {
    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    private void skidded$attack(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (Platform.attack(target.getNetworkId())) ci.cancel();
    }
}
