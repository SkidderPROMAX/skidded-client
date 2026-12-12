package skidded.platform.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.SmokeMarker;
import skidded.platform.render.PoseStackRenderer2D;

/** Mixin propre à 1.16.5 (noms Mojang) : un mixin ne se partage jamais entre familles de versions. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    @Inject(method = "init", at = @At("TAIL"))
    private void skidded$menu(CallbackInfo ci) {
        SmokeMarker.menuReached();
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$render(PoseStack pose, int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        if (SmokeMarker.drawing()) SmokeMarker.screenRendered(new PoseStackRenderer2D(pose));
    }
}
