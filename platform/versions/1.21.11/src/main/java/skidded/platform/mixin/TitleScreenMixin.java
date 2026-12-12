package skidded.platform.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;
import skidded.platform.render.GuiGraphicsRenderer2D;

/** Mixin propre à 1.21.11 (noms Mojang) : un mixin ne se partage jamais entre familles de versions. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    @Inject(method = "init", at = @At("TAIL"))
    private void skidded$menu(CallbackInfo ci) {
        SmokeMarker.menuReached();
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$render(GuiGraphics graphics, int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        if (SmokeMarker.drawing()) SmokeMarker.screenRendered(new GuiGraphicsRenderer2D(graphics));
    }
}
