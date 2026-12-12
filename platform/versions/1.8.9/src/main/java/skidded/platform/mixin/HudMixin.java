package skidded.platform.mixin;

import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.platform.Platform;
import skidded.platform.render.LegacyRenderer2D;

/** Mixin specific to 1.8.9 (Feather names): end of the game HUD drawing, modules draw on top with the version's renderer. */
@Mixin(GameGui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void skidded$hud(float tickDelta, CallbackInfo ci) {
        Platform.render2D(new LegacyRenderer2D());
    }
}
