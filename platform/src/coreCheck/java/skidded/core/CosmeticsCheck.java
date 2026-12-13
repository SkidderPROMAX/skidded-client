package skidded.core;

import static skidded.core.CoreCheck.check;
import static skidded.core.CoreCheck.fails;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import skidded.core.config.Config;
import skidded.core.cosmetics.Anim;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.core.cosmetics.CosmeticsConfig;
import skidded.core.cosmetics.GeoMesh;
import skidded.core.cosmetics.Geometry;
import skidded.core.cosmetics.Issue;
import skidded.core.cosmetics.MeshCache;
import skidded.core.cosmetics.Param;
import skidded.core.cosmetics.RenderBridge;
import skidded.core.cosmetics.SafeRender;
import skidded.core.cosmetics.Schema;
import skidded.core.cosmetics.Values;
import skidded.core.event.EventBus;
import skidded.core.json.Json;
import skidded.core.model.Mat4;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Keys;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Supported;
import skidded.core.module.cosmetics.Cosmetics;

/**
 * Cosmetics module checks, Lot 0: bound keys, schema and config.json validator, presets, geometry and meshes (90-degree
 * rotation on each axis), mesh cache, isolation of render faults, complete module on a real folder (creation, key, preset,
 * hot reload), frozen rig, shipped files identical to the code that generates them.
 */
final class CosmeticsCheck {
    /** SHA-256 of rig.json, line breaks removed: the rig is frozen, changing it is decided then copied here. */
    private static final String RIG_SHA256 = "11a8bc89ebe5edc549bbe51e1c7032149c6c744ba91016493bca5bc746ba127f";

    private CosmeticsCheck() {
    }

    static void run() throws IOException {
        keys();
        mat4();
        schema();
        validator();
        presets();
        geometry();
        mesh();
        rotation();
        cache();
        safeRender();
        module();
        shipped();
        avatar();
    }

    // --- Lot 1: avatar and emotes

    private static float[] handTip(Avatar av, String bone) {
        float[] m = new float[16];
        av.boneMatrix(bone, m);
        float x = bone.endsWith("L") ? 6.75f : -6.75f;
        return new float[] {m[0] * x + m[4] * 5 + m[12], m[1] * x + m[5] * 5 + m[13], m[2] * x + m[6] * 5 + m[14]};
    }

    private static void avatar() throws IOException {
        Avatar av = null;
        for (String model : new String[] {"steve_grotesque_hd", "steve_grotesque_hd_slim"}) {
            Geometry.Result g = Geometry.parse(new String(resource("model/" + model + ".geo.json"), StandardCharsets.UTF_8));
            check(g.geometry != null && count(g.issues, true) == 0, "shipped avatar " + model + " is valid: " + g.issues);
            Avatar a = new Avatar(GeoMesh.build(g.geometry, 0));
            check(a.quads() > 0 && a.pos.length == a.quads() * 12, "avatar " + model + " has quads");
            if (av == null) av = a;
        }
        List<String> names = Anim.builtIn();
        check(names.size() >= 6, "at least 6 built-in emotes: " + names);
        Anim clap = null;
        for (String n : names) {
            List<Issue> issues = new ArrayList<Issue>();
            Anim an = Anim.parse(new String(resource("anims/" + n + ".anim.json"), StandardCharsets.UTF_8), av.mesh.boneNames, issues);
            check(an != null && count(issues, true) == 0, "shipped emote " + n + " parses: " + issues);
            check(an.name.equals(n) && an.length > 0, "emote " + n + " name and length");
            if (n.equals("clap")) clap = an;
        }
        check(Anim.parse("{\"format\":\"skidded-anim/0\"}", av.mesh.boneNames, new ArrayList<Issue>()) == null, "anim: unknown format rejected");

        AvatarState s = new AvatarState();
        av.update(s, 0f);
        float[] rest = av.pos.clone();
        av.play(clap);
        av.update(s, 0f);
        check(av.emote() == clap, "an emote survives a first frame with dt = 0 (no time measured yet)");
        for (int i = 0; i < 6; i++) av.update(s, 1f / 30f);
        float[] l = handTip(av, "hand.L"), r = handTip(av, "hand.R");
        float d = (float) Math.sqrt((l[0] - r[0]) * (l[0] - r[0]) + (l[1] - r[1]) * (l[1] - r[1]) + (l[2] - r[2]) * (l[2] - r[2]));
        check(d < 4f, "clap: hands meet in front, " + d + " px apart");
        av.stop();
        for (int i = 0; i < 30; i++) av.update(s, 1f / 30f);
        check(av.emote() == null, "stop: no emote after the blend out");
        float diff = 0;
        for (int i = 0; i < rest.length; i++) diff = Math.max(diff, Math.abs(rest[i] - av.pos[i]));
        nearF(0, diff, 1e-4, "stop: back to the rest pose");

        av.play(clap);
        s.limbSwingAmount = 1f;
        av.update(s, 1f / 30f);
        check(av.emote() == null, "walking cancels the emote");
        s.limbSwing = 0f;
        av.update(s, 0f);
        l = handTip(av, "hand.L");
        r = handTip(av, "hand.R");
        check(l[2] * r[2] < 0, "walk: arms swing in opposition, z " + l[2] + " / " + r[2]);

        s.limbSwingAmount = 0;
        s.headYaw = 40;
        s.headPitch = 30;
        av.update(s, 0f);
        float[] m = new float[16];
        av.boneMatrix("head", m);
        float noseX = m[4] * 27 + m[8] * 5 + m[12], noseY = m[5] * 27 + m[9] * 5 + m[13];
        check(noseX < -1f, "head yaw +40 turns the face to the right (-X): " + noseX);
        check(noseY < 27f, "head pitch +30 looks down: " + noseY);
    }

    static void nearF(double expected, double actual, double tolerance, String what) {
        check(Math.abs(expected - actual) <= tolerance, what + ": expected " + expected + ", got " + actual);
    }

    static boolean has(List<Issue> issues, boolean error, String text) {
        for (Issue i : issues) {
            if (i.error == error && i.toString().contains(text)) return true;
        }
        return false;
    }

    static int count(List<Issue> issues, boolean error) {
        int n = 0;
        for (Issue i : issues) {
            if (i.error == error) n++;
        }
        return n;
    }

    // --- bound keys

    @Supported(from = "1.8.9")
    static final class Bound extends Module {
        int enables;
        int disables;
        int ticks;

        Bound() {
            super(Category.COSMETICS, "key", Capability.KEYBOARD);
        }

        @Override
        protected void init() {
            bindKey("F9");
        }

        @Override
        protected void onEnable() {
            enables++;
        }

        @Override
        protected void onDisable() {
            disables++;
        }

        @Override
        protected void tick() {
            ticks++;
        }

        void rebind(String key) {
            bindKey(key);
        }
    }

    private static void keys() {
        check(Keys.names().size() == 13 && Keys.valid("F9") && Keys.valid("INSERT") && !Keys.valid("K") && !Keys.valid(null) && !Keys.valid("f9"), "key names");
        check(Keys.glfw("F1") == 290 && Keys.glfw("F9") == 298 && Keys.glfw("F12") == 301 && Keys.glfw("INSERT") == 260, "codes GLFW");
        fails(() -> Keys.glfw("K"), "glfw rejects a printable key");

        FakeHost host = new FakeHost("1.21.11");
        ModuleManager m = new ModuleManager(host, new EventBus(), new Config(), new Random(1));
        Bound bound = new Bound();
        m.register(bound);
        final int[] saved = {0};
        m.onKeyToggle(new Runnable() {
            @Override
            public void run() {
                saved[0]++;
            }
        });
        m.tick();
        check(!bound.isEnabled() && bound.ticks == 0, "nothing without a press");
        host.keysDown.add("F9");
        m.tick();
        check(bound.isEnabled() && bound.enables == 1 && saved[0] == 1, "F9 enables a disabled module");
        check(host.printed.size() == 1 && host.printed.get(0).equals("Bound: enabled"), "the toggle is announced : " + host.printed);
        m.tick();
        m.tick();
        check(bound.isEnabled() && bound.enables == 1 && bound.disables == 0 && saved[0] == 1, "held key: a single toggle");
        host.keysDown.remove("F9");
        m.tick();
        host.keysDown.add("F9");
        m.tick();
        check(!bound.isEnabled() && bound.disables == 1 && saved[0] == 2, "second press: disabled");
        host.keysDown.remove("F9");
        m.tick();

        bound.rebind("F10");
        host.keysDown.add("F9");
        m.tick();
        check(!bound.isEnabled(), "F9 does nothing after the key change");
        host.keysDown.add("F10");
        m.tick();
        check(bound.isEnabled(), "F10 enables");
        bound.rebind(null);
        host.keysDown.remove("F10");
        m.tick();
        host.keysDown.add("F10");
        m.tick();
        check(bound.isEnabled(), "unbound key: no more toggling");
        fails(() -> bound.rebind("K"), "a printable key is rejected");

        FakeHost noKeyboard = new FakeHost("1.21.11");
        noKeyboard.capabilities = java.util.EnumSet.complementOf(java.util.EnumSet.of(Capability.KEYBOARD));
        ModuleManager m2 = new ModuleManager(noKeyboard, new EventBus(), new Config(), new Random(1));
        Bound b2 = new Bound();
        m2.register(b2);
        noKeyboard.keysDown.add("F9");
        m2.tick();
        check(!b2.isEnabled(), "without the KEYBOARD capability, no key is read");

        FakeHost old = new FakeHost("1.7.10");
        ModuleManager m3 = new ModuleManager(old, new EventBus(), new Config(), new Random(1));
        Bound b3 = new Bound();
        m3.register(b3);
        old.keysDown.add("F9");
        m3.tick();
        check(!b3.isEnabled(), "outside the version range: the key does not enable it");

        FakeHost broken = new FakeHost("1.21.11");
        broken.keyFault = new IllegalStateException("keyboard absent");
        ModuleManager m4 = new ModuleManager(broken, new EventBus(), new Config(), new Random(1));
        m4.register(new Bound());
        m4.tick();
        m4.tick();
        check(m4.errorCount() == 1, "a host fault cuts the keys once, without escaping : " + m4.errorCount());
    }

    // --- matrices

    private static void mat4() {
        float[] a = new float[16], b = new float[16], c = new float[16], q = new float[4], p = new float[3];
        float[] t = {1, 2, 3}, s = {2, 2, 2};
        Mat4.fromAxisAngle(q, 0, 0, 1, 0, 0f);
        Mat4.fromTrs(a, 0, t, 0, q, 0, s, 0);
        Mat4.point(p, 0, a, 0, new float[] {1, 1, 1}, 0);
        check(p[0] == 3 && p[1] == 4 && p[2] == 5, "fromTrs + point: scale then translation");
        check(Mat4.invert(b, 0, a, 0), "invertible matrix");
        Mat4.mul(c, 0, b, 0, a, 0);
        float[] id = new float[16];
        Mat4.identity(id, 0);
        for (int i = 0; i < 16; i++) nearF(id[i], c[i], 1e-5, "inverse * matrix, cell " + i);
        Mat4.fromTrs(a, 0, t, 0, q, 0, new float[] {0, 1, 1}, 0);
        check(!Mat4.invert(b, 0, a, 0), "singular matrix: rejected");

        // X first, then Y, then Z, around fixed axes: Rz * Ry * Rx, here compared to the product of three simple rotations
        float[][] angles = {{90, 90, 0}, {30, -50, 70}, {-120, 45, 15}, {0, 0, 90}, {90, 0, 0}, {0, 90, 0}};
        float rad = (float) (Math.PI / 180.0);
        float[] zero = {0, 0, 0}, one = {1, 1, 1};
        for (float[] e : angles) {
            Mat4.fromEulerZyx(q, 0, e[0] * rad, e[1] * rad, e[2] * rad);
            Mat4.fromTrs(a, 0, zero, 0, q, 0, one, 0);
            float[] rx = rot(1, 0, 0, e[0] * rad), ry = rot(0, 1, 0, e[1] * rad), rz = rot(0, 0, 1, e[2] * rad), tmp = new float[16], want = new float[16];
            Mat4.mul(tmp, 0, ry, 0, rx, 0);
            Mat4.mul(want, 0, rz, 0, tmp, 0);
            for (int i = 0; i < 16; i++) nearF(want[i], a[i], 1e-5, "fromEulerZyx " + Arrays.toString(e) + " cell " + i);
        }

        float[] r2 = new float[4], tt = new float[3], ss = new float[3];
        Mat4.fromAxisAngle(q, 0, 0, 1, 0, (float) Math.toRadians(40));
        Mat4.fromTrs(a, 0, new float[] {4, 5, 6}, 0, q, 0, new float[] {1, 2, 3}, 0);
        Mat4.decompose(a, 0, tt, 0, r2, 0, ss, 0);
        nearF(4, tt[0], 1e-5, "decompose: translation x");
        nearF(3, ss[2], 1e-5, "decompose: scale z");
        nearF(Math.abs(q[1]), Math.abs(r2[1]), 1e-5, "decompose: rotation");
        float[] from = {0, 0, 0, 1}, to = new float[4], mid = new float[4];
        Mat4.fromAxisAngle(to, 0, 0, 0, 1, (float) Math.PI / 2);
        Mat4.slerp(mid, 0, from, 0, to, 0, 0.5f);
        nearF(Math.sin(Math.PI / 8), mid[2], 1e-5, "slerp: half of 90 degrees is 45 degrees");
        float[] big = {0, 0, 0, 2};
        Mat4.normalize(big, 0);
        nearF(1, big[3], 1e-6, "normalize");
        float[] nan = {Float.NaN, 0, 0, 1};
        Mat4.normalize(nan, 0);
        check(nan[0] == 0 && nan[1] == 0 && nan[2] == 0 && nan[3] == 1, "normalize: NaN gives the identity");
        float[] inf = {Float.POSITIVE_INFINITY, 0, 0, 1};
        Mat4.normalize(inf, 0);
        check(inf[0] == 0 && inf[3] == 1, "normalize: infinity gives the identity");
    }

    private static float[] rot(float ax, float ay, float az, float angle) {
        float[] q = new float[4], m = new float[16];
        Mat4.fromAxisAngle(q, 0, ax, ay, az, angle);
        Mat4.fromTrs(m, 0, new float[3], 0, q, 0, new float[] {1, 1, 1}, 0);
        return m;
    }

    // --- schema and validator

    private static void schema() {
        Schema s = Schema.v1();
        check(s.size() == 158, "158 parameters in the catalog (see config.schema.json): " + s.size());
        Set<String> seen = new HashSet<String>();
        for (Param p : s.params()) {
            check(seen.add(p.path) && s.find(p.path) == p && s.params().get(p.index) == p, "unique path and consistent index: " + p.path);
            boolean root = p.segments[0].equals("toggle_key") || p.segments[0].equals("hot_reload") || p.segments[0].equals("reload_poll_ticks") || p.segments[0].equals("safety");
            check(p.global == root, "global = whole-module setting: " + p.path);
            check(!p.doc.isEmpty(), "documented: " + p.path);
        }
        fails(() -> Schema.v1().find("auras/ground_ring/nope"), "unknown path");
        Values d = s.defaults();
        check(d.flag(s.find("hot_reload")) && d.integer(s.find("reload_poll_ticks")) == 20 && d.text(s.find("toggle_key")).equals("F9"), "defaults read through a descriptor");
        nearF(0.6, d.num(s.find("auras/ground_ring/intensity")), 1e-12, "default of an intensity");
        check(d.integer(s.find("performance/draw_call_budget")) == 12 && d.integer(s.find("performance/triangle_budget")) == 4500 && d.integer(s.find("performance/max_particles")) == 220,
                "budgets from the specification");
        check(d.num(s.find("performance/lod_distance")) == 32 && d.num(s.find("performance/aura_distance")) == 64 && d.num(s.find("performance/cull_distance")) == 96,
                "LOD distances from the specification");
        check(Schema.SLOTS.size() == 8 && Schema.AURAS.size() == 3 && Schema.ORBITERS == 5, "eight slots, three layers, five orbiters");
        check(s.defaults() != s.defaults(), "defaults() returns a new object");
    }

    private static CosmeticsConfig.Result parseWith(String patch) {
        // the default file, with one more fragment at the end of the object: a duplicate key, the last one wins
        String base = CosmeticsConfig.defaultJson();
        return CosmeticsConfig.parse(base.substring(0, base.lastIndexOf('}')) + "," + patch + "}");
    }

    private static void validator() {
        CosmeticsConfig.Result ok = CosmeticsConfig.parse(CosmeticsConfig.defaultJson());
        check(ok.config != null && ok.issues.isEmpty(), "the default file is valid without warning: " + ok.issues);
        check(ok.config.activeName().equals("base") && ok.config.presetNames().equals(Arrays.asList("base", "sober", "max")), "shipped presets: " + ok.config.presetNames());
        check(CosmeticsConfig.defaults().activeName().equals("base"), "defaults()");

        CosmeticsConfig.Result bad = CosmeticsConfig.parse("{ \"version_schema\": 1, ");
        check(bad.config == null && has(bad.issues, true, "invalid JSON"), "truncated JSON: " + bad.issues);
        check(CosmeticsConfig.parse("[1]").config == null && has(CosmeticsConfig.parse("[1]").issues, true, "the root must be an object"), "root: an array");
        check(CosmeticsConfig.parse("{}").config == null && has(CosmeticsConfig.parse("{}").issues, true, "version_schema: missing (expected 1)"), "version_schema absent");
        check(has(CosmeticsConfig.parse("{\"version_schema\": 2}").issues, true, "schema newer than this client"), "schema 2: more recent");
        check(has(CosmeticsConfig.parse("{\"version_schema\": 0}").issues, true, "obsolete schema"), "schema 0: obsolete");
        check(has(CosmeticsConfig.parse("{\"version_schema\": \"1\"}").issues, true, "expected the integer 1"), "schema as text");
        CosmeticsConfig.Result minimal = CosmeticsConfig.parse("{\"version_schema\": 1}");
        check(minimal.config != null && minimal.issues.isEmpty(), "everything else takes its default");
        check(minimal.config.active().integer(Schema.v1().find("performance/max_particles")) == 220, "default applied");

        // the message quoted in the specification: path, value read, range, default
        CosmeticsConfig.Result range = parseWith("\"auras\": {\"ground_ring\": {\"intensity\": 1.7}}");
        check(range.config == null && has(range.issues, true, "auras/ground_ring/intensity = 1.7: out of range [0, 1] (default 0.6)"), "range: " + range.issues);
        check(has(parseWith("\"hot_reload\": \"oui\"").issues, true, "hot_reload = \"oui\": expected true or false (default true)"), "boolean type");
        check(has(parseWith("\"reload_poll_ticks\": 20.5").issues, true, "reload_poll_ticks = 20.5: expected an integer in [5, 1200] (default 20)"), "integer");
        check(has(parseWith("\"reload_poll_ticks\": 4").issues, true, "reload_poll_ticks = 4: out of range [5, 1200] (default 20)"), "integer bound");
        CosmeticsConfig.Result mood = parseWith("\"skybox\": {\"mood\": \"foo\"}");
        check(has(mood.issues, true, "skybox/mood = \"foo\": value not allowed, expected one of [nebula, painted_storm, night_city] (default \"nebula\")"), "choice: " + mood.issues);
        check(has(parseWith("\"toggle_key\": \"K\"").issues, true, "toggle_key = \"K\": value not allowed, expected one of [F1,"), "printable key rejected");
        check(has(parseWith("\"avatar\": {\"model\": \"Steve HD\"}").issues, true, "avatar/model = \"Steve HD\": value not allowed, expected an identifier [a-z0-9_]"), "free identifier");
        check(has(parseWith("\"avatar\": 3").issues, true, "avatar = 3: expected an object { ... }"), "object expected");
        check(has(parseWith("\"skybox\": {\"rotation\": 0.5}").issues, true, "skybox/rotation = 0.5: out of range [0, 0.02] (default 0.004)"), "sky rotation capped at 0.02");
        check(has(parseWith("\"performance\": {\"max_particles\": 221}").issues, true, "out of range [0, 220]"), "cap of 220 particles");
        check(has(parseWith("\"performance\": {\"triangle_budget\": 4501}").issues, true, "out of range [300, 4500]"), "cap of 4500 triangles");
        check(has(parseWith("\"performance\": {\"draw_call_budget\": 13}").issues, true, "out of range [1, 12]"), "cap of 12 draw calls");

        CosmeticsConfig.Result many = parseWith("\"auras\": {\"ground_ring\": {\"intensity\": 2, \"hue\": 400, \"direction\": \"left\"}}, \"hit_fx\": {\"shake\": -1}");
        check(many.config == null && count(many.issues, true) == 4, "all errors at once: " + many.issues);

        CosmeticsConfig.Result unknown = parseWith("\"auras\": {\"ground_rng\": {\"enabled\": false}}");
        check(unknown.config != null && count(unknown.issues, true) == 0 && has(unknown.issues, false, "auras/ground_rng: unknown key, ignored (did you mean \"ground_ring\"?)"),
                "unknown key: warning with suggestion: " + unknown.issues);
        check(has(parseWith("\"hot_relod\": true").issues, false, "did you mean \"hot_reload\""), "suggestion at the root");
        check(has(parseWith("\"zzzzzz\": 1").issues, false, "unknown key, ignored") && !has(parseWith("\"zzzzzz\": 1").issues, false, "did you mean"), "no suggestion without a neighbor");
    }

    private static void presets() {
        Schema s = Schema.v1();
        CosmeticsConfig c = CosmeticsConfig.defaults();
        Values base = c.preset("base"), sober = c.preset("sober"), max = c.preset("max");
        Param particles = s.find("performance/max_particles"), skybox = s.find("skybox/enabled"), count = s.find("orbiters/count"), ring = s.find("auras/ground_ring/intensity");
        check(base.integer(particles) == 220 && sober.integer(particles) == 0 && max.integer(particles) == 220, "particles: base, sober, max");
        check(base.flag(skybox) && !sober.flag(skybox), "the sober preset turns the sky off");
        check(base.integer(count) == 3 && max.integer(count) == 5, "the max preset raises the orbiters to 5");
        check(base.num(ring) == 0.6 && max.num(ring) == 1, "the max preset raises the aura");
        for (String off : new String[] {"cosmetics/enabled", "orbiters/enabled", "hit_fx/enabled", "walk_fx/enabled", "auras/ground_ring/enabled", "auras/body_veil/enabled", "auras/head_halo/enabled"}) {
            check(!sober.flag(s.find(off)), "sober: " + off + " off");
        }
        check(sober.flag(s.find("avatar/enabled")) && sober.flag(s.find("emotes/enabled")), "sober: the avatar and its emotes stay");
        check(c.active() == base && c.select("sober") && c.active() == sober && c.activeName().equals("sober"), "select");
        check(!c.select("inconnu") && c.activeName().equals("sober"), "an unknown preset changes nothing");

        // a preset starts from the file's base, not from the default values; a preset can overwrite another field without touching the base
        String text = CosmeticsConfig.defaultJson().replace("\"lod_distance\": 32", "\"lod_distance\": 20").replace("\"active_preset\": \"base\"", "\"active_preset\": \"sober\"");
        CosmeticsConfig.Result r = CosmeticsConfig.parse(text);
        Param lod = s.find("performance/lod_distance");
        check(r.config != null && r.config.activeName().equals("sober") && r.config.active().num(lod) == 20 && r.config.preset("max").num(lod) == 20, "preset = file base + its values");
        String withOwn = CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"mien\": {\"performance\": {\"lod_distance\": 8}}, ");
        CosmeticsConfig.Result mine = CosmeticsConfig.parse(withOwn);
        check(mine.config != null && mine.config.preset("mien").num(lod) == 8 && mine.config.preset("base").num(lod) == 32, "custom preset: does not touch the base");
        check(mine.config.presetNames().equals(Arrays.asList("base", "mien", "sober", "max")), "file order: " + mine.config.presetNames());

        CosmeticsConfig.Result global = CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"toggle_key\": \"F2\"}, "));
        check(global.config == null && has(global.issues, true, "presets/x/toggle_key: global setting: a preset cannot redefine it"), "a preset does not change the key: " + global.issues);
        CosmeticsConfig.Result special = CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"presets\": {}}, "));
        check(has(special.issues, true, "presets/x/presets: not allowed in a preset"), "no preset inside a preset");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"base\": {}, ")).issues, true, "\"base\" is reserved"), "base is reserved");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"Gros\": {}, ")).issues, true, "invalid preset name"), "invalid preset name");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": 3, ")).issues, true, "presets/x: expected an object"), "preset that is not an object");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"active_preset\": \"base\"", "\"active_preset\": \"nope\"")).issues, true,
                "active_preset = \"nope\": unknown preset (available: [base, sober, max])"), "unknown active_preset");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"performance\": {\"lod_distance\": 999}}, ")).issues, true,
                "presets/x/performance/lod_distance = 999: out of range [4, 128] (default 32)"), "a preset value is validated like the others");
    }

    // --- geometry

    private static final String GEO = "{\"format\":\"skidded-geo/1\",\"texture_size\":[128,128],"
            + "\"bones\":[{\"name\":\"root\"},{\"name\":\"torso\",\"parent\":\"root\",\"pivot\":[0,14,0]},{\"name\":\"head\",\"parent\":\"torso\",\"pivot\":[0,22,0]}],"
            + "\"cubes\":["
            + "{\"bone\":\"head\",\"origin\":[-4,22,-4],\"size\":[8,8,8],\"uv\":[0,0]},"
            + "{\"bone\":\"torso\",\"origin\":[-3,14,-2],\"size\":[6,8,4],\"uv\":[32,0]},"
            + "{\"bone\":\"head\",\"origin\":[-1,30,-1],\"size\":[2,2,2],\"uv\":[64,0],\"rotation\":[0,45,0],\"detail\":true}]}";

    private static Geometry geo(String json) {
        Geometry.Result r = Geometry.parse(json);
        check(r.geometry != null, "valid geometry: " + head(r.issues));
        return r.geometry;
    }

    /** The first three problems: a check message must not run to pages. */
    private static String head(List<Issue> issues) {
        return issues.subList(0, Math.min(3, issues.size())) + (issues.size() > 3 ? " (+" + (issues.size() - 3) + ")" : "");
    }

    private static List<Issue> geoIssues(String json) {
        Geometry.Result r = Geometry.parse(json);
        check(r.geometry == null, "geometry rejected");
        return r.issues;
    }

    /** A geometry with one bone and one cube, on a 64 x 64 texture. */
    private static String oneCube(String cubeFields) {
        return "{\"texture_size\":[64,64],\"bones\":[{\"name\":\"root\"}],\"cubes\":[{\"bone\":\"root\"," + cubeFields + "}]}";
    }

    private static void geometry() {
        Geometry g = geo(GEO);
        check(g.textureWidth() == 128 && g.textureHeight() == 128 && g.boneCount() == 3 && g.boneName(2).equals("head"), "header and bones");
        check(g.triangles(0) == 36 && g.triangles(1) == 24, "triangles: full 36, low definition 24 (minus the detail cube)");
        check(Geometry.parse("{\"texture_size\":[128,128],\"bones\":[{\"name\":\"a\"}],\"cubes\":[{\"bone\":\"a\",\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0]}]}").geometry != null, "optional format");

        check(has(geoIssues(GEO.replace("skidded-geo/1", "autre/9")), true, "format = \"autre/9\": expected \"skidded-geo/1\""), "format");
        check(has(geoIssues(GEO.replace("\"texture_size\":[128,128],", "")), true, "texture_size: missing"), "texture_size absent");
        check(has(geoIssues(GEO.replace("[128,128]", "[128.5,128]")), true, "texture_size = [128.5,128]: expected two integers"), "fractional texture_size");
        check(has(geoIssues(GEO.replace("[128,128]", "[8192,128]")), true, "between 1 and 4096"), "texture too large");
        check(has(geoIssues(GEO.replace("\"name\":\"torso\"", "\"name\":\"Torse\"")), true, "bones[1]: name = \"Torse\": expected snake_case"), "invalid bone name");
        check(has(geoIssues(GEO.replace("\"name\":\"head\"", "\"name\":\"torso\"")), true, "bones[2]: duplicate bone \"torso\""), "duplicate bone");
        check(has(geoIssues(GEO.replace("\"parent\":\"root\"", "\"parent\":\"head\"")), true, "bones[1]: parent = \"head\": unknown or declared after the bone"), "parent declared after");
        check(has(geoIssues(GEO.replace("\"bone\":\"torso\"", "\"bone\":\"jambe\"")), true, "cubes[1]: bone = \"jambe\": unknown bone"), "cube on an unknown bone");
        check(has(geoIssues(GEO.replace("[64,0]", "[124,0]")), true, "cubes[2] (bone head)/uv: face north [130, 2, 2, 2] goes outside the texture 128x128"), "uv outside the texture: " + geoIssues(GEO.replace("[64,0]", "[124,0]")));
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[-1,2,2],\"uv\":[0,0]")), true, "a size cannot be negative"), "negative size");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[0,0,2],\"uv\":[0,0]")), true, "zero volume"), "zero volume");
        check(has(geoIssues(oneCube("\"origin\":[0,0],\"size\":[1,1,1],\"uv\":[0,0]")), true, "cubes[0] (bone root)/origin = [0,0]: expected 3 numbers"), "origin with two numbers");
        check(has(geoIssues(oneCube("\"size\":[1,1,1],\"uv\":[0,0]")), true, "cubes[0] (bone root)/origin: missing"), "origin absent");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1]")), true, "expected [u, v] or an object"), "uv absent");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{\"devant\":[0,0,1,1]}")), true, "unknown face \"devant\""), "unknown face");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{}")), true, "at least one face expected"), "empty uv");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{\"south\":[0,0,0,4]}")), true, "width and height must be positive"), "face with no area");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"inflate\":9")), true, "inflate: expected a number between -1 and 4"), "inflate");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"detail\":1")), true, "detail: expected true or false"), "detail");
        check(has(geoIssues("{}"), true, "bones: expected a non-empty array of bones") && has(geoIssues("{}"), true, "cubes: expected a non-empty array of cubes"), "neither bones nor cubes");
        check(has(geoIssues("{"), true, "invalid JSON") && has(geoIssues("3"), true, "the root must be an object"), "invalid JSON");

        // budget: 375 cubes = 4 500 triangles pass, 376 are rejected
        check(geoCubes(375).triangles(0) == 4500, "375 cubes: 4500 triangles, the budget");
        List<Issue> over = geoIssues(geoCubesJson(376));
        check(has(over, true, "4512 triangles for a budget of 4500"), "budget exceeded: " + over);

        // a plane: only the top and bottom faces have an area; one face per object: two triangles
        check(geo(oneCube("\"origin\":[0,0,0],\"size\":[4,0,4],\"uv\":[0,0]")).triangles(0) == 4, "a plane: top and bottom");
        check(geo(oneCube("\"origin\":[0,0,0],\"size\":[4,4,4],\"uv\":{\"south\":[0,0,4,4]}")).triangles(0) == 2, "one face: two triangles");
    }

    private static String geoCubesJson(int n) {
        StringBuilder sb = new StringBuilder("{\"texture_size\":[4096,4096],\"bones\":[{\"name\":\"root\"}],\"cubes\":[");
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"bone\":\"root\",\"origin\":[").append(i).append(",0,0],\"size\":[1,1,1],\"uv\":[").append(i * 4).append(",0]}");
        }
        return sb.append("]}").toString();
    }

    private static Geometry geoCubes(int n) {
        return geo(geoCubesJson(n));
    }

    // --- mesh

    private static void mesh() {
        Geometry g = geo(GEO);
        GeoMesh m = GeoMesh.build(g, 0);
        check(m.vertexCount == 72 && m.triangleCount == 36 && m.idx.length == 108 && m.pos.length == 216 && m.uv.length == 144 && m.bone.length == 72, "mesh size");
        GeoMesh low = GeoMesh.build(g, 1);
        check(low.vertexCount == 48 && low.triangleCount == 24, "low definition: without the detail cube");
        check(m.boneNames[2].equals("head") && m.boneParent[2] == 1 && m.boneParent[0] == -1 && m.bonePivot[7] == 22f, "bones and pivots of the mesh");
        check(m.bytes() == 4 * (216 + 216 + 144) + 2 * 108 + 72, "size in bytes");

        for (GeoMesh mesh : new GeoMesh[] {m, low}) {
            for (int i = 0; i < mesh.idx.length; i++) check(mesh.idx[i] >= 0 && mesh.idx[i] < mesh.vertexCount, "index within the mesh");
            for (float f : mesh.pos) check(!Float.isNaN(f) && !Float.isInfinite(f), "finite position");
            for (int v = 0; v < mesh.vertexCount; v++) {
                check(mesh.bone[v] >= 0 && mesh.bone[v] < 3, "vertex bone");
                float len = (float) Math.sqrt(mesh.nrm[v * 3] * mesh.nrm[v * 3] + mesh.nrm[v * 3 + 1] * mesh.nrm[v * 3 + 1] + mesh.nrm[v * 3 + 2] * mesh.nrm[v * 3 + 2]);
                nearF(1, len, 1e-5, "unit normal");
                check(mesh.uv[v * 2] >= 0 && mesh.uv[v * 2] <= 1 && mesh.uv[v * 2 + 1] >= 0 && mesh.uv[v * 2 + 1] <= 1, "normalized uv");
            }
            // triangle winding: counter-clockwise seen from outside, i.e. the cross product goes in the direction of the normal
            for (int t = 0; t < mesh.triangleCount; t++) {
                int a = mesh.idx[t * 3], b = mesh.idx[t * 3 + 1], c = mesh.idx[t * 3 + 2];
                float[] e1 = {mesh.pos[b * 3] - mesh.pos[a * 3], mesh.pos[b * 3 + 1] - mesh.pos[a * 3 + 1], mesh.pos[b * 3 + 2] - mesh.pos[a * 3 + 2]};
                float[] e2 = {mesh.pos[c * 3] - mesh.pos[a * 3], mesh.pos[c * 3 + 1] - mesh.pos[a * 3 + 1], mesh.pos[c * 3 + 2] - mesh.pos[a * 3 + 2]};
                float cx = e1[1] * e2[2] - e1[2] * e2[1], cy = e1[2] * e2[0] - e1[0] * e2[2], cz = e1[0] * e2[1] - e1[1] * e2[0];
                float dot = cx * mesh.nrm[a * 3] + cy * mesh.nrm[a * 3 + 1] + cz * mesh.nrm[a * 3 + 2];
                check(dot > 1e-4f, "triangle " + t + " faces outward: " + dot);
            }
        }

        // the head cube: origin (-4, 22, -4), size 8, uv [0, 0] on 128 x 128; faces in the order north, south, east, west, up, down
        float u8 = 8f / 128f, u16 = 16f / 128f, u24 = 24f / 128f, u32 = 32f / 128f;
        vertex(m, 4, -4, 30, 4, u8, u8, "south, top-left (the avatar's front, looking toward +Z)");
        vertex(m, 6, 4, 22, 4, u16, u16, "south, bottom-right");
        vertex(m, 0, 4, 30, -4, u24, u8, "north, top-left (the back: its left is the right of the screen seen from behind)");
        vertex(m, 2, -4, 22, -4, u32, u16, "north, bottom-right");
        vertex(m, 8, 4, 30, 4, u16, u8, "east (left side of the avatar), top-left");
        vertex(m, 12, -4, 30, -4, 0f, u8, "west (right side of the avatar), top-left");
        vertex(m, 16, -4, 30, -4, u8, 0f, "up, top-left: the front is at the bottom of the face");
        vertex(m, 18, 4, 30, 4, u16, u8, "up, bottom-right");
        vertex(m, 20, -4, 22, 4, u16, 0f, "down, top-left: the front is at the top of the face");
        vertex(m, 22, 4, 22, -4, u24, u8, "down, bottom-right");
        check(m.bone[0] == 2 && m.bone[24] == 1 && m.bone[48] == 2, "each cube follows its bone");

        // per-face unfolding: the same rectangles as the explicit face object
        GeoMesh explicit = GeoMesh.build(geo("{\"texture_size\":[128,128],\"bones\":[{\"name\":\"root\"}],\"cubes\":[{\"bone\":\"root\",\"origin\":[-4,22,-4],\"size\":[8,8,8],"
                + "\"uv\":{\"north\":[24,8,8,8],\"south\":[8,8,8,8],\"east\":[16,8,8,8],\"west\":[0,8,8,8],\"up\":[8,0,8,8],\"down\":[16,0,8,8]}}]}"), 0);
        for (int i = 0; i < 24; i++) {
            nearF(m.uv[i * 2], explicit.uv[i * 2], 1e-7, "box uv = per-face uv (u) " + i);
            nearF(m.uv[i * 2 + 1], explicit.uv[i * 2 + 1], 1e-7, "box uv = per-face uv (v) " + i);
        }
        // inflate: the cube grows on every side, the uv do not move
        GeoMesh inflated = GeoMesh.build(geo(oneCube("\"origin\":[0,0,0],\"size\":[2,2,2],\"uv\":[0,0],\"inflate\":0.5")), 0);
        float[] box = bounds(inflated);
        nearF(3, box[3] - box[0], 1e-5, "inflate: width 2 + 2 x 0.5");
        nearF(-0.5, box[0], 1e-5, "inflate: minimal edge");
    }

    private static void vertex(GeoMesh m, int v, float x, float y, float z, float u, float vv, String what) {
        nearF(x, m.pos[v * 3], 1e-5, what + " : x");
        nearF(y, m.pos[v * 3 + 1], 1e-5, what + " : y");
        nearF(z, m.pos[v * 3 + 2], 1e-5, what + " : z");
        nearF(u, m.uv[v * 2], 1e-6, what + " : u");
        nearF(vv, m.uv[v * 2 + 1], 1e-6, what + " : v");
    }

    /** minx, miny, minz, maxx, maxy, maxz. */
    private static float[] bounds(GeoMesh m) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int v = 0; v < m.vertexCount; v++) {
            for (int a = 0; a < 3; a++) {
                b[a] = Math.min(b[a], m.pos[v * 3 + a]);
                b[3 + a] = Math.max(b[3 + a], m.pos[v * 3 + a]);
            }
        }
        return b;
    }

    // --- 90-degree rotation on each axis

    private static void rotation() {
        String cube = "\"origin\":[-1,0,-3],\"size\":[2,4,6],\"uv\":[0,0]";   // 2 x 4 x 6, centre (0, 2, 0)
        float[][] expected = {{2, 4, 6}, {2, 6, 4}, {6, 4, 2}, {4, 2, 6}};
        String[] rotations = {"[0,0,0]", "[90,0,0]", "[0,90,0]", "[0,0,90]"};
        for (int i = 0; i < 4; i++) {
            GeoMesh m = GeoMesh.build(geo(oneCube(cube + ",\"rotation\":" + rotations[i])), 0);
            float[] b = bounds(m);
            nearF(expected[i][0], b[3] - b[0], 1e-4, "90 degrees " + rotations[i] + ": extent x");
            nearF(expected[i][1], b[4] - b[1], 1e-4, "90 degrees " + rotations[i] + ": extent y");
            nearF(expected[i][2], b[5] - b[2], 1e-4, "90 degrees " + rotations[i] + ": extent z");
            nearF(0, (b[3] + b[0]) / 2, 1e-4, "the center does not move: x");
            nearF(2, (b[4] + b[1]) / 2, 1e-4, "the center does not move: y");
            nearF(0, (b[5] + b[2]) / 2, 1e-4, "the center does not move: z");
            // rigid: each face keeps its two edges and its normal stays unit and orthogonal to the face
            for (int f = 0; f < 6; f++) {
                int v = f * 4;
                float w = dist(m, v, v + 1), h = dist(m, v, v + 3);
                float[][] dims = {{2, 4}, {2, 4}, {6, 4}, {6, 4}, {2, 6}, {2, 6}};   // north, south, east, west, up, down: width x height of the face
                nearF(dims[f][0], w, 1e-4, "horizontal edge of face " + f + " after " + rotations[i]);
                nearF(dims[f][1], h, 1e-4, "vertical edge of face " + f + " after " + rotations[i]);
            }
            for (int t = 0; t < m.triangleCount; t++) {
                int a = m.idx[t * 3], bb = m.idx[t * 3 + 1], c = m.idx[t * 3 + 2];
                float[] e1 = {m.pos[bb * 3] - m.pos[a * 3], m.pos[bb * 3 + 1] - m.pos[a * 3 + 1], m.pos[bb * 3 + 2] - m.pos[a * 3 + 2]};
                float[] e2 = {m.pos[c * 3] - m.pos[a * 3], m.pos[c * 3 + 1] - m.pos[a * 3 + 1], m.pos[c * 3 + 2] - m.pos[a * 3 + 2]};
                float cx = e1[1] * e2[2] - e1[2] * e2[1], cy = e1[2] * e2[0] - e1[0] * e2[2], cz = e1[0] * e2[1] - e1[1] * e2[0];
                float len = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
                float dot = (cx * m.nrm[a * 3] + cy * m.nrm[a * 3 + 1] + cz * m.nrm[a * 3 + 2]) / len;
                nearF(1, dot, 1e-4, "the normal stays that of the face after " + rotations[i]);
            }
        }
        // the order: X first, then Y (Rz * Ry * Rx). The corner (1, 4, 3), at (1, 2, 3) from the center, becomes (2, -3, -1) from the center, i.e. (2, -1, -1).
        GeoMesh both = GeoMesh.build(geo(oneCube(cube + ",\"rotation\":[90,90,0]")), 0);
        check(hasVertex(both, 2, -1, -1), "rotation [90, 90, 0]: X then Y");
        check(!hasVertex(both, 3, 3, 2), "not the reverse order");
        // explicit pivot: a cube rotates 90 degrees around the origin
        GeoMesh pivot = GeoMesh.build(geo(oneCube("\"origin\":[1,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"pivot\":[0,0,0],\"rotation\":[0,0,90]")), 0);
        float[] pb = bounds(pivot);
        // Rz(90) maps (x, y) to (-y, x): the cube [1, 2] x [0, 1] becomes [-1, 0] x [1, 2]
        nearF(-1, pb[0], 1e-5, "explicit pivot: minimal x");
        nearF(0, pb[3], 1e-5, "explicit pivot: maximal x");
        nearF(1, pb[1], 1e-5, "explicit pivot: minimal y");
        nearF(2, pb[4], 1e-5, "explicit pivot: maximal y");
    }

    private static float dist(GeoMesh m, int a, int b) {
        float dx = m.pos[a * 3] - m.pos[b * 3], dy = m.pos[a * 3 + 1] - m.pos[b * 3 + 1], dz = m.pos[a * 3 + 2] - m.pos[b * 3 + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static boolean hasVertex(GeoMesh m, float x, float y, float z) {
        for (int v = 0; v < m.vertexCount; v++) {
            if (Math.abs(m.pos[v * 3] - x) < 1e-4 && Math.abs(m.pos[v * 3 + 1] - y) < 1e-4 && Math.abs(m.pos[v * 3 + 2] - z) < 1e-4) return true;
        }
        return false;
    }

    // --- mesh cache

    private static void cache() {
        final Geometry g = geo(GEO);
        final int[] built = {0};
        MeshCache.Builder b = new MeshCache.Builder() {
            @Override
            public GeoMesh build() {
                built[0]++;
                return GeoMesh.build(g, 0);
            }
        };
        GeoMesh one = GeoMesh.build(g, 0);
        MeshCache cache = new MeshCache(2, 1L << 30);
        GeoMesh a = cache.get("a", b);
        check(cache.get("a", b) == a && built[0] == 1 && cache.hits() == 1 && cache.misses() == 1, "a single mesh built per key");
        cache.get("b", b);
        cache.get("a", b);   // a becomes the most recent again
        cache.get("c", b);
        check(cache.size() == 2 && cache.evictions() == 1 && built[0] == 3, "limit of 2 meshes: b, the least recent, goes");
        check(cache.get("a", b) == a && built[0] == 3, "a stayed cached");
        cache.get("b", b);
        check(built[0] == 4, "b was evicted: rebuilt");
        check(cache.bytes() == 2L * one.bytes(), "bytes counted: " + cache.bytes());

        MeshCache small = new MeshCache(10, one.bytes() + one.bytes() / 2);
        small.get("x", b);
        small.get("y", b);
        check(small.size() == 1 && small.evictions() == 1, "byte limit: only one mesh fits");
        check(small.get("y", b) != null && small.size() == 1, "the mesh just built stays");
        MeshCache tiny = new MeshCache(10, 1);
        check(tiny.get("x", b) != null && tiny.size() == 1, "even larger than the limit, the requested mesh stays");
        cache.clear();
        check(cache.size() == 0 && cache.bytes() == 0, "clear");
        fails(() -> new MeshCache(0, 10), "cache with no room");
    }

    // --- isolation of render faults

    private static final class Recorder implements RenderBridge {
        final List<String> calls = new ArrayList<String>();
        boolean endFails;

        @Override
        public void begin() {
            calls.add("begin");
        }

        @Override
        public void end() {
            calls.add("end");
            if (endFails) throw new IllegalStateException("end");
        }

        @Override
        public int texture(String id, byte[] png) {
            return 1;
        }

        @Override
        public void draw(float[] pos, float[] nrm, float[] uv, short[] idx, int indexCount, int texture, float[] model, int flags) {
            calls.add("draw");
        }

        @Override
        public int drawCalls() {
            return 0;
        }

        @Override
        public void resetCounters() {
        }
    }

    private static void safeRender() {
        Recorder bridge = new Recorder();
        SafeRender safe = new SafeRender(bridge, 3);
        final int[] runs = {0};
        SafeRender.Hook fine = new SafeRender.Hook() {
            @Override
            public void run() {
                runs[0]++;
            }
        };
        check(safe.run("aura", fine) && runs[0] == 1 && bridge.calls.equals(Arrays.asList("begin", "end")), "isolated section: begin then end");
        SafeRender.Hook boom = new SafeRender.Hook() {
            @Override
            public void run() {
                throw new IllegalStateException("texture missing");
            }
        };
        check(safe.run("aura", boom) && safe.errors() == 1 && !safe.tripped(), "an exception does not escape, it is counted");
        check(bridge.calls.equals(Arrays.asList("begin", "end", "begin", "end")), "the GL state is restored even when the drawing throws: " + bridge.calls);
        check(safe.lastError().equals("aura: java.lang.IllegalStateException: texture missing"), "last fault: " + safe.lastError());
        SafeRender.Hook link = new SafeRender.Hook() {
            @Override
            public void run() {
                throw new NoClassDefFoundError("x");
            }
        };
        safe.run("sky", link);
        check(safe.errors() == 2, "a linkage error is isolated too");
        check(!safe.run("aura", boom) && safe.tripped() && safe.errors() == 3, "on the 3rd fault rendering shuts off");
        int before = bridge.calls.size();
        check(!safe.run("aura", fine) && runs[0] == 1 && bridge.calls.size() == before, "shut off: the hook no longer runs, nothing is opened");
        safe.reset(5);
        check(safe.run("aura", fine) && runs[0] == 2 && safe.errors() == 0 && !safe.tripped() && safe.lastError().isEmpty(), "reset: rendering resumes");

        Recorder bad = new Recorder();
        bad.endFails = true;
        SafeRender s2 = new SafeRender(bad, 2);
        s2.run("aura", fine);
        check(s2.errors() == 1 && s2.lastError().startsWith("aura/end"), "a fault in end() is counted too: " + s2.lastError());
        check(RenderBridge.NONE.drawCalls() == 0 && RenderBridge.NONE.texture("x", new byte[0]) == 0, "the null bridge draws nothing");
        check(skidded.core.cosmetics.ModelBridge.NONE.dimension().isEmpty() && !skidded.core.cosmetics.ModelBridge.NONE.readLocal(new skidded.core.cosmetics.AvatarState(), 0f), "the null model bridge: no player");
    }

    // --- the module, on a real folder

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static void write(Path p, String text, long stamp) throws IOException {
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
        check(p.toFile().setLastModified(stamp), "file date set");
    }

    private static void ticks(ModuleManager m, int n) {
        for (int i = 0; i < n; i++) m.tick();
    }

    private static void module() throws IOException {
        Path dir = Files.createTempDirectory("skidded-cosmetics-check");
        try {
            FakeHost host = new FakeHost("1.21.11");
            ModuleManager m = new ModuleManager(host, new EventBus(), new Config(), new Random(1), dir);
            Cosmetics module = new Cosmetics();
            m.register(module);
            Path file = dir.resolve("cosmetics").resolve("config.json");
            check(Files.exists(file) && normalized(read(file)).equals(normalized(CosmeticsConfig.defaultJson())), "first launch: config.json written with its defaults");
            check(Files.exists(dir.resolve("cosmetics").resolve("config.schema.json")) && normalized(read(dir.resolve("cosmetics").resolve("config.schema.json"))).equals(normalized(Schema.v1().describe())),
                    "config.schema.json written alongside");
            check(!module.isEnabled() && host.printed.isEmpty(), "nothing displayed while it is disabled");

            host.keysDown.add("F9");
            m.tick();
            check(module.isEnabled(), "F9 enables the module");
            check(host.printed.contains("Cosmetics: enabled") && host.printed.contains("[cosmetics] preset base, key F9 to toggle"), "activation message: " + host.printed);
            host.keysDown.remove("F9");
            m.tick();

            host.printed.clear();
            check(m.command(".cosmetics") && host.printed.size() == 2 && host.printed.get(0).equals("[cosmetics] preset base (available: [base, sober, max])"), "state: " + host.printed);
            host.printed.clear();
            m.command(".cosmetics preset sober");
            check(host.printed.equals(Arrays.asList("[cosmetics] preset sober")), "sober preset: " + host.printed);
            check(Json.str(Json.get(Json.parse(read(file)), "active_preset"), "").equals("sober"), "the choice is rewritten in the file");
            check(normalized(read(file)).contains("\"max_particles\": 220"), "the rest of the file is kept");
            host.printed.clear();
            m.command(".cosmetics preset nope");
            check(host.printed.size() == 1 && host.printed.get(0).equals("[cosmetics] unknown preset: nope (available: [base, sober, max])"), "unknown preset: " + host.printed);
            host.printed.clear();
            m.command(".cosmetics preset");
            check(host.printed.size() == 1 && host.printed.get(0).equals("[cosmetics] presets: [base, sober, max] (active: sober)"), "list of presets: " + host.printed);
            m.command(".cosmetics bizarre");
            check(host.printed.get(host.printed.size() - 1).equals("[cosmetics] usage: .cosmetics [reload | preset <name>]"), "usage");

            // hot reload: an invalid file is rejected, the old config stays
            host.printed.clear();
            long t0 = file.toFile().lastModified();
            m.command(".cosmetics reload");   // the check restarts from zero
            host.printed.clear();
            write(file, normalized(read(file)).replaceFirst("\"intensity\": 0.6", "\"intensity\": 1.7"), t0 + 5000);
            ticks(m, 19);
            check(host.printed.isEmpty(), "no read before reload_poll_ticks: " + host.printed);
            ticks(m, 1);
            check(host.printed.size() == 2 && host.printed.get(0).equals("[cosmetics] error auras/ground_ring/intensity = 1.7: out of range [0, 1] (default 0.6)")
                    && host.printed.get(1).equals("[cosmetics] config rejected (file changed): the previous one stays active"), "config rejected: " + host.printed);
            host.printed.clear();
            ticks(m, 60);
            check(host.printed.isEmpty(), "the same error does not repeat: " + host.printed);

            // a file over 1 MB cannot be read: one message, not one per check
            String rejected = read(file);
            StringBuilder big = new StringBuilder();
            while (big.length() <= 1024 * 1024) big.append("                ");
            write(file, big.toString(), t0 + 7000);
            ticks(m, 20);
            check(host.printed.size() == 1 && host.printed.get(0).startsWith("[cosmetics] unreadable config: "), "file over 1 MB: " + host.printed);
            host.printed.clear();
            ticks(m, 60);
            check(host.printed.isEmpty(), "the read error does not repeat: " + host.printed);
            write(file, rejected, t0 + 7500);
            ticks(m, 20);
            check(host.printed.size() == 2 && host.printed.get(1).startsWith("[cosmetics] config rejected"), "the file is read again once it changes: " + host.printed);
            host.printed.clear();

            // fixed: reloaded, and the key follows the new config
            write(file, normalized(read(file)).replace("\"intensity\": 1.7", "\"intensity\": 0.25").replace("\"toggle_key\": \"F9\"", "\"toggle_key\": \"F10\"").replace("\"hot_reload\": true", "\"hot_reload\": true, \"typo\": 1"),
                    t0 + 9000);
            ticks(m, 20);
            check(host.printed.size() == 2 && host.printed.get(0).startsWith("[cosmetics] warning typo: unknown key, ignored")
                    && host.printed.get(1).equals("[cosmetics] config loaded (file changed): preset sober"), "config reloaded with a warning: " + host.printed);
            host.printed.clear();
            host.keysDown.add("F9");
            m.tick();
            check(module.isEnabled(), "F9 does nothing anymore");
            host.keysDown.remove("F9");
            host.keysDown.add("F10");
            m.tick();
            check(!module.isEnabled(), "F10 toggles: the key followed the file");
            host.keysDown.remove("F10");
            m.tick();
            host.keysDown.add("F10");
            m.tick();
            check(module.isEnabled(), "F10 enables again");
            host.keysDown.remove("F10");
            m.tick();

            // manual reload, even without a change
            host.printed.clear();
            m.command(".cosmetics reload");
            check(host.printed.size() == 2 && host.printed.get(0).startsWith("[cosmetics] warning typo") && host.printed.get(1).equals("[cosmetics] config loaded (command): preset sober"),
                    "forced reload, the file's warning comes back: " + host.printed);

            // config.schema.json that cannot be written (a folder in its place): the config still loads
            Path schema = dir.resolve("cosmetics").resolve("config.schema.json");
            Files.delete(schema);
            Files.createDirectory(schema);
            host.printed.clear();
            m.command(".cosmetics reload");
            check(host.printed.get(0).startsWith("[cosmetics] config.schema.json not written: ")
                    && host.printed.get(host.printed.size() - 1).equals("[cosmetics] config loaded (command): preset sober"), "schema not written, config loaded: " + host.printed);
            Files.delete(schema);
            m.command(".cosmetics reload");
            check(Files.isRegularFile(schema), "schema written again on the next load");

            // hot_reload off: the file is no longer watched
            write(file, normalized(read(file)).replace("\"hot_reload\": true", "\"hot_reload\": false"), t0 + 12000);
            ticks(m, 20);
            host.printed.clear();
            write(file, normalized(read(file)).replace("\"reload_poll_ticks\": 20", "\"reload_poll_ticks\": 40"), t0 + 15000);
            ticks(m, 200);
            check(host.printed.isEmpty(), "hot_reload false: no reload: " + host.printed);

            // a deleted file is recreated with its defaults on manual reload
            Files.delete(file);
            m.command(".cosmetics reload");
            check(Files.exists(file) && normalized(read(file)).equals(normalized(CosmeticsConfig.defaultJson())), "deleted file: recreated with the defaults");

            // an unreadable file erases nothing
            write(file, "pas du json", t0 + 20000);
            host.printed.clear();
            m.command(".cosmetics reload");
            check(host.printed.get(0).startsWith("[cosmetics] error invalid JSON") && host.printed.get(host.printed.size() - 1).contains("the previous one stays active"), "invalid JSON: " + host.printed);
        } finally {
            deleteTree(dir.toFile());
        }

        // without a folder (smoke, tests): defaults in memory, no file, the key works
        FakeHost host = new FakeHost("1.21.11");
        ModuleManager m = new ModuleManager(host, new EventBus(), new Config(), new Random(1));
        Cosmetics module = new Cosmetics();
        m.register(module);
        host.keysDown.add("F9");
        m.tick();
        check(module.isEnabled(), "without a folder: F9 enables");
        ticks(m, 100);
        host.printed.clear();
        m.command(".cosmetics preset max");
        m.command(".cosmetics reload");
        check(host.printed.equals(Arrays.asList("[cosmetics] preset max", "[cosmetics] no file: config in memory")), "without a folder: " + host.printed);
        check(m.errorCount() == 0, "no error");

        // the module is in the client's list, in its category, across the whole matrix
        boolean listed = false;
        for (Module x : skidded.core.module.Modules.create()) listed |= x instanceof Cosmetics && x.category() == Category.COSMETICS;
        check(listed, "Modules.create() contains Cosmetics");
        for (String v : ModuleCheck.MATRIX) {
            FakeHost h = new FakeHost(v);
            ModuleManager mm = new ModuleManager(h, new EventBus(), new Config(), new Random(1));
            Cosmetics c = new Cosmetics();
            mm.register(c);
            check(mm.refusal(c) == null, "Cosmetics available in " + v);
        }
    }

    private static String normalized(String text) {
        return text.replace("\r", "");
    }

    private static void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteTree(c);
        }
        if (!f.delete()) f.deleteOnExit();
    }

    // --- shipped files

    private static byte[] resource(String name) throws IOException {
        InputStream in = CosmeticsCheck.class.getResourceAsStream("/skidded/cosmetics/" + name);
        check(in != null, "shipped resource: " + name);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String sha256(String text) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void shipped() throws IOException {
        String config = normalized(new String(resource("config/config.json"), StandardCharsets.UTF_8));
        check(config.equals(normalized(CosmeticsConfig.defaultJson())), "shipped config/config.json = what the code generates (rerun CosmeticsGen)");
        String doc = normalized(new String(resource("config/config.schema.json"), StandardCharsets.UTF_8));
        check(doc.equals(normalized(Schema.v1().describe())), "shipped config/config.schema.json = what the code generates (rerun CosmeticsGen)");

        String rigText = normalized(new String(resource("model/rig.json"), StandardCharsets.UTF_8));
        check(sha256(rigText).equals(RIG_SHA256), "rig.json is frozen: sha256 " + sha256(rigText));
        check(Json.str(Json.parse("\"\\u00e9\""), "").equals("\u00e9"), "json: \\u escape");
        fails(() -> Json.parse("\"\\u-001\""), "json: signed \\u rejected");
        fails(() -> Json.parse("\"\\u+0e9\""), "json: \\u with a plus rejected");
        Map<String, Object> rig = Json.obj(Json.parse(rigText));
        check("skidded-rig/1".equals(rig.get("format")) && Json.integer(rig.get("height"), 0) == 32, "format and height of the rig");
        List<Object> bones = Json.arr(rig.get("bones"));
        check(bones.size() == 24, "24 bones: " + bones.size());
        java.util.Map<String, String> parent = new java.util.LinkedHashMap<String, String>();
        java.util.Map<String, float[]> pivot = new java.util.HashMap<String, float[]>();
        for (Object o : bones) {
            String name = Json.str(Json.get(o, "name"), "");
            check(name.matches("[a-z][a-z0-9_]*(\\.[LR])?") && !parent.containsKey(name), "valid and unique bone name: " + name);
            Object p = Json.get(o, "parent");
            check(p == null ? parent.isEmpty() : parent.containsKey(p), "the parent of " + name + " is declared before it");
            parent.put(name, p == null ? "" : (String) p);
            List<Object> pv = Json.arr(Json.get(o, "pivot"));
            check(pv.size() == 3, "pivot of " + name);
            pivot.put(name, new float[] {(float) Json.num(pv.get(0), Double.NaN), (float) Json.num(pv.get(1), Double.NaN), (float) Json.num(pv.get(2), Double.NaN)});
        }
        String[][] chain = {{"hips", "root"}, {"spine", "hips"}, {"chest", "spine"}, {"neck", "chest"}, {"head", "neck"}};
        for (String[] c : chain) check(parent.get(c[0]).equals(c[1]), c[0] + " under " + c[1]);
        for (String side : new String[] {".L", ".R"}) {
            String[][] limb = {{"clavicle", "chest"}, {"arm", "clavicle"}, {"forearm", "arm"}, {"hand", "forearm"}, {"arm_twist", "arm"},
                {"thigh", "hips"}, {"shin", "thigh"}, {"foot", "shin"}, {"thigh_twist", "thigh"}};
            for (String[] l : limb) {
                String want = l[1].equals("chest") || l[1].equals("hips") ? l[1] : l[1] + side;
                check(parent.get(l[0] + side).equals(want), l[0] + side + " under " + want);
            }
        }
        for (String name : parent.keySet()) {
            if (!name.endsWith(".L")) continue;
            float[] l = pivot.get(name), r = pivot.get(name.substring(0, name.length() - 2) + ".R");
            check(r != null && l[0] == -r[0] && l[1] == r[1] && l[2] == r[2], "symmetric pivots: " + name);
        }
        float[] head = pivot.get("head"), shoulderL = pivot.get("arm.L"), shoulderR = pivot.get("arm.R"), hips = pivot.get("hips");
        nearF(13.5, shoulderL[0] - shoulderR[0], 1e-6, "shoulders: 1.35 x the 10 px head");
        nearF(14, hips[1], 1e-6, "hips at 14 px: 14 px legs");
        nearF(22, head[1], 1e-6, "head at the top of the 22 px body: 10 px of head for 22 of body, 1:2.2");
        check(new HashSet<String>(parent.keySet()).containsAll(Arrays.asList("arm_twist.L", "arm_twist.R", "thigh_twist.L", "thigh_twist.R")), "twist bones at the shoulders and hips");
    }
}
