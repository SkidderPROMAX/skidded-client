package skidded.platform.mixin;

import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;

/** Mixin specific to 1.21.11 (Mojang names): just before the buffer swap, the window image is complete. */
@Mixin(Window.class)
public abstract class DisplayMixin {
    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void skidded$frameEnd(TracyFrameCapture capture, CallbackInfo ci) {
        Window window = (Window) (Object) this;
        // normal game shutdown (closing the sound and the window): halt causes a native crash under LWJGL 3
        if (SmokeMarker.frameEnd(window.getWidth(), window.getHeight())) Minecraft.getInstance().stop();
    }
}
