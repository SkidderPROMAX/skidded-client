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
 * Contrôles du module cosmétique, Lot 0 : touches liées, schéma et validateur de config.json, presets, géométrie et maillages (rotation à
 * 90° sur chaque axe), cache de maillages, isolation des fautes de rendu, module complet sur un vrai dossier (création, touche, preset,
 * rechargement à chaud), rig figé, fichiers livrés identiques au code qui les génère.
 */
final class CosmeticsCheck {
    /** SHA-256 de rig.json, retours à la ligne retirés : le rig est figé, le changer se décide puis se recopie ici. */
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
    }

    static void nearF(double expected, double actual, double tolerance, String what) {
        check(Math.abs(expected - actual) <= tolerance, what + " : attendu " + expected + ", obtenu " + actual);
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

    // --- touches liées

    @Supported(from = "1.8.9")
    static final class Bound extends Module {
        int enables;
        int disables;
        int ticks;

        Bound() {
            super(Category.COSMETICS, "touche", Capability.KEYBOARD);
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
        check(Keys.names().size() == 13 && Keys.valid("F9") && Keys.valid("INSERT") && !Keys.valid("K") && !Keys.valid(null) && !Keys.valid("f9"), "noms de touches");
        check(Keys.glfw("F1") == 290 && Keys.glfw("F9") == 298 && Keys.glfw("F12") == 301 && Keys.glfw("INSERT") == 260, "codes GLFW");
        fails(() -> Keys.glfw("K"), "glfw refuse une touche qui s'ecrit");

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
        check(!bound.isEnabled() && bound.ticks == 0, "rien sans appui");
        host.keysDown.add("F9");
        m.tick();
        check(bound.isEnabled() && bound.enables == 1 && saved[0] == 1, "F9 active un module desactive");
        check(host.printed.size() == 1 && host.printed.get(0).equals("Bound : active"), "la bascule est annoncee : " + host.printed);
        m.tick();
        m.tick();
        check(bound.isEnabled() && bound.enables == 1 && bound.disables == 0 && saved[0] == 1, "touche tenue : une seule bascule");
        host.keysDown.remove("F9");
        m.tick();
        host.keysDown.add("F9");
        m.tick();
        check(!bound.isEnabled() && bound.disables == 1 && saved[0] == 2, "second appui : desactive");
        host.keysDown.remove("F9");
        m.tick();

        bound.rebind("F10");
        host.keysDown.add("F9");
        m.tick();
        check(!bound.isEnabled(), "F9 ne fait plus rien apres le changement de touche");
        host.keysDown.add("F10");
        m.tick();
        check(bound.isEnabled(), "F10 active");
        bound.rebind(null);
        host.keysDown.remove("F10");
        m.tick();
        host.keysDown.add("F10");
        m.tick();
        check(bound.isEnabled(), "touche deliee : plus de bascule");
        fails(() -> bound.rebind("K"), "une touche qui s'ecrit est refusee");

        FakeHost noKeyboard = new FakeHost("1.21.11");
        noKeyboard.capabilities = java.util.EnumSet.complementOf(java.util.EnumSet.of(Capability.KEYBOARD));
        ModuleManager m2 = new ModuleManager(noKeyboard, new EventBus(), new Config(), new Random(1));
        Bound b2 = new Bound();
        m2.register(b2);
        noKeyboard.keysDown.add("F9");
        m2.tick();
        check(!b2.isEnabled(), "sans la capacite KEYBOARD, aucune touche n'est lue");

        FakeHost old = new FakeHost("1.7.10");
        ModuleManager m3 = new ModuleManager(old, new EventBus(), new Config(), new Random(1));
        Bound b3 = new Bound();
        m3.register(b3);
        old.keysDown.add("F9");
        m3.tick();
        check(!b3.isEnabled(), "hors plage de versions : la touche ne l'active pas");

        FakeHost broken = new FakeHost("1.21.11");
        broken.keyFault = new IllegalStateException("clavier absent");
        ModuleManager m4 = new ModuleManager(broken, new EventBus(), new Config(), new Random(1));
        m4.register(new Bound());
        m4.tick();
        m4.tick();
        check(m4.errorCount() == 1, "une faute de l'hote coupe les touches une fois, sans sortir : " + m4.errorCount());
    }

    // --- matrices

    private static void mat4() {
        float[] a = new float[16], b = new float[16], c = new float[16], q = new float[4], p = new float[3];
        float[] t = {1, 2, 3}, s = {2, 2, 2};
        Mat4.fromAxisAngle(q, 0, 0, 1, 0, 0f);
        Mat4.fromTrs(a, 0, t, 0, q, 0, s, 0);
        Mat4.point(p, 0, a, 0, new float[] {1, 1, 1}, 0);
        check(p[0] == 3 && p[1] == 4 && p[2] == 5, "fromTrs + point : echelle puis translation");
        check(Mat4.invert(b, 0, a, 0), "matrice inversible");
        Mat4.mul(c, 0, b, 0, a, 0);
        float[] id = new float[16];
        Mat4.identity(id, 0);
        for (int i = 0; i < 16; i++) nearF(id[i], c[i], 1e-5, "inverse * matrice, case " + i);
        Mat4.fromTrs(a, 0, t, 0, q, 0, new float[] {0, 1, 1}, 0);
        check(!Mat4.invert(b, 0, a, 0), "matrice singuliere : refusee");

        // X d'abord, puis Y, puis Z, autour d'axes fixes : Rz * Ry * Rx, ici comparé au produit de trois rotations simples
        float[][] angles = {{90, 90, 0}, {30, -50, 70}, {-120, 45, 15}, {0, 0, 90}, {90, 0, 0}, {0, 90, 0}};
        float rad = (float) (Math.PI / 180.0);
        float[] zero = {0, 0, 0}, one = {1, 1, 1};
        for (float[] e : angles) {
            Mat4.fromEulerZyx(q, 0, e[0] * rad, e[1] * rad, e[2] * rad);
            Mat4.fromTrs(a, 0, zero, 0, q, 0, one, 0);
            float[] rx = rot(1, 0, 0, e[0] * rad), ry = rot(0, 1, 0, e[1] * rad), rz = rot(0, 0, 1, e[2] * rad), tmp = new float[16], want = new float[16];
            Mat4.mul(tmp, 0, ry, 0, rx, 0);
            Mat4.mul(want, 0, rz, 0, tmp, 0);
            for (int i = 0; i < 16; i++) nearF(want[i], a[i], 1e-5, "fromEulerZyx " + Arrays.toString(e) + " case " + i);
        }

        float[] r2 = new float[4], tt = new float[3], ss = new float[3];
        Mat4.fromAxisAngle(q, 0, 0, 1, 0, (float) Math.toRadians(40));
        Mat4.fromTrs(a, 0, new float[] {4, 5, 6}, 0, q, 0, new float[] {1, 2, 3}, 0);
        Mat4.decompose(a, 0, tt, 0, r2, 0, ss, 0);
        nearF(4, tt[0], 1e-5, "decompose : translation x");
        nearF(3, ss[2], 1e-5, "decompose : echelle z");
        nearF(Math.abs(q[1]), Math.abs(r2[1]), 1e-5, "decompose : rotation");
        float[] from = {0, 0, 0, 1}, to = new float[4], mid = new float[4];
        Mat4.fromAxisAngle(to, 0, 0, 0, 1, (float) Math.PI / 2);
        Mat4.slerp(mid, 0, from, 0, to, 0, 0.5f);
        nearF(Math.sin(Math.PI / 8), mid[2], 1e-5, "slerp : la moitie de 90 degres est 45 degres");
        float[] big = {0, 0, 0, 2};
        Mat4.normalize(big, 0);
        nearF(1, big[3], 1e-6, "normalize");
    }

    private static float[] rot(float ax, float ay, float az, float angle) {
        float[] q = new float[4], m = new float[16];
        Mat4.fromAxisAngle(q, 0, ax, ay, az, angle);
        Mat4.fromTrs(m, 0, new float[3], 0, q, 0, new float[] {1, 1, 1}, 0);
        return m;
    }

    // --- schéma et validateur

    private static void schema() {
        Schema s = Schema.v1();
        check(s.size() == 158, "158 parametres au catalogue (voir config.schema.json) : " + s.size());
        Set<String> seen = new HashSet<String>();
        for (Param p : s.params()) {
            check(seen.add(p.path) && s.find(p.path) == p && s.params().get(p.index) == p, "chemin unique et index coherent : " + p.path);
            boolean root = p.segments[0].equals("toggle_key") || p.segments[0].equals("hot_reload") || p.segments[0].equals("reload_poll_ticks") || p.segments[0].equals("safety");
            check(p.global == root, "global = reglage de l'ensemble : " + p.path);
            check(!p.doc.isEmpty(), "documente : " + p.path);
        }
        fails(() -> Schema.v1().find("auras/ground_ring/nope"), "chemin inconnu");
        Values d = s.defaults();
        check(d.flag(s.find("hot_reload")) && d.integer(s.find("reload_poll_ticks")) == 20 && d.text(s.find("toggle_key")).equals("F9"), "defauts lus par descripteur");
        nearF(0.6, d.num(s.find("auras/ground_ring/intensity")), 1e-12, "defaut d'une intensite");
        check(d.integer(s.find("performance/draw_call_budget")) == 12 && d.integer(s.find("performance/triangle_budget")) == 4500 && d.integer(s.find("performance/max_particles")) == 220,
                "budgets du cahier des charges");
        check(d.num(s.find("performance/lod_distance")) == 32 && d.num(s.find("performance/aura_distance")) == 64 && d.num(s.find("performance/cull_distance")) == 96,
                "distances de LOD du cahier des charges");
        check(Schema.SLOTS.size() == 8 && Schema.AURAS.size() == 3 && Schema.ORBITERS == 5, "huit emplacements, trois couches, cinq orbiteurs");
        check(s.defaults() != s.defaults(), "defaults() rend un objet neuf");
    }

    private static CosmeticsConfig.Result parseWith(String patch) {
        // le fichier par défaut, avec un fragment de plus à la fin de l'objet : une clé en double, la dernière gagne
        String base = CosmeticsConfig.defaultJson();
        return CosmeticsConfig.parse(base.substring(0, base.lastIndexOf('}')) + "," + patch + "}");
    }

    private static void validator() {
        CosmeticsConfig.Result ok = CosmeticsConfig.parse(CosmeticsConfig.defaultJson());
        check(ok.config != null && ok.issues.isEmpty(), "le fichier par defaut est valide sans avertissement : " + ok.issues);
        check(ok.config.activeName().equals("base") && ok.config.presetNames().equals(Arrays.asList("base", "sober", "max")), "presets livres : " + ok.config.presetNames());
        check(CosmeticsConfig.defaults().activeName().equals("base"), "defaults()");

        CosmeticsConfig.Result bad = CosmeticsConfig.parse("{ \"version_schema\": 1, ");
        check(bad.config == null && has(bad.issues, true, "JSON invalide"), "JSON coupe : " + bad.issues);
        check(CosmeticsConfig.parse("[1]").config == null && has(CosmeticsConfig.parse("[1]").issues, true, "la racine doit etre un objet"), "racine : un tableau");
        check(CosmeticsConfig.parse("{}").config == null && has(CosmeticsConfig.parse("{}").issues, true, "version_schema : absent (attendu 1)"), "version_schema absent");
        check(has(CosmeticsConfig.parse("{\"version_schema\": 2}").issues, true, "schema plus recent que ce client"), "schema 2 : plus recent");
        check(has(CosmeticsConfig.parse("{\"version_schema\": 0}").issues, true, "schema obsolete"), "schema 0 : obsolete");
        check(has(CosmeticsConfig.parse("{\"version_schema\": \"1\"}").issues, true, "attendu l'entier 1"), "schema en texte");
        CosmeticsConfig.Result minimal = CosmeticsConfig.parse("{\"version_schema\": 1}");
        check(minimal.config != null && minimal.issues.isEmpty(), "tout le reste prend son defaut");
        check(minimal.config.active().integer(Schema.v1().find("performance/max_particles")) == 220, "defaut applique");

        // le message cité dans le cahier des charges : chemin, valeur lue, plage, défaut
        CosmeticsConfig.Result range = parseWith("\"auras\": {\"ground_ring\": {\"intensity\": 1.7}}");
        check(range.config == null && has(range.issues, true, "auras/ground_ring/intensity = 1.7 : hors plage [0 ; 1] (defaut 0.6)"), "plage : " + range.issues);
        check(has(parseWith("\"hot_reload\": \"oui\"").issues, true, "hot_reload = \"oui\" : attendu true ou false (defaut true)"), "type booleen");
        check(has(parseWith("\"reload_poll_ticks\": 20.5").issues, true, "reload_poll_ticks = 20.5 : attendu un entier dans [5 ; 1200] (defaut 20)"), "entier");
        check(has(parseWith("\"reload_poll_ticks\": 4").issues, true, "reload_poll_ticks = 4 : hors plage [5 ; 1200] (defaut 20)"), "borne entiere");
        CosmeticsConfig.Result mood = parseWith("\"skybox\": {\"mood\": \"foo\"}");
        check(has(mood.issues, true, "skybox/mood = \"foo\" : valeur non permise, attendu l'une de [nebula, painted_storm, night_city] (defaut \"nebula\")"), "choix : " + mood.issues);
        check(has(parseWith("\"toggle_key\": \"K\"").issues, true, "toggle_key = \"K\" : valeur non permise, attendu l'une de [F1,"), "touche qui s'ecrit refusee");
        check(has(parseWith("\"avatar\": {\"model\": \"Steve HD\"}").issues, true, "avatar/model = \"Steve HD\" : valeur non permise, attendu un identifiant [a-z0-9_]"), "identifiant libre");
        check(has(parseWith("\"avatar\": 3").issues, true, "avatar = 3 : attendu un objet { ... }"), "objet attendu");
        check(has(parseWith("\"skybox\": {\"rotation\": 0.5}").issues, true, "skybox/rotation = 0.5 : hors plage [0 ; 0.02] (defaut 0.004)"), "rotation du ciel bornee a 0,02");
        check(has(parseWith("\"performance\": {\"max_particles\": 221}").issues, true, "hors plage [0 ; 220]"), "plafond de 220 particules");
        check(has(parseWith("\"performance\": {\"triangle_budget\": 4501}").issues, true, "hors plage [300 ; 4500]"), "plafond de 4500 triangles");
        check(has(parseWith("\"performance\": {\"draw_call_budget\": 13}").issues, true, "hors plage [1 ; 12]"), "plafond de 12 appels de dessin");

        CosmeticsConfig.Result many = parseWith("\"auras\": {\"ground_ring\": {\"intensity\": 2, \"hue\": 400, \"direction\": \"left\"}}, \"hit_fx\": {\"shake\": -1}");
        check(many.config == null && count(many.issues, true) == 4, "toutes les erreurs d'un coup : " + many.issues);

        CosmeticsConfig.Result unknown = parseWith("\"auras\": {\"ground_rng\": {\"enabled\": false}}");
        check(unknown.config != null && count(unknown.issues, true) == 0 && has(unknown.issues, false, "auras/ground_rng : cle inconnue, ignoree (vouliez-vous dire \"ground_ring\" ?)"),
                "cle inconnue : avertissement avec suggestion : " + unknown.issues);
        check(has(parseWith("\"hot_relod\": true").issues, false, "vouliez-vous dire \"hot_reload\""), "suggestion a la racine");
        check(has(parseWith("\"zzzzzz\": 1").issues, false, "cle inconnue, ignoree") && !has(parseWith("\"zzzzzz\": 1").issues, false, "vouliez-vous"), "pas de suggestion sans voisin");
    }

    private static void presets() {
        Schema s = Schema.v1();
        CosmeticsConfig c = CosmeticsConfig.defaults();
        Values base = c.preset("base"), sober = c.preset("sober"), max = c.preset("max");
        Param particles = s.find("performance/max_particles"), skybox = s.find("skybox/enabled"), count = s.find("orbiters/count"), ring = s.find("auras/ground_ring/intensity");
        check(base.integer(particles) == 220 && sober.integer(particles) == 0 && max.integer(particles) == 220, "particules : base, sobre, max");
        check(base.flag(skybox) && !sober.flag(skybox), "le preset sobre coupe le ciel");
        check(base.integer(count) == 3 && max.integer(count) == 5, "le preset max monte les orbiteurs a 5");
        check(base.num(ring) == 0.6 && max.num(ring) == 1, "le preset max monte l'aura");
        for (String off : new String[] {"cosmetics/enabled", "orbiters/enabled", "hit_fx/enabled", "walk_fx/enabled", "auras/ground_ring/enabled", "auras/body_veil/enabled", "auras/head_halo/enabled"}) {
            check(!sober.flag(s.find(off)), "sobre : " + off + " coupe");
        }
        check(sober.flag(s.find("avatar/enabled")) && sober.flag(s.find("emotes/enabled")), "sobre : l'avatar et ses emotes restent");
        check(c.active() == base && c.select("sober") && c.active() == sober && c.activeName().equals("sober"), "select");
        check(!c.select("inconnu") && c.activeName().equals("sober"), "un preset inconnu ne change rien");

        // un preset part de la base du fichier, pas des valeurs par defaut ; un preset peut en ecraser un autre champ sans toucher la base
        String text = CosmeticsConfig.defaultJson().replace("\"lod_distance\": 32", "\"lod_distance\": 20").replace("\"active_preset\": \"base\"", "\"active_preset\": \"sober\"");
        CosmeticsConfig.Result r = CosmeticsConfig.parse(text);
        Param lod = s.find("performance/lod_distance");
        check(r.config != null && r.config.activeName().equals("sober") && r.config.active().num(lod) == 20 && r.config.preset("max").num(lod) == 20, "preset = base du fichier + ses valeurs");
        String withOwn = CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"mien\": {\"performance\": {\"lod_distance\": 8}}, ");
        CosmeticsConfig.Result mine = CosmeticsConfig.parse(withOwn);
        check(mine.config != null && mine.config.preset("mien").num(lod) == 8 && mine.config.preset("base").num(lod) == 32, "preset personnel : ne touche pas la base");
        check(mine.config.presetNames().equals(Arrays.asList("base", "mien", "sober", "max")), "ordre du fichier : " + mine.config.presetNames());

        CosmeticsConfig.Result global = CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"toggle_key\": \"F2\"}, "));
        check(global.config == null && has(global.issues, true, "presets/x/toggle_key : reglage global : un preset ne peut pas le redefinir"), "un preset ne change pas la touche : " + global.issues);
        CosmeticsConfig.Result special = CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"presets\": {}}, "));
        check(has(special.issues, true, "presets/x/presets : interdit dans un preset"), "pas de preset dans un preset");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"base\": {}, ")).issues, true, "\"base\" est reserve"), "base est reserve");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"Gros\": {}, ")).issues, true, "nom de preset invalide"), "nom de preset invalide");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": 3, ")).issues, true, "presets/x : attendu un objet"), "preset qui n'est pas un objet");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"active_preset\": \"base\"", "\"active_preset\": \"nope\"")).issues, true,
                "active_preset = \"nope\" : preset inconnu (disponibles : [base, sober, max])"), "active_preset inconnu");
        check(has(CosmeticsConfig.parse(CosmeticsConfig.defaultJson().replace("\"presets\": {", "\"presets\": {\"x\": {\"performance\": {\"lod_distance\": 999}}, ")).issues, true,
                "presets/x/performance/lod_distance = 999 : hors plage [4 ; 128] (defaut 32)"), "une valeur de preset est validee comme les autres");
    }

    // --- géométrie

    private static final String GEO = "{\"format\":\"skidded-geo/1\",\"texture_size\":[128,128],"
            + "\"bones\":[{\"name\":\"root\"},{\"name\":\"torso\",\"parent\":\"root\",\"pivot\":[0,14,0]},{\"name\":\"head\",\"parent\":\"torso\",\"pivot\":[0,22,0]}],"
            + "\"cubes\":["
            + "{\"bone\":\"head\",\"origin\":[-4,22,-4],\"size\":[8,8,8],\"uv\":[0,0]},"
            + "{\"bone\":\"torso\",\"origin\":[-3,14,-2],\"size\":[6,8,4],\"uv\":[32,0]},"
            + "{\"bone\":\"head\",\"origin\":[-1,30,-1],\"size\":[2,2,2],\"uv\":[64,0],\"rotation\":[0,45,0],\"detail\":true}]}";

    private static Geometry geo(String json) {
        Geometry.Result r = Geometry.parse(json);
        check(r.geometry != null, "geometrie valide : " + head(r.issues));
        return r.geometry;
    }

    /** Les trois premiers problèmes : un message de contrôle ne doit pas faire des pages. */
    private static String head(List<Issue> issues) {
        return issues.subList(0, Math.min(3, issues.size())) + (issues.size() > 3 ? " (+" + (issues.size() - 3) + ")" : "");
    }

    private static List<Issue> geoIssues(String json) {
        Geometry.Result r = Geometry.parse(json);
        check(r.geometry == null, "geometrie refusee");
        return r.issues;
    }

    /** Une géométrie à un os et un cube, sur une texture de 64 x 64. */
    private static String oneCube(String cubeFields) {
        return "{\"texture_size\":[64,64],\"bones\":[{\"name\":\"root\"}],\"cubes\":[{\"bone\":\"root\"," + cubeFields + "}]}";
    }

    private static void geometry() {
        Geometry g = geo(GEO);
        check(g.textureWidth() == 128 && g.textureHeight() == 128 && g.boneCount() == 3 && g.boneName(2).equals("head"), "entete et os");
        check(g.triangles(0) == 36 && g.triangles(1) == 24, "triangles : complet 36, basse definition 24 (le cube detail en moins)");
        check(Geometry.parse("{\"texture_size\":[128,128],\"bones\":[{\"name\":\"a\"}],\"cubes\":[{\"bone\":\"a\",\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0]}]}").geometry != null, "format facultatif");

        check(has(geoIssues(GEO.replace("skidded-geo/1", "autre/9")), true, "format = \"autre/9\" : attendu \"skidded-geo/1\""), "format");
        check(has(geoIssues(GEO.replace("\"texture_size\":[128,128],", "")), true, "texture_size : absent"), "texture_size absent");
        check(has(geoIssues(GEO.replace("[128,128]", "[128.5,128]")), true, "texture_size = [128.5,128] : attendu deux entiers"), "texture_size fractionnaire");
        check(has(geoIssues(GEO.replace("[128,128]", "[8192,128]")), true, "entre 1 et 4096"), "texture trop grande");
        check(has(geoIssues(GEO.replace("\"name\":\"torso\"", "\"name\":\"Torse\"")), true, "bones[1] : name = \"Torse\" : attendu snake_case"), "nom d'os invalide");
        check(has(geoIssues(GEO.replace("\"name\":\"head\"", "\"name\":\"torso\"")), true, "bones[2] : os \"torso\" en double"), "os en double");
        check(has(geoIssues(GEO.replace("\"parent\":\"root\"", "\"parent\":\"head\"")), true, "bones[1] : parent = \"head\" : inconnu ou declare apres l'os"), "parent declare apres");
        check(has(geoIssues(GEO.replace("\"bone\":\"torso\"", "\"bone\":\"jambe\"")), true, "cubes[1] : bone = \"jambe\" : os inconnu"), "cube sur un os inconnu");
        check(has(geoIssues(GEO.replace("[64,0]", "[124,0]")), true, "cubes[2] (os head)/uv : face north [130, 2, 2, 2] sort de la texture 128x128"), "uv hors texture : " + geoIssues(GEO.replace("[64,0]", "[124,0]")));
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[-1,2,2],\"uv\":[0,0]")), true, "une taille ne peut pas etre negative"), "taille negative");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[0,0,2],\"uv\":[0,0]")), true, "volume nul"), "volume nul");
        check(has(geoIssues(oneCube("\"origin\":[0,0],\"size\":[1,1,1],\"uv\":[0,0]")), true, "cubes[0] (os root)/origin = [0,0] : attendu 3 nombres"), "origin a deux nombres");
        check(has(geoIssues(oneCube("\"size\":[1,1,1],\"uv\":[0,0]")), true, "cubes[0] (os root)/origin : absent"), "origin absent");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1]")), true, "attendu [u, v] ou un objet"), "uv absent");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{\"devant\":[0,0,1,1]}")), true, "face \"devant\" inconnue"), "face inconnue");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{}")), true, "au moins une face attendue"), "uv vide");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":{\"south\":[0,0,0,4]}")), true, "largeur et hauteur doivent etre positives"), "face sans surface");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"inflate\":9")), true, "inflate : attendu un nombre entre -1 et 4"), "inflate");
        check(has(geoIssues(oneCube("\"origin\":[0,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"detail\":1")), true, "detail : attendu true ou false"), "detail");
        check(has(geoIssues("{}"), true, "bones : attendu un tableau non vide d'os") && has(geoIssues("{}"), true, "cubes : attendu un tableau non vide de cubes"), "ni os ni cubes");
        check(has(geoIssues("{"), true, "JSON invalide") && has(geoIssues("3"), true, "la racine doit etre un objet"), "JSON invalide");

        // budget : 375 cubes = 4 500 triangles passent, 376 sont refuses
        check(geoCubes(375).triangles(0) == 4500, "375 cubes : 4500 triangles, le budget");
        List<Issue> over = geoIssues(geoCubesJson(376));
        check(has(over, true, "4512 triangles pour un budget de 4500"), "budget depasse : " + over);

        // un plan : seules les faces dessus et dessous ont une surface ; une face par objet : deux triangles
        check(geo(oneCube("\"origin\":[0,0,0],\"size\":[4,0,4],\"uv\":[0,0]")).triangles(0) == 4, "un plan : dessus et dessous");
        check(geo(oneCube("\"origin\":[0,0,0],\"size\":[4,4,4],\"uv\":{\"south\":[0,0,4,4]}")).triangles(0) == 2, "une face : deux triangles");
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

    // --- maillage

    private static void mesh() {
        Geometry g = geo(GEO);
        GeoMesh m = GeoMesh.build(g, 0);
        check(m.vertexCount == 72 && m.triangleCount == 36 && m.idx.length == 108 && m.pos.length == 216 && m.uv.length == 144 && m.bone.length == 72, "taille du maillage");
        GeoMesh low = GeoMesh.build(g, 1);
        check(low.vertexCount == 48 && low.triangleCount == 24, "basse definition : sans le cube detail");
        check(m.boneNames[2].equals("head") && m.boneParent[2] == 1 && m.boneParent[0] == -1 && m.bonePivot[7] == 22f, "os et pivots du maillage");
        check(m.bytes() == 4 * (216 + 216 + 144) + 2 * 108 + 72, "taille en octets");

        for (GeoMesh mesh : new GeoMesh[] {m, low}) {
            for (int i = 0; i < mesh.idx.length; i++) check(mesh.idx[i] >= 0 && mesh.idx[i] < mesh.vertexCount, "indice dans le maillage");
            for (float f : mesh.pos) check(!Float.isNaN(f) && !Float.isInfinite(f), "position finie");
            for (int v = 0; v < mesh.vertexCount; v++) {
                check(mesh.bone[v] >= 0 && mesh.bone[v] < 3, "os du sommet");
                float len = (float) Math.sqrt(mesh.nrm[v * 3] * mesh.nrm[v * 3] + mesh.nrm[v * 3 + 1] * mesh.nrm[v * 3 + 1] + mesh.nrm[v * 3 + 2] * mesh.nrm[v * 3 + 2]);
                nearF(1, len, 1e-5, "normale unitaire");
                check(mesh.uv[v * 2] >= 0 && mesh.uv[v * 2] <= 1 && mesh.uv[v * 2 + 1] >= 0 && mesh.uv[v * 2 + 1] <= 1, "uv normalises");
            }
            // sens des triangles : antihoraire vu de l'exterieur, c'est-a-dire le produit vectoriel va dans le sens de la normale
            for (int t = 0; t < mesh.triangleCount; t++) {
                int a = mesh.idx[t * 3], b = mesh.idx[t * 3 + 1], c = mesh.idx[t * 3 + 2];
                float[] e1 = {mesh.pos[b * 3] - mesh.pos[a * 3], mesh.pos[b * 3 + 1] - mesh.pos[a * 3 + 1], mesh.pos[b * 3 + 2] - mesh.pos[a * 3 + 2]};
                float[] e2 = {mesh.pos[c * 3] - mesh.pos[a * 3], mesh.pos[c * 3 + 1] - mesh.pos[a * 3 + 1], mesh.pos[c * 3 + 2] - mesh.pos[a * 3 + 2]};
                float cx = e1[1] * e2[2] - e1[2] * e2[1], cy = e1[2] * e2[0] - e1[0] * e2[2], cz = e1[0] * e2[1] - e1[1] * e2[0];
                float dot = cx * mesh.nrm[a * 3] + cy * mesh.nrm[a * 3 + 1] + cz * mesh.nrm[a * 3 + 2];
                check(dot > 1e-4f, "triangle " + t + " tourne vers l'exterieur : " + dot);
            }
        }

        // le cube de tete : origine (-4, 22, -4), taille 8, uv [0, 0] sur 128 x 128 ; faces dans l'ordre north, south, east, west, up, down
        float u8 = 8f / 128f, u16 = 16f / 128f, u24 = 24f / 128f, u32 = 32f / 128f;
        vertex(m, 4, -4, 30, 4, u8, u8, "south, haut-gauche (la face de l'avatar, regard vers +Z)");
        vertex(m, 6, 4, 22, 4, u16, u16, "south, bas-droit");
        vertex(m, 0, 4, 30, -4, u24, u8, "north, haut-gauche (le dos : sa gauche est la droite de l'ecran vue de dos)");
        vertex(m, 2, -4, 22, -4, u32, u16, "north, bas-droit");
        vertex(m, 8, 4, 30, 4, u16, u8, "east (cote gauche de l'avatar), haut-gauche");
        vertex(m, 12, -4, 30, -4, 0f, u8, "west (cote droit de l'avatar), haut-gauche");
        vertex(m, 16, -4, 30, -4, u8, 0f, "up, haut-gauche : le devant est en bas de la face");
        vertex(m, 18, 4, 30, 4, u16, u8, "up, bas-droit");
        vertex(m, 20, -4, 22, 4, u16, 0f, "down, haut-gauche : le devant est en haut de la face");
        vertex(m, 22, 4, 22, -4, u24, u8, "down, bas-droit");
        check(m.bone[0] == 2 && m.bone[24] == 1 && m.bone[48] == 2, "chaque cube suit son os");

        // dépliage par face : les mêmes rectangles que l'objet de faces explicite
        GeoMesh explicit = GeoMesh.build(geo("{\"texture_size\":[128,128],\"bones\":[{\"name\":\"root\"}],\"cubes\":[{\"bone\":\"root\",\"origin\":[-4,22,-4],\"size\":[8,8,8],"
                + "\"uv\":{\"north\":[24,8,8,8],\"south\":[8,8,8,8],\"east\":[16,8,8,8],\"west\":[0,8,8,8],\"up\":[8,0,8,8],\"down\":[16,0,8,8]}}]}"), 0);
        for (int i = 0; i < 24; i++) {
            nearF(m.uv[i * 2], explicit.uv[i * 2], 1e-7, "uv de boite = uv par face (u) " + i);
            nearF(m.uv[i * 2 + 1], explicit.uv[i * 2 + 1], 1e-7, "uv de boite = uv par face (v) " + i);
        }
        // inflate : le cube grossit de chaque cote, les uv ne bougent pas
        GeoMesh inflated = GeoMesh.build(geo(oneCube("\"origin\":[0,0,0],\"size\":[2,2,2],\"uv\":[0,0],\"inflate\":0.5")), 0);
        float[] box = bounds(inflated);
        nearF(3, box[3] - box[0], 1e-5, "inflate : largeur 2 + 2 x 0,5");
        nearF(-0.5, box[0], 1e-5, "inflate : bord minimal");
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

    // --- rotation de 90 degrés sur chaque axe

    private static void rotation() {
        String cube = "\"origin\":[-1,0,-3],\"size\":[2,4,6],\"uv\":[0,0]";   // 2 x 4 x 6, centre (0, 2, 0)
        float[][] expected = {{2, 4, 6}, {2, 6, 4}, {6, 4, 2}, {4, 2, 6}};
        String[] rotations = {"[0,0,0]", "[90,0,0]", "[0,90,0]", "[0,0,90]"};
        for (int i = 0; i < 4; i++) {
            GeoMesh m = GeoMesh.build(geo(oneCube(cube + ",\"rotation\":" + rotations[i])), 0);
            float[] b = bounds(m);
            nearF(expected[i][0], b[3] - b[0], 1e-4, "90 degres " + rotations[i] + " : etendue x");
            nearF(expected[i][1], b[4] - b[1], 1e-4, "90 degres " + rotations[i] + " : etendue y");
            nearF(expected[i][2], b[5] - b[2], 1e-4, "90 degres " + rotations[i] + " : etendue z");
            nearF(0, (b[3] + b[0]) / 2, 1e-4, "le centre ne bouge pas : x");
            nearF(2, (b[4] + b[1]) / 2, 1e-4, "le centre ne bouge pas : y");
            nearF(0, (b[5] + b[2]) / 2, 1e-4, "le centre ne bouge pas : z");
            // rigide : chaque face garde ses deux arêtes et sa normale reste unitaire et orthogonale à la face
            for (int f = 0; f < 6; f++) {
                int v = f * 4;
                float w = dist(m, v, v + 1), h = dist(m, v, v + 3);
                float[][] dims = {{2, 4}, {2, 4}, {6, 4}, {6, 4}, {2, 6}, {2, 6}};   // north, south, east, west, up, down : largeur x hauteur de la face
                nearF(dims[f][0], w, 1e-4, "arete horizontale de la face " + f + " apres " + rotations[i]);
                nearF(dims[f][1], h, 1e-4, "arete verticale de la face " + f + " apres " + rotations[i]);
            }
            for (int t = 0; t < m.triangleCount; t++) {
                int a = m.idx[t * 3], bb = m.idx[t * 3 + 1], c = m.idx[t * 3 + 2];
                float[] e1 = {m.pos[bb * 3] - m.pos[a * 3], m.pos[bb * 3 + 1] - m.pos[a * 3 + 1], m.pos[bb * 3 + 2] - m.pos[a * 3 + 2]};
                float[] e2 = {m.pos[c * 3] - m.pos[a * 3], m.pos[c * 3 + 1] - m.pos[a * 3 + 1], m.pos[c * 3 + 2] - m.pos[a * 3 + 2]};
                float cx = e1[1] * e2[2] - e1[2] * e2[1], cy = e1[2] * e2[0] - e1[0] * e2[2], cz = e1[0] * e2[1] - e1[1] * e2[0];
                float len = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
                float dot = (cx * m.nrm[a * 3] + cy * m.nrm[a * 3 + 1] + cz * m.nrm[a * 3 + 2]) / len;
                nearF(1, dot, 1e-4, "la normale reste celle de la face apres " + rotations[i]);
            }
        }
        // l'ordre : X d'abord, puis Y (Rz * Ry * Rx). Le coin (1, 4, 3), a (1, 2, 3) du centre, devient (2, -3, -1) du centre, soit (2, -1, -1).
        GeoMesh both = GeoMesh.build(geo(oneCube(cube + ",\"rotation\":[90,90,0]")), 0);
        check(hasVertex(both, 2, -1, -1), "rotation [90, 90, 0] : X puis Y");
        check(!hasVertex(both, 3, 3, 2), "pas l'ordre inverse");
        // pivot explicite : un cube tourne de 90 degres autour de l'origine
        GeoMesh pivot = GeoMesh.build(geo(oneCube("\"origin\":[1,0,0],\"size\":[1,1,1],\"uv\":[0,0],\"pivot\":[0,0,0],\"rotation\":[0,0,90]")), 0);
        float[] pb = bounds(pivot);
        // Rz(90) envoie (x, y) sur (-y, x) : le cube [1, 2] x [0, 1] devient [-1, 0] x [1, 2]
        nearF(-1, pb[0], 1e-5, "pivot explicite : x minimal");
        nearF(0, pb[3], 1e-5, "pivot explicite : x maximal");
        nearF(1, pb[1], 1e-5, "pivot explicite : y minimal");
        nearF(2, pb[4], 1e-5, "pivot explicite : y maximal");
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

    // --- cache de maillages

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
        check(cache.get("a", b) == a && built[0] == 1 && cache.hits() == 1 && cache.misses() == 1, "un seul maillage construit par cle");
        cache.get("b", b);
        cache.get("a", b);   // a redevient le plus recent
        cache.get("c", b);
        check(cache.size() == 2 && cache.evictions() == 1 && built[0] == 3, "limite de 2 maillages : b, le moins recent, part");
        check(cache.get("a", b) == a && built[0] == 3, "a est reste en cache");
        cache.get("b", b);
        check(built[0] == 4, "b a ete evince : reconstruit");
        check(cache.bytes() == 2L * one.bytes(), "octets comptes : " + cache.bytes());

        MeshCache small = new MeshCache(10, one.bytes() + one.bytes() / 2);
        small.get("x", b);
        small.get("y", b);
        check(small.size() == 1 && small.evictions() == 1, "limite en octets : un seul maillage tient");
        check(small.get("y", b) != null && small.size() == 1, "le maillage qu'on vient de construire reste");
        MeshCache tiny = new MeshCache(10, 1);
        check(tiny.get("x", b) != null && tiny.size() == 1, "meme plus gros que la limite, le maillage demande reste");
        cache.clear();
        check(cache.size() == 0 && cache.bytes() == 0, "clear");
        fails(() -> new MeshCache(0, 10), "cache sans place");
    }

    // --- isolation des fautes de rendu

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
            if (endFails) throw new IllegalStateException("fin");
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
        check(safe.run("aura", fine) && runs[0] == 1 && bridge.calls.equals(Arrays.asList("begin", "end")), "section isolee : begin puis end");
        SafeRender.Hook boom = new SafeRender.Hook() {
            @Override
            public void run() {
                throw new IllegalStateException("texture absente");
            }
        };
        check(safe.run("aura", boom) && safe.errors() == 1 && !safe.tripped(), "une exception ne sort pas, elle est comptee");
        check(bridge.calls.equals(Arrays.asList("begin", "end", "begin", "end")), "l'etat GL est restaure meme quand le dessin leve : " + bridge.calls);
        check(safe.lastError().equals("aura : java.lang.IllegalStateException: texture absente"), "derniere faute : " + safe.lastError());
        SafeRender.Hook link = new SafeRender.Hook() {
            @Override
            public void run() {
                throw new NoClassDefFoundError("x");
            }
        };
        safe.run("ciel", link);
        check(safe.errors() == 2, "une erreur de liaison est isolee aussi");
        check(!safe.run("aura", boom) && safe.tripped() && safe.errors() == 3, "a la 3e faute le rendu se coupe");
        int before = bridge.calls.size();
        check(!safe.run("aura", fine) && runs[0] == 1 && bridge.calls.size() == before, "coupe : le crochet ne tourne plus, rien n'est ouvert");
        safe.reset(5);
        check(safe.run("aura", fine) && runs[0] == 2 && safe.errors() == 0 && !safe.tripped() && safe.lastError().isEmpty(), "reset : le rendu reprend");

        Recorder bad = new Recorder();
        bad.endFails = true;
        SafeRender s2 = new SafeRender(bad, 2);
        s2.run("aura", fine);
        check(s2.errors() == 1 && s2.lastError().startsWith("aura/end"), "une faute de end() est comptee aussi : " + s2.lastError());
        check(RenderBridge.NONE.drawCalls() == 0 && RenderBridge.NONE.texture("x", new byte[0]) == 0, "le pont nul ne dessine rien");
        check(skidded.core.cosmetics.ModelBridge.NONE.dimension().isEmpty() && !skidded.core.cosmetics.ModelBridge.NONE.readLocal(new skidded.core.cosmetics.AvatarState(), 0f), "le pont modele nul : pas de joueur");
    }

    // --- le module, sur un vrai dossier

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static void write(Path p, String text, long stamp) throws IOException {
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
        check(p.toFile().setLastModified(stamp), "date du fichier reglee");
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
            check(Files.exists(file) && normalized(read(file)).equals(normalized(CosmeticsConfig.defaultJson())), "premier lancement : config.json ecrit avec ses defauts");
            check(Files.exists(dir.resolve("cosmetics").resolve("config.schema.json")) && normalized(read(dir.resolve("cosmetics").resolve("config.schema.json"))).equals(normalized(Schema.v1().describe())),
                    "config.schema.json ecrit a cote");
            check(!module.isEnabled() && host.printed.isEmpty(), "rien d'affiche tant qu'il est desactive");

            host.keysDown.add("F9");
            m.tick();
            check(module.isEnabled(), "F9 active le module");
            check(host.printed.contains("Cosmetics : active") && host.printed.contains("[cosmetics] preset base, touche F9 pour basculer"), "message d'activation : " + host.printed);
            host.keysDown.remove("F9");
            m.tick();

            host.printed.clear();
            check(m.command(".cosmetics") && host.printed.size() == 2 && host.printed.get(0).equals("[cosmetics] preset base (disponibles : [base, sober, max])"), "etat : " + host.printed);
            host.printed.clear();
            m.command(".cosmetics preset sober");
            check(host.printed.equals(Arrays.asList("[cosmetics] preset sober")), "preset sobre : " + host.printed);
            check(Json.str(Json.get(Json.parse(read(file)), "active_preset"), "").equals("sober"), "le choix est reecrit dans le fichier");
            check(normalized(read(file)).contains("\"max_particles\": 220"), "le reste du fichier est conserve");
            host.printed.clear();
            m.command(".cosmetics preset nope");
            check(host.printed.size() == 1 && host.printed.get(0).equals("[cosmetics] preset inconnu : nope (disponibles : [base, sober, max])"), "preset inconnu : " + host.printed);
            host.printed.clear();
            m.command(".cosmetics preset");
            check(host.printed.size() == 1 && host.printed.get(0).equals("[cosmetics] presets : [base, sober, max] (actif : sober)"), "liste des presets : " + host.printed);
            m.command(".cosmetics bizarre");
            check(host.printed.get(host.printed.size() - 1).equals("[cosmetics] usage : .cosmetics [reload | preset <nom>]"), "usage");

            // rechargement à chaud : un fichier invalide est refusé, l'ancienne config reste
            host.printed.clear();
            long t0 = file.toFile().lastModified();
            m.command(".cosmetics reload");   // le contrôle repart à zéro
            host.printed.clear();
            write(file, normalized(read(file)).replaceFirst("\"intensity\": 0.6", "\"intensity\": 1.7"), t0 + 5000);
            ticks(m, 19);
            check(host.printed.isEmpty(), "pas de lecture avant reload_poll_ticks : " + host.printed);
            ticks(m, 1);
            check(host.printed.size() == 2 && host.printed.get(0).equals("[cosmetics] erreur auras/ground_ring/intensity = 1.7 : hors plage [0 ; 1] (defaut 0.6)")
                    && host.printed.get(1).equals("[cosmetics] config refusee (fichier modifie) : la precedente reste active"), "config refusee : " + host.printed);
            host.printed.clear();
            ticks(m, 60);
            check(host.printed.isEmpty(), "la meme erreur ne se repete pas : " + host.printed);

            // corrigé : rechargé, et la touche suit la nouvelle config
            write(file, normalized(read(file)).replace("\"intensity\": 1.7", "\"intensity\": 0.25").replace("\"toggle_key\": \"F9\"", "\"toggle_key\": \"F10\"").replace("\"hot_reload\": true", "\"hot_reload\": true, \"typo\": 1"),
                    t0 + 9000);
            ticks(m, 20);
            check(host.printed.size() == 2 && host.printed.get(0).startsWith("[cosmetics] avertissement typo : cle inconnue, ignoree")
                    && host.printed.get(1).equals("[cosmetics] config chargee (fichier modifie) : preset sober"), "config rechargee avec un avertissement : " + host.printed);
            host.printed.clear();
            host.keysDown.add("F9");
            m.tick();
            check(module.isEnabled(), "F9 ne fait plus rien");
            host.keysDown.remove("F9");
            host.keysDown.add("F10");
            m.tick();
            check(!module.isEnabled(), "F10 bascule : la touche a suivi le fichier");
            host.keysDown.remove("F10");
            m.tick();
            host.keysDown.add("F10");
            m.tick();
            check(module.isEnabled(), "F10 reactive");
            host.keysDown.remove("F10");
            m.tick();

            // rechargement manuel, même sans changement
            host.printed.clear();
            m.command(".cosmetics reload");
            check(host.printed.size() == 2 && host.printed.get(0).startsWith("[cosmetics] avertissement typo") && host.printed.get(1).equals("[cosmetics] config chargee (commande) : preset sober"),
                    "reload force, l'avertissement du fichier revient : " + host.printed);

            // hot_reload coupé : le fichier n'est plus surveillé
            write(file, normalized(read(file)).replace("\"hot_reload\": true", "\"hot_reload\": false"), t0 + 12000);
            ticks(m, 20);
            host.printed.clear();
            write(file, normalized(read(file)).replace("\"reload_poll_ticks\": 20", "\"reload_poll_ticks\": 40"), t0 + 15000);
            ticks(m, 200);
            check(host.printed.isEmpty(), "hot_reload false : aucun rechargement : " + host.printed);

            // un fichier supprimé est recréé avec ses défauts au rechargement manuel
            Files.delete(file);
            m.command(".cosmetics reload");
            check(Files.exists(file) && normalized(read(file)).equals(normalized(CosmeticsConfig.defaultJson())), "fichier supprime : recree avec les defauts");

            // un fichier illisible n'efface rien
            write(file, "pas du json", t0 + 20000);
            host.printed.clear();
            m.command(".cosmetics reload");
            check(host.printed.get(0).startsWith("[cosmetics] erreur JSON invalide") && host.printed.get(host.printed.size() - 1).contains("la precedente reste active"), "JSON invalide : " + host.printed);
        } finally {
            deleteTree(dir.toFile());
        }

        // sans dossier (smoke, tests) : défauts en mémoire, aucun fichier, la touche marche
        FakeHost host = new FakeHost("1.21.11");
        ModuleManager m = new ModuleManager(host, new EventBus(), new Config(), new Random(1));
        Cosmetics module = new Cosmetics();
        m.register(module);
        host.keysDown.add("F9");
        m.tick();
        check(module.isEnabled(), "sans dossier : F9 active");
        ticks(m, 100);
        host.printed.clear();
        m.command(".cosmetics preset max");
        m.command(".cosmetics reload");
        check(host.printed.equals(Arrays.asList("[cosmetics] preset max", "[cosmetics] aucun fichier : config en memoire")), "sans dossier : " + host.printed);
        check(m.errorCount() == 0, "aucune erreur");

        // le module est dans la liste du client, dans sa catégorie, sur toute la matrice
        boolean listed = false;
        for (Module x : skidded.core.module.Modules.create()) listed |= x instanceof Cosmetics && x.category() == Category.COSMETICS;
        check(listed, "Modules.create() contient Cosmetics");
        for (String v : ModuleCheck.MATRIX) {
            FakeHost h = new FakeHost(v);
            ModuleManager mm = new ModuleManager(h, new EventBus(), new Config(), new Random(1));
            Cosmetics c = new Cosmetics();
            mm.register(c);
            check(mm.refusal(c) == null, "Cosmetics disponible en " + v);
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

    // --- fichiers livrés

    private static byte[] resource(String name) throws IOException {
        InputStream in = CosmeticsCheck.class.getResourceAsStream("/skidded/cosmetics/" + name);
        check(in != null, "ressource livree : " + name);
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
        check(config.equals(normalized(CosmeticsConfig.defaultJson())), "config/config.json livre = ce que le code genere (relancer CosmeticsGen)");
        String doc = normalized(new String(resource("config/config.schema.json"), StandardCharsets.UTF_8));
        check(doc.equals(normalized(Schema.v1().describe())), "config/config.schema.json livre = ce que le code genere (relancer CosmeticsGen)");

        String rigText = normalized(new String(resource("model/rig.json"), StandardCharsets.UTF_8));
        check(sha256(rigText).equals(RIG_SHA256), "rig.json est fige : sha256 " + sha256(rigText));
        Map<String, Object> rig = Json.obj(Json.parse(rigText));
        check("skidded-rig/1".equals(rig.get("format")) && Json.integer(rig.get("height"), 0) == 32, "format et hauteur du rig");
        List<Object> bones = Json.arr(rig.get("bones"));
        check(bones.size() == 24, "24 os : " + bones.size());
        java.util.Map<String, String> parent = new java.util.LinkedHashMap<String, String>();
        java.util.Map<String, float[]> pivot = new java.util.HashMap<String, float[]>();
        for (Object o : bones) {
            String name = Json.str(Json.get(o, "name"), "");
            check(name.matches("[a-z][a-z0-9_]*(\\.[LR])?") && !parent.containsKey(name), "nom d'os valide et unique : " + name);
            Object p = Json.get(o, "parent");
            check(p == null ? parent.isEmpty() : parent.containsKey(p), "le parent de " + name + " est declare avant lui");
            parent.put(name, p == null ? "" : (String) p);
            List<Object> pv = Json.arr(Json.get(o, "pivot"));
            check(pv.size() == 3, "pivot de " + name);
            pivot.put(name, new float[] {(float) Json.num(pv.get(0), Double.NaN), (float) Json.num(pv.get(1), Double.NaN), (float) Json.num(pv.get(2), Double.NaN)});
        }
        String[][] chain = {{"hips", "root"}, {"spine", "hips"}, {"chest", "spine"}, {"neck", "chest"}, {"head", "neck"}};
        for (String[] c : chain) check(parent.get(c[0]).equals(c[1]), c[0] + " sous " + c[1]);
        for (String side : new String[] {".L", ".R"}) {
            String[][] limb = {{"clavicle", "chest"}, {"arm", "clavicle"}, {"forearm", "arm"}, {"hand", "forearm"}, {"arm_twist", "arm"},
                {"thigh", "hips"}, {"shin", "thigh"}, {"foot", "shin"}, {"thigh_twist", "thigh"}};
            for (String[] l : limb) {
                String want = l[1].equals("chest") || l[1].equals("hips") ? l[1] : l[1] + side;
                check(parent.get(l[0] + side).equals(want), l[0] + side + " sous " + want);
            }
        }
        for (String name : parent.keySet()) {
            if (!name.endsWith(".L")) continue;
            float[] l = pivot.get(name), r = pivot.get(name.substring(0, name.length() - 2) + ".R");
            check(r != null && l[0] == -r[0] && l[1] == r[1] && l[2] == r[2], "pivots symetriques : " + name);
        }
        float[] head = pivot.get("head"), shoulderL = pivot.get("arm.L"), shoulderR = pivot.get("arm.R"), hips = pivot.get("hips");
        nearF(13.5, shoulderL[0] - shoulderR[0], 1e-6, "epaules : 1,35 x la tete de 10 px");
        nearF(14, hips[1], 1e-6, "hanches a 14 px : jambes de 14 px");
        nearF(22, head[1], 1e-6, "tete au sommet du corps de 22 px : 10 px de tete pour 22 de corps, 1:2,2");
        check(new HashSet<String>(parent.keySet()).containsAll(Arrays.asList("arm_twist.L", "arm_twist.R", "thigh_twist.L", "thigh_twist.R")), "os de torsion aux epaules et aux hanches");
    }
}
