package meteordevelopment.meteorclient.systems.modules.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerModelType;
import org.jspecify.annotations.Nullable;
import skidded.core.cosmetics.Anim;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.core.cosmetics.GeoMesh;
import skidded.core.cosmetics.Geometry;
import skidded.core.cosmetics.Issue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


/**
 * The Skidded 3D avatar and its emotes on 26.2, the same model and animations as the Cosmetics module of the other versions
 * (skidded.core.cosmetics, compiled into this jar). Client-side only: other players still see the normal skin.
 */
public class CustomModel extends Module {
    public enum Emote { Wave, Cheer, Clap, Headbang, Robot, Shuffle, Bow }

    private static final String MODEL = "steve_grotesque_hd";

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Emote> emote = sgGeneral.add(new EnumSetting.Builder<Emote>()
        .name("emote")
        .description("The emote the emote key plays.")
        .defaultValue(Emote.Wave)
        .build()
    );

    private final Setting<Keybind> emoteKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("emote-key")
        .description("Plays the selected emote.")
        .defaultValue(Keybind.none())
        .action(() -> play(emote.get()))
        .build()
    );

    /** [0] classic skin, [1] slim arms. */
    private final @Nullable Avatar[] avatars = new Avatar[2];
    private final List<Anim> anims = new ArrayList<>();
    private final AvatarState state = new AvatarState();
    private long lastFrame;
    private boolean broken;

    public CustomModel() {
        super(Categories.Cosmetics, "custom-model", "Your player becomes the Skidded 3D avatar wearing your skin, with emotes. Only you see it.");
    }

    @Override
    public void onActivate() {
        if (!load()) toggle();
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WTable table = theme.table();
        Emote[] all = Emote.values();
        for (int i = 0; i < all.length; i++) {
            Emote e = all[i];
            WButton b = table.add(theme.button(e.name())).expandX().widget();
            b.action = () -> play(e);
            if (i % 4 == 3) table.row();
        }
        WButton stop = table.add(theme.button("Stop")).expandX().widget();
        stop.action = this::stop;
        return table;
    }

    public void play(Emote e) {
        if (!isActive()) {
            info("Turn custom-model on first.");
            return;
        }
        String name = e.name().toLowerCase(Locale.ROOT);
        for (Anim a : anims) {
            if (!a.name.equals(name)) continue;
            for (Avatar av : avatars) {
                if (av != null) av.play(a);   // both variants: a skin change mid-emote keeps the emote
            }
            return;
        }
        error("Emote " + name + " is missing from the jar.");
    }

    public void stop() {
        for (Avatar av : avatars) {
            if (av != null) av.stop();
        }
    }

    private boolean load() {
        if (avatars[0] != null) return true;
        if (broken) {
            error("The avatar failed earlier this session, see the log.");
            return false;
        }
        try {
            for (int v = 0; v < 2; v++) {
                String text = resource("model/" + MODEL + (v == 1 ? "_slim" : "") + ".geo.json");
                if (text == null) continue;
                Geometry.Result geo = Geometry.parse(text);
                log(geo.issues);
                if (geo.geometry != null) avatars[v] = new Avatar(GeoMesh.build(geo.geometry, 0));
            }
            Avatar base = avatars[0];
            if (base == null) {
                error("The avatar model is missing from the jar.");
                return false;
            }
            anims.clear();
            for (String name : Anim.builtIn()) {
                String text = resource("anims/" + name + ".anim.json");
                List<Issue> issues = new ArrayList<>();
                Anim a = text == null ? null : Anim.parse(text, base.mesh.boneNames, issues);
                log(issues);
                if (a != null) anims.add(a);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            MeteorClient.LOG.error("Custom model: cannot load the avatar", e);
            error("Cannot load the avatar: " + e);
            avatars[0] = avatars[1] = null;
            return false;
        }
    }

    private static @Nullable String resource(String path) throws IOException {
        try (InputStream in = CustomModel.class.getResourceAsStream("/skidded/cosmetics/" + path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void log(List<Issue> issues) {
        for (Issue i : issues) MeteorClient.LOG.warn("Custom model: {}", i);
    }

    // --- render (render thread), called by LivingEntityRendererMixin

    /** The avatar to draw instead of this render state's model, or null for the vanilla model (not the local player, module off). */
    public static @Nullable Avatar avatarFor(Object renderState) {
        if (!(renderState instanceof AvatarRenderState s) || MeteorClient.mc.player == null || s.id != MeteorClient.mc.player.getId()) return null;
        CustomModel m = Modules.get().get(CustomModel.class);
        if (m == null || !m.isActive() || m.broken) return null;
        try {
            return m.pose(s);
        } catch (RuntimeException e) {   // the vanilla model comes back for the session instead of a crash every frame
            m.broken = true;
            MeteorClient.LOG.error("Custom model switched off", e);
            return null;
        }
    }

    private @Nullable Avatar pose(AvatarRenderState s) {
        AvatarState a = state;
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
        Avatar avatar = avatars[a.slim && avatars[1] != null ? 1 : 0];
        if (avatar == null) return null;
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min((now - lastFrame) / 1e9f, 0.25f);
        lastFrame = now;
        avatar.blend(0.15f, 0.2f, "ease_in_out");   // the Cosmetics schema defaults of the other versions
        avatar.update(a, dt);
        return avatar;
    }

    /**
     * Avatar space (pixels, Y up, feet at 0, facing +Z) to the model space the pose stack expects (sixteenths of a block, Y down,
     * the top of the body at 0, facing -Z): x' = x, y' = 24 - y, z' = -z. A rotation (determinant +1): the winding is kept.
     */
    public static void emit(Avatar a, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color) {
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
