package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;

/** Mixin propre à 1.8.9 (noms Feather) : juste avant l'échange des tampons, l'image de la fenêtre est complète. */
@Mixin(Minecraft.class)
public abstract class DisplayMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void skidded$frameEnd(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        // arret normal du jeu (fermeture du son et de la fenetre) : halt provoque un plantage natif sous LWJGL
        if (SmokeMarker.frameEnd(mc.width, mc.height)) mc.stop();
    }
}
