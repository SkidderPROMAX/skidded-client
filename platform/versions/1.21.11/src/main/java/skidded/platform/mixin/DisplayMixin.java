package skidded.platform.mixin;

import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;

/** Mixin propre à 1.21.11 (noms Mojang) : juste avant l'échange des tampons, l'image de la fenêtre est complète. */
@Mixin(Window.class)
public abstract class DisplayMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void skidded$frameEnd(TracyFrameCapture capture, CallbackInfo ci) {
        Window window = (Window) (Object) this;
        // arret normal du jeu (fermeture du son et de la fenetre) : halt provoque un plantage natif sous LWJGL 3
        if (SmokeMarker.frameEnd(window.getWidth(), window.getHeight())) Minecraft.getInstance().stop();
    }
}
