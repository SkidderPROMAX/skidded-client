package skidded.platform.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.platform.Platform;

/**
 * Mixin specific to 1.20.4 (Mojang names): the local player's body model is replaced by the cosmetics avatar. Only the main
 * renderToBuffer call is redirected: the layers (armor, cape, held item, elytra) are still drawn by the game, into the same
 * vertex consumer (the player's skin), with the same light, overlay and color.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class AvatarMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Unique
    private static LivingEntity skidded$entity;
    @Unique
    private static float skidded$partial;

    @Inject(method = RENDER, at = @At("HEAD"))
    private void skidded$capture(LivingEntity entity, float yaw, float partial, PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        skidded$entity = entity;
        skidded$partial = partial;
    }

    // the static reference must not keep the last entity, and through it the left world, alive at the title screen
    @Inject(method = RENDER, at = @At("RETURN"))
    private void skidded$release(LivingEntity entity, float yaw, float partial, PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        skidded$entity = null;
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"))
    private void skidded$avatar(EntityModel<?> model, PoseStack poseStack, VertexConsumer out, int light, int overlay, float r, float g, float b, float a) {
        Avatar avatar = local(skidded$entity, skidded$partial);
        if (avatar == null) {
            model.renderToBuffer(poseStack, out, light, overlay, r, g, b, a);
            return;
        }
        PoseStack.Pose pose = poseStack.last();
        float[] p = avatar.pos, n = avatar.nrm, uv = avatar.mesh.uv;
        float k = 1f / 16f;
        // avatar space (pixels, Y up, feet at 0, facing +Z) to vanilla model space (Y down, top of the body at 0, facing -Z)
        for (int v = 0, count = avatar.quads() * 4; v < count; v++) {
            int o = v * 3;
            out.vertex(pose.pose(), p[o] * k, (24f - p[o + 1]) * k, -p[o + 2] * k).color(r, g, b, a).uv(uv[v * 2], uv[v * 2 + 1])
                    .overlayCoords(overlay).uv2(light).normal(pose.normal(), n[o], -n[o + 1], -n[o + 2]).endVertex();
        }
    }

    @Unique
    private static Avatar local(LivingEntity e, float pt) {
        Minecraft mc = Minecraft.getInstance();
        if (e == null || e != mc.player) return null;
        AvatarState a = Platform.avatarState();
        a.slim = e instanceof AbstractClientPlayer && ((AbstractClientPlayer) e).getSkin().model() == PlayerSkin.Model.SLIM;
        a.limbSwing = e.walkAnimation.position(pt);
        a.limbSwingAmount = e.walkAnimation.speed(pt);
        a.bodyYaw = Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot);
        a.headYaw = Mth.rotLerp(pt, e.yHeadRotO, e.yHeadRot);
        a.headPitch = Mth.lerp(pt, e.xRotO, e.getXRot());
        a.sneaking = e.isCrouching();
        a.swimming = e.getPose() == Pose.SWIMMING;
        a.gliding = e.isFallFlying();
        a.inWater = e.isInWater();
        a.usingItem = e.isUsingItem();
        return Platform.avatar(a);
    }
}
