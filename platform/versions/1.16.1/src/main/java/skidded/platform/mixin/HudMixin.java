package skidded.platform.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;
import skidded.platform.render.PoseStackRenderer2D;

/** Mixin propre à 1.16.1 (noms Mojang) : fin du dessin du HUD du jeu, les modules dessinent par-dessus avec le moteur de rendu de la version. */
@Mixin(Gui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$hud(PoseStack pose, float tickDelta, CallbackInfo ci) {
        Platform.render2D(new PoseStackRenderer2D(pose));
    }
}
