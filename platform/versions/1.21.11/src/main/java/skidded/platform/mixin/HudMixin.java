package skidded.platform.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;
import skidded.platform.render.GuiGraphicsRenderer2D;

/** Mixin specific to 1.21.11 (Mojang names): end of the game HUD drawing, modules draw on top with the version's renderer. */
@Mixin(Gui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$hud(GuiGraphics graphics, DeltaTracker tickDelta, CallbackInfo ci) {
        Platform.render2D(new GuiGraphicsRenderer2D(graphics));
    }
}
