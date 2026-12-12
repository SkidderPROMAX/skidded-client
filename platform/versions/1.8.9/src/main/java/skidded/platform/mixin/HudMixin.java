package skidded.platform.mixin;

import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;
import skidded.platform.render.LegacyRenderer2D;

/** Mixin propre à 1.8.9 (noms Feather) : fin du dessin du HUD du jeu, les modules dessinent par-dessus avec le moteur de rendu de la version. */
@Mixin(GameGui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$hud(float tickDelta, CallbackInfo ci) {
        Platform.render2D(new LegacyRenderer2D());
    }
}
