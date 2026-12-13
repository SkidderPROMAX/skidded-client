package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;

/** Mixin specific to 1.21.11 (Mojang names): a client tick has finished. */
@Mixin(Minecraft.class)
public abstract class TickMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void skidded$tick(CallbackInfo ci) {
        Platform.tick();
        skidded.platform.gui.ClickGuiScreen.tick((Minecraft) (Object) this);
        skidded.platform.dev.WorldShot.tick((Minecraft) (Object) this);
    }
}
