package skidded.core.cosmetics;

import skidded.core.model.Mat4;

/**
 * The posed avatar of the local player: base locomotion read from the game (walk swing, head, sneak), an emote blended on top,
 * then CPU skinning of the mesh into {@link #pos} and {@link #nrm}. One rigid bone per vertex: a cube moves with its bone. Render
 * thread only, no allocation per frame. Model space: pixels, Y up, feet at 0, facing +Z, the avatar's left on +X.
 *
 * <p>The version code turns the output into its own vertices: {@link #quads()} quads of 4 vertices each (pos, nrm, uv of the mesh).
 */
public final class Avatar {
    private static final float DEG = (float) (Math.PI / 180.0);
    /** Above this walk amplitude (or while sneaking) an emote fades out: an emote never fights the player's movement. */
    private static final float MOVE_CANCEL = 0.15f;

    public final GeoMesh mesh;
    /** Skinned positions and normals, same layout as the mesh. */
    public final float[] pos;
    public final float[] nrm;
    private final int n;
    private final float[] local;
    private final float[] world;
    private final float[] emoteRot;
    private final boolean[] animated;
    private final float[] hipsPos = new float[3];
    private final float[] tmp = new float[16];
    private final float[] tmp2 = new float[16];
    private final float[] tmp3 = new float[16];
    private final float[] one = {1f, 1f, 1f};
    private final float[] q = new float[4];
    private final float[] t = new float[3];
    private final int head, chest, spine, hips;
    private final int armL, armR, forearmL, forearmR, thighL, thighR, shinL, shinR;

    private Anim emote;
    private float emoteTime;
    private float weight;
    private boolean stopping;
    private float blendIn = 0.15f, blendOut = 0.2f;
    private String easing = "ease_in_out";

    public Avatar(GeoMesh mesh) {
        this.mesh = mesh;
        this.n = mesh.boneNames.length;
        pos = new float[mesh.pos.length];
        nrm = new float[mesh.nrm.length];
        local = new float[n * 4];
        world = new float[n * 16];
        emoteRot = new float[n * 4];
        animated = new boolean[n];
        head = bone("head");
        chest = bone("chest");
        spine = bone("spine");
        hips = bone("hips");
        armL = bone("arm.L");
        armR = bone("arm.R");
        forearmL = bone("forearm.L");
        forearmR = bone("forearm.R");
        thighL = bone("thigh.L");
        thighR = bone("thigh.R");
        shinL = bone("shin.L");
        shinR = bone("shin.R");
    }

    private int bone(String name) {
        for (int i = 0; i < n; i++) {
            if (mesh.boneNames[i].equals(name)) return i;
        }
        return -1;
    }

    public int quads() {
        return mesh.vertexCount / 4;
    }

    /** Fade times (seconds) and easing of the emote transitions (emotes/blend_in, blend_out, easing). */
    public void blend(float in, float out, String easing) {
        blendIn = in;
        blendOut = out;
        this.easing = easing;
    }

    public void play(Anim a) {
        emote = a;
        emoteTime = 0f;
        stopping = false;
    }

    /** Fades the current emote out (no jump: the pose returns to the locomotion over blend_out). */
    public void stop() {
        if (emote != null) stopping = true;
    }

    /** The emote being played (or fading out), null if none. */
    public Anim emote() {
        return emote;
    }

    /** Advances by dt seconds, poses the bones from the player's state and the emote, then skins the mesh. */
    public void update(AvatarState s, float dt) {
        locomotion(s);
        if (emote != null) {
            if (s.limbSwingAmount > MOVE_CANCEL || s.sneaking || s.swimming || s.gliding) stopping = true;
            emoteTime += dt;
            float frame = emoteTime * Anim.FPS;
            if (!emote.loop && frame >= emote.length) stopping = true;
            if (emote.loop) frame %= emote.length;
            weight = stopping ? weight - dt / Math.max(blendOut, 1e-3f) : weight + dt / Math.max(blendIn, 1e-3f);
            if (stopping && weight <= 0f) {   // only a fade-out ends it: a first frame with dt = 0 leaves the weight at 0
                emote = null;
                weight = 0f;
            } else {
                weight = Math.max(0f, Math.min(1f, weight));
                float w = ease(weight, easing);
                boolean movesHips = emote.sample(Math.min(frame, emote.length), emoteRot, animated, hipsPos);
                for (int b = 0; b < n; b++) {
                    if (animated[b]) Mat4.slerp(local, b * 4, local, b * 4, emoteRot, b * 4, w);
                }
                if (movesHips && hips >= 0) {
                    for (int a = 0; a < 3; a++) {
                        float rest = mesh.bonePivot[hips * 3 + a];
                        hipsPos[a] = rest + (hipsPos[a] - rest) * w;
                    }
                } else {
                    copyRest(hipsPos);
                }
            }
        }
        if (emote == null) copyRest(hipsPos);
        pose();
        skin();
    }

    private void copyRest(float[] out) {
        if (hips >= 0) System.arraycopy(mesh.bonePivot, hips * 3, out, 0, 3);
    }

    /** The game's own movement, in the rig's terms: arms and legs swing, knees bend, the head looks, the back bends when sneaking. */
    private void locomotion(AvatarState s) {
        for (int b = 0; b < n; b++) {
            local[b * 4] = local[b * 4 + 1] = local[b * 4 + 2] = 0f;
            local[b * 4 + 3] = 1f;
        }
        float p = s.limbSwing * 0.6662f;
        float a = Math.min(s.limbSwingAmount, 1f);
        float c = (float) Math.cos(p);
        float sn = (float) Math.sin(p);
        set(armL, -c * a, 0, 0);
        set(armR, c * a, 0, 0);
        set(forearmL, -Math.max(0f, c) * a * 0.6f, 0, 0);
        set(forearmR, -Math.max(0f, -c) * a * 0.6f, 0, 0);
        set(thighL, c * 1.4f * a, 0, 0);
        set(thighR, -c * 1.4f * a, 0, 0);
        set(shinL, (0.5f + 0.5f * sn) * a * 0.9f, 0, 0);
        set(shinR, (0.5f - 0.5f * sn) * a * 0.9f, 0, 0);
        float yaw = wrap(s.headYaw - s.bodyYaw);
        set(head, s.headPitch * DEG, -yaw * DEG, 0);
        if (s.sneaking) set(spine, 25f * DEG, 0, 0);
    }

    private void set(int b, float x, float y, float z) {
        if (b < 0) return;
        Mat4.fromEulerZyx(local, b * 4, x, y, z);
    }

    private static float wrap(float deg) {
        deg %= 360f;
        if (deg >= 180f) deg -= 360f;
        if (deg < -180f) deg += 360f;
        return deg;
    }

    /** World matrix of each bone: W = W(parent) * T(pivot) * R * T(-pivot); the hips may also be moved by the emote. */
    private void pose() {
        for (int b = 0; b < n; b++) {
            float px = mesh.bonePivot[b * 3], py = mesh.bonePivot[b * 3 + 1], pz = mesh.bonePivot[b * 3 + 2];
            if (b == hips) {
                t[0] = hipsPos[0];
                t[1] = hipsPos[1];
                t[2] = hipsPos[2];
            } else {
                t[0] = px;
                t[1] = py;
                t[2] = pz;
            }
            System.arraycopy(local, b * 4, q, 0, 4);
            Mat4.fromTrs(tmp, 0, t, 0, q, 0, one, 0);
            Mat4.identity(tmp2, 0);
            tmp2[12] = -px;
            tmp2[13] = -py;
            tmp2[14] = -pz;
            int parent = mesh.boneParent[b];
            if (parent < 0) {
                Mat4.mul(world, b * 16, tmp, 0, tmp2, 0);
            } else {
                Mat4.mul(tmp3, 0, tmp, 0, tmp2, 0);
                Mat4.mul(world, b * 16, world, parent * 16, tmp3, 0);
            }
        }
    }

    private void skin() {
        float[] src = mesh.pos, sn = mesh.nrm;
        for (int v = 0; v < mesh.vertexCount; v++) {
            int m = mesh.bone[v] * 16;
            int o = v * 3;
            float x = src[o], y = src[o + 1], z = src[o + 2];
            pos[o] = world[m] * x + world[m + 4] * y + world[m + 8] * z + world[m + 12];
            pos[o + 1] = world[m + 1] * x + world[m + 5] * y + world[m + 9] * z + world[m + 13];
            pos[o + 2] = world[m + 2] * x + world[m + 6] * y + world[m + 10] * z + world[m + 14];
            x = sn[o];
            y = sn[o + 1];
            z = sn[o + 2];
            nrm[o] = world[m] * x + world[m + 4] * y + world[m + 8] * z;
            nrm[o + 1] = world[m + 1] * x + world[m + 5] * y + world[m + 9] * z;
            nrm[o + 2] = world[m + 2] * x + world[m + 6] * y + world[m + 10] * z;
        }
    }

    /** World matrix of a bone (column-major, model pixels), for tests and attachments. */
    public void boneMatrix(String name, float[] out) {
        int b = bone(name);
        if (b < 0) Mat4.identity(out, 0);
        else System.arraycopy(world, b * 16, out, 0, 16);
    }

    /** The emotes/easing curves; unknown names fall back to linear. */
    static float ease(float x, String kind) {
        switch (kind) {
            case "ease_in":
                return x * x;
            case "ease_out":
                return 1f - (1f - x) * (1f - x);
            case "ease_in_out":
                return x < 0.5f ? 2f * x * x : 1f - 2f * (1f - x) * (1f - x);
            case "smoothstep":
                return x * x * (3f - 2f * x);
            case "expo_out":
                return x >= 1f ? 1f : 1f - (float) Math.pow(2, -10 * x);
            case "back_out": {
                float c1 = 1.70158f, c3 = c1 + 1f, y = x - 1f;
                return 1f + c3 * y * y * y + c1 * y * y;
            }
            default:
                return x;
        }
    }
}
