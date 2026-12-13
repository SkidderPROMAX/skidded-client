package skidded.core.cosmetics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import skidded.core.json.Json;
import skidded.core.model.Mat4;

/**
 * A skidded-anim/1 animation (tools/cosmetics/convert.py and emotes.py write them): per bone, rotation keys (x, y, z, w quaternion,
 * local to the bone, relative to the rest pose) and, for "hips" only, position keys (absolute, model pixels). 30 frames per second.
 * Between two keys: slerp for rotations, linear for positions; before the first and after the last key, the key itself.
 */
public final class Anim {
    public static final String FORMAT = "skidded-anim/1";
    public static final int FPS = 30;

    public final String name;
    public final int length;
    public final boolean loop;
    /** Per rig bone (index of the geometry's bones): frames and quaternions of its rotation track, null if not animated. */
    final int[][] rotFrames;
    final float[][] rotKeys;
    /** Position track of the hips: frames and x, y, z; null if the hips do not move. */
    final int[] posFrames;
    final float[] posKeys;
    final int hips;

    private Anim(String name, int length, boolean loop, int[][] rotFrames, float[][] rotKeys, int[] posFrames, float[] posKeys, int hips) {
        this.name = name;
        this.length = length;
        this.loop = loop;
        this.rotFrames = rotFrames;
        this.rotKeys = rotKeys;
        this.posFrames = posFrames;
        this.posKeys = posKeys;
        this.hips = hips;
    }

    /** Seconds. */
    public float duration() {
        return length / (float) FPS;
    }

    /**
     * Reads a file against the bones of a geometry (the rig's names); null with the reasons in issues if the file is invalid.
     * A bone the model does not have is an error: an animation is written for the frozen rig.
     */
    public static Anim parse(String text, String[] boneNames, List<Issue> issues) {
        Object parsed;
        try {
            parsed = Json.parse(text);
        } catch (IllegalArgumentException e) {
            issues.add(new Issue(true, "", "JSON invalide : " + e.getMessage()));
            return null;
        }
        Map<String, Object> root = Json.obj(parsed);
        int before = issues.size();
        if (!FORMAT.equals(root.get("format"))) issues.add(new Issue(true, "format", "attendu \"" + FORMAT + "\""));
        if (Json.num(root.get("fps"), -1) != FPS) issues.add(new Issue(true, "fps", "attendu " + FPS));
        double len = Json.num(root.get("length"), -1);
        if (len < 1 || len != Math.rint(len) || len > FPS * 60) issues.add(new Issue(true, "length", "attendu un entier entre 1 et " + FPS * 60));
        Object nameValue = root.get("name");
        String name = nameValue instanceof String ? (String) nameValue : "";
        if (!name.matches("[a-z0-9_]+")) issues.add(new Issue(true, "name", "attendu snake_case"));
        int length = (int) Math.max(1, len);
        int n = boneNames.length;
        int[][] rotFrames = new int[n][];
        float[][] rotKeys = new float[n][];
        int[] posFrames = null;
        float[] posKeys = null;
        int hips = -1;
        for (int i = 0; i < n; i++) {
            if ("hips".equals(boneNames[i])) hips = i;
        }
        for (Map.Entry<String, Object> e : Json.obj(root.get("bones")).entrySet()) {
            int b = -1;
            for (int i = 0; i < n; i++) {
                if (boneNames[i].equals(e.getKey())) b = i;
            }
            if (b < 0) {
                issues.add(new Issue(true, "bones/" + e.getKey(), "os absent du modele"));
                continue;
            }
            Map<String, Object> tracks = Json.obj(e.getValue());
            List<Object> rot = Json.arr(tracks.get("rot"));
            if (!rot.isEmpty()) {
                rotFrames[b] = new int[rot.size()];
                rotKeys[b] = new float[rot.size() * 4];
                read(rot, 4, length, rotFrames[b], rotKeys[b], "bones/" + e.getKey() + "/rot", issues);
                for (int k = 0; k < rot.size(); k++) Mat4.normalize(rotKeys[b], k * 4);
            }
            List<Object> pos = Json.arr(tracks.get("pos"));
            if (!pos.isEmpty()) {
                if (b != hips) {
                    issues.add(new Issue(true, "bones/" + e.getKey() + "/pos", "seules les hanches (hips) ont une piste de position"));
                    continue;
                }
                posFrames = new int[pos.size()];
                posKeys = new float[pos.size() * 3];
                read(pos, 3, length, posFrames, posKeys, "bones/hips/pos", issues);
            }
        }
        for (int i = before; i < issues.size(); i++) {
            if (issues.get(i).error) return null;
        }
        return new Anim(name, length, Json.bool(root.get("loop"), false), rotFrames, rotKeys, posFrames, posKeys, hips);
    }

    private static void read(List<Object> keys, int width, int length, int[] frames, float[] values, String where, List<Issue> issues) {
        int last = -1;
        for (int k = 0; k < keys.size(); k++) {
            List<Object> key = Json.arr(keys.get(k));
            double f = key.size() == width + 1 ? Json.num(key.get(0), -1) : -1;
            if (f != Math.rint(f) || f <= last || f > length) {
                issues.add(new Issue(true, where + "[" + k + "]", "cle mal formee ou hors de 0.." + length + " (frames croissantes)"));
                return;
            }
            frames[k] = (int) f;
            last = frames[k];
            for (int c = 0; c < width; c++) {
                double d = Json.num(key.get(c + 1), Double.NaN);
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    issues.add(new Issue(true, where + "[" + k + "]", "nombre attendu"));
                    return;
                }
                values[k * width + c] = (float) d;
            }
        }
    }

    /**
     * The pose at a frame (fractional): writes the rotation of every animated bone into rot (4 per bone) and sets animated[b];
     * hipsPos (3) receives the hips position if this animation moves them, and the return value says so.
     */
    public boolean sample(float frame, float[] rot, boolean[] animated, float[] hipsPos) {
        for (int b = 0; b < rotFrames.length; b++) {
            animated[b] = rotFrames[b] != null;
            if (animated[b]) interpolate(rotFrames[b], rotKeys[b], 4, frame, rot, b * 4, true);
        }
        if (posFrames == null) return false;
        interpolate(posFrames, posKeys, 3, frame, hipsPos, 0, false);
        return true;
    }

    private static void interpolate(int[] frames, float[] keys, int width, float frame, float[] out, int o, boolean quat) {
        int n = frames.length;
        if (frame <= frames[0] || n == 1) {
            System.arraycopy(keys, 0, out, o, width);
            return;
        }
        if (frame >= frames[n - 1]) {
            System.arraycopy(keys, (n - 1) * width, out, o, width);
            return;
        }
        int k = 0;
        while (frames[k + 1] < frame) k++;
        float t = (frame - frames[k]) / (frames[k + 1] - frames[k]);
        if (quat) {
            Mat4.slerp(out, o, keys, k * 4, keys, (k + 1) * 4, t);
        } else {
            for (int c = 0; c < width; c++) out[o + c] = keys[k * width + c] + (keys[(k + 1) * width + c] - keys[k * width + c]) * t;
        }
    }

    /** Names of the emotes shipped in the jar (resources skidded/cosmetics/anims/&lt;name&gt;.anim.json). */
    public static List<String> builtIn() {
        List<String> out = new ArrayList<String>();
        for (String s : new String[] {"wave", "cheer", "clap", "headbang", "robot", "shuffle", "bow"}) out.add(s);
        return out;
    }
}
