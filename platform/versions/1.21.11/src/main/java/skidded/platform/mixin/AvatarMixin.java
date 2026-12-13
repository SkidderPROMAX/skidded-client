package skidded.platform.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.player.PlayerModelType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.platform.Platform;

/**
 * Mixin specific to 1.21.11 (Mojang names): the local player's body model is replaced by the cosmetics avatar. Only the main
 * model call is redirected: the layers (armor, cape, held item, elytra) are still submitted by the game. The avatar is drawn with the
 * same render type (the player's skin), light, overlay and tint as the vanilla model would have been.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class AvatarMixin {
    @Redirect(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;"
                    + "Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/"
                    + "renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"))
    private <S> void skidded$avatar(SubmitNodeCollector collector, Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
            int light, int overlay, int color, TextureAtlasSprite sprite, int outline, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        Avatar avatar = local(state);
        if (avatar == null) {
            collector.submitModel(model, state, poseStack, renderType, light, overlay, color, sprite, outline, crumbling);
            return;
        }
        collector.submitCustomGeometry(poseStack, renderType, (pose, out) -> emit(avatar, pose, out, light, overlay, color));
    }

    private static Avatar local(Object state) {
        Minecraft mc = Minecraft.getInstance();
        if (!(state instanceof AvatarRenderState) || mc.player == null || ((AvatarRenderState) state).id != mc.player.getId()) return null;
        AvatarRenderState s = (AvatarRenderState) state;
        AvatarState a = Platform.avatarState();
        a.slim = s.skin != null && s.skin.model() == PlayerModelType.SLIM;
        a.limbSwing = s.walkAnimationPos;
        a.limbSwingAmount = s.walkAnimationSpeed;
        a.bodyYaw = 0f;                 // yRot is already the head's yaw relative to the body
        a.headYaw = s.yRot;
        a.headPitch = s.xRot;
        a.sneaking = s.isCrouching;
        a.swimming = s.isVisuallySwimming;
        a.gliding = s.isFallFlying;
        a.inWater = s.isInWater;
        a.usingItem = s.isUsingItem;
        return Platform.avatar(a);
    }

    /**
     * Avatar space (pixels, Y up, feet at 0, facing +Z) to the model space the pose stack expects at this point (sixteenths of a block,
     * Y down, the top of the body at 0, facing -Z): x' = x, y' = 24 - y, z' = -z. A rotation (determinant +1): the winding is kept.
     */
    private static void emit(Avatar a, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color) {
        float[] p = a.pos, n = a.nrm, uv = a.mesh.uv;
        float k = 1f / 16f;
        for (int v = 0, count = a.quads() * 4; v < count; v++) {
            int o = v * 3;
            out.addVertex(pose, p[o] * k, (24f - p[o + 1]) * k, -p[o + 2] * k)
                    .setColor(color)
                    .setUv(uv[v * 2], uv[v * 2 + 1])
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, n[o], -n[o + 1], -n[o + 2]);
        }
    }
}
