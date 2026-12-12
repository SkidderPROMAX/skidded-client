package skidded.platform.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.21.11 (Mojang names): the local player attacks an entity (click or module); a module can cancel the attack. */
@Mixin(MultiPlayerGameMode.class)
public abstract class AttackMixin {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void skidded$attack(Player player, Entity target, CallbackInfo ci) {
        if (Platform.attack(target.getId())) ci.cancel();
    }
}
