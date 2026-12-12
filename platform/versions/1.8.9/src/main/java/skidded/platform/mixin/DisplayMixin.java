package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;

/** Mixin specific to 1.8.9 (Feather names): just before the buffer swap, the window image is complete. */
@Mixin(Minecraft.class)
public abstract class DisplayMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void skidded$frameEnd(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        // normal game shutdown (closing the sound and the window): halt causes a native crash under LWJGL
        if (SmokeMarker.frameEnd(mc.width, mc.height)) mc.stop();
    }
}
