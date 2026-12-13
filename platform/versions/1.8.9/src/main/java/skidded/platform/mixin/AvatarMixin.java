package skidded.platform.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.platform.Platform;

/**
 * Mixin specific to 1.8.9 (Feather names): the local player's body model is replaced by the cosmetics avatar. Only the main
 * Model.render call is redirected: the texture (the player's skin), color, blend and overlay are the ones the game set up for it, and
 * the layers (armor, cape, held item) are still drawn by the game.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class AvatarMixin {
    @Redirect(method = "renderModel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"))
    private void skidded$avatar(Model model, Entity entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch, float scale) {
        Avatar avatar = local(entity, limbSwing, limbSwingAmount, headYaw, headPitch);
        if (avatar == null) {
            model.render(entity, limbSwing, limbSwingAmount, age, headYaw, headPitch, scale);
            return;
        }
        float[] p = avatar.pos, n = avatar.nrm, uv = avatar.mesh.uv;
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder b = tesselator.getBuffer();
        b.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX_NORMAL);
        // avatar space (pixels, Y up, feet at 0, facing +Z) to vanilla model space (Y down, top of the body at 0, facing -Z)
        for (int v = 0, count = avatar.quads() * 4; v < count; v++) {
            int o = v * 3;
            // normal() here truncates each component to an int before scaling ((int) x * 127): any rotated normal would become 0 and
            // the part would only get the ambient light. It only advances the element; postNormal (x * 127, correct) fills the quad.
            b.vertex(p[o] * scale, (24f - p[o + 1]) * scale, -p[o + 2] * scale).texture(uv[v * 2], uv[v * 2 + 1]).normal(0f, 0f, 0f).nextVertex();
            if ((v & 3) == 3) b.postNormal(n[o], -n[o + 1], -n[o + 2]);   // the 4 vertices of a face share its normal (rigid bones)
        }
        tesselator.end();
    }

    @Unique
    private static Avatar local(Entity e, float limbSwing, float limbSwingAmount, float headYaw, float headPitch) {
        Minecraft mc = Minecraft.getInstance();
        if (e == null || e != mc.player) return null;
        AvatarState a = Platform.avatarState();
        a.slim = "slim".equals(((ClientPlayerEntity) e).getModelType());
        a.limbSwing = limbSwing;
        a.limbSwingAmount = limbSwingAmount;
        a.bodyYaw = 0f;                 // the game passes the head's yaw relative to the body
        a.headYaw = headYaw;
        a.headPitch = headPitch;
        a.sneaking = e.isSneaking();
        a.inWater = e.isInWater();
        a.usingItem = mc.player.getItemInUse() != null;
        return Platform.avatar(a);
    }
}
