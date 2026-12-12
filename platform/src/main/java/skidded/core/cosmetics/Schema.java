package skidded.core.cosmetics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import skidded.core.cosmetics.Param.Kind;
import skidded.core.json.Json;
import skidded.core.module.Keys;

/**
 * The catalog of config.json parameters, version 1: the single source of the default file, of its documentation
 * (config.schema.json) and of the validator. Adding a parameter = one line here; a parameter absent from the user's file
 * takes its default, so adding one breaks no existing config and requires no new schema version.
 */
public final class Schema {
    public static final int VERSION = 1;
    /** The eight cosmetic slots, as the specification names them. */
    public static final List<String> SLOTS = Collections.unmodifiableList(Arrays.asList(
            "head", "back", "chest", "ceinture.L", "ceinture.R", "main.L", "main.R", "pieds"));
    public static final List<String> AURAS = Collections.unmodifiableList(Arrays.asList("ground_ring", "body_veil", "head_halo"));
    public static final int ORBITERS = 5;
    private static final List<String> GLOBAL_ROOTS = Arrays.asList("toggle_key", "hot_reload", "reload_poll_ticks", "safety");
    private static final Schema V1 = build();

    /** One level of the file: sub-objects, or a leaf (the parameter). */
    static final class Node {
        final Map<String, Node> children = new LinkedHashMap<String, Node>();
        Param leaf;
    }

    final Node root = new Node();
    private final List<Param> params = new ArrayList<Param>();
    private final Map<String, Param> byPath = new LinkedHashMap<String, Param>();

    private Schema() {
    }

    public static Schema v1() {
        return V1;
    }

    public List<Param> params() {
        return Collections.unmodifiableList(params);
    }

    public int size() {
        return params.size();
    }

    /** The parameter at this path; IllegalArgumentException if it does not exist (a typo in the code, not in the file). */
    public Param find(String path) {
        Param p = byPath.get(path);
        if (p == null) throw new IllegalArgumentException("unknown parameter: " + path);
        return p;
    }

    public Values defaults() {
        Values v = new Values(params.size());
        for (Param p : params) {
            if (p.kind == Kind.TEXT) v.set(p, p.defText);
            else v.set(p, p.def);
        }
        return v;
    }

    // --- building the catalog

    private static Schema build() {
        Schema s = new Schema();
        s.text("toggle_key", "F9", Keys.names(), "Key that toggles the module (F1 to F12 or INSERT: never typed into a text field).");
        s.flag("hot_reload", true, "Reloads this file as soon as it changes on disk.");
        s.integer("reload_poll_ticks", 20, 5, 1200, "Delay between two checks of the file, in game ticks (20 = 1 second).");
        s.integer("safety/max_errors", 3, 1, 20, "Render exceptions tolerated before the module shuts itself off, until the next reload.");

        s.num("performance/lod_distance", 32, 4, 128, "Beyond this distance (blocks), the avatar switches to the low-definition model.");
        s.num("performance/aura_distance", 64, 4, 128, "Beyond this distance (blocks), auras and orbiters are no longer drawn.");
        s.num("performance/cull_distance", 96, 8, 256, "Beyond this distance (blocks), nothing of the avatar is drawn: only the skybox remains.");
        s.integer("performance/draw_call_budget", 12, 1, 12, "Maximum draw calls for the full avatar (12 is the guaranteed maximum).");
        s.integer("performance/triangle_budget", 4500, 300, 4500, "Maximum triangles for the full avatar (4500 is the guaranteed maximum).");
        s.integer("performance/max_particles", 220, 0, 220, "Maximum simultaneous particles, all effects combined (0 = none, no cost).");

        s.flag("avatar/enabled", true, "Replaces the player model with the module's model.");
        s.text("avatar/model", "steve_grotesque_hd", null, "Model identifier (model/ folder).");
        s.integer("avatar/variant", 0, 0, 7, "Texture atlas variant (0 = base atlas).");
        s.flag("avatar/first_person", true, "Also replaces the vanilla arm in first person.");

        s.flag("emotes/enabled", true, "Allows emotes.");
        s.num("emotes/blend_in", 0.15, 0, 1, "Fade-in of an animation, in seconds.");
        s.num("emotes/blend_out", 0.2, 0, 1, "Fade-out of an animation, in seconds.");
        s.text("emotes/easing", "ease_in_out", Arrays.asList("linear", "ease_in", "ease_out", "ease_in_out", "smoothstep", "expo_out", "back_out"),
                "Easing curve of the fades between animations.");

        s.flag("cosmetics/enabled", true, "Shows the cosmetics (the eight slots).");
        for (String slot : SLOTS) {
            s.flag("cosmetics/slots/" + slot + "/enabled", true, "Shows the " + slot + " slot.");
            s.integer("cosmetics/slots/" + slot + "/variant", 0, 0, 1, "Variant of the piece in the " + slot + " slot (0 or 1).");
        }

        double[][] auras = {{0.6, 280, 0.9, 0.6, 0.5}, {0.35, 295, 0.8, 0.65, 0.3}, {0.5, 265, 0.9, 0.7, 0.8}};
        for (int i = 0; i < AURAS.size(); i++) {
            String base = "auras/" + AURAS.get(i);
            s.flag(base + "/enabled", true, "Shows this aura layer.");
            s.num(base + "/intensity", auras[i][0], 0, 1, "Intensity of the layer (0 = invisible).");
            s.hsl(base, auras[i][1], auras[i][2], auras[i][3]);
            s.num(base + "/speed", auras[i][4], 0, 4, "Rotation speed of the layer, in turns per second.");
            s.text(base + "/direction", "cw", Arrays.asList("cw", "ccw"), "Rotation direction: cw (clockwise) or ccw (counter-clockwise).");
        }

        s.flag("orbiters/enabled", true, "Shows the orbiters.");
        s.integer("orbiters/count", 3, 0, ORBITERS, "Number of orbiters shown (the first n of o1 to o5).");
        double[] phases = {0, 120, 240, 60, 180};
        double[] heights = {1.0, 1.3, 0.7, 1.6, 0.4};
        for (int i = 0; i < ORBITERS; i++) {
            String base = "orbiters/o" + (i + 1);
            s.num(base + "/radius", 0.9, 0.3, 3, "Orbit radius, in blocks.");
            s.num(base + "/height", heights[i], -0.5, 2.5, "Height of the orbit center above the feet, in blocks.");
            s.num(base + "/speed", 1.5, -12.6, 12.6, "Angular speed around the player, in radians per second (negative: reverse direction).");
            s.num(base + "/phase", phases[i], 0, 360, "Starting angle, in degrees.");
            s.num(base + "/scale", 0.35, 0.1, 2, "Scale of the piece.");
            s.num(base + "/spin", 2, -12.6, 12.6, "Own rotation of the piece, in radians per second.");
            s.text(base + "/path", "circle", Arrays.asList("circle", "helix"), "Path: circle or helix.");
            s.num(base + "/helix_amplitude", 0.4, 0, 1.5, "Vertical amplitude of the helix, in blocks (ignored for a circle).");
            s.num(base + "/trail", 0.5, 0, 1, "Trail length, proportional to speed (0 = none).");
        }

        s.flag("hit_fx/enabled", true, "Shows the hit effects (when attacking and when taking damage).");
        s.num("hit_fx/shake", 0.08, 0, 0.3, "Amplitude of the shake on impact, in blocks.");
        s.fx("hit_fx/normal", "a normal hit", 0.8, 0, 0, 1, 0.35, 0.5, true);
        s.fx("hit_fx/critical", "a critical hit", 1, 45, 1, 0.55, 0.5, 0.8, true);
        s.fx("hit_fx/blocked", "a blocked hit", 0.6, 200, 0.6, 0.6, 0.25, 0.3, true);

        s.flag("walk_fx/enabled", true, "Shows the walking effects.");
        s.fx("walk_fx/dust", "the dust on foot contact", 0.5, 35, 0.2, 0.6, 0.6, 0.4, true);
        s.fx("walk_fx/sole_trail", "the sole trail", 0.5, 280, 0.9, 0.6, 0.8, 0.5, true);
        s.fx("walk_fx/water_splash", "the splash in water", 0.7, 200, 0.8, 0.7, 0.5, 0.6, true);
        s.fx("walk_fx/block_particles", "the particles of the block under the feet", 0.5, 0, 0, 0, 0.6, 0.5, false);

        s.flag("skybox/enabled", true, "Replaces the sky.");
        s.text("skybox/mood", "nebula", Arrays.asList("nebula", "painted_storm", "night_city"), "Mood: nebula, painted storm or night city.");
        s.text("skybox/format", "cubemap", Arrays.asList("cubemap", "equirect"), "Sky source: cubemap 6 x 1024 or equirectangular 4096 x 2048.");
        s.num("skybox/fade_seconds", 2, 0, 10, "Duration of the fade between two moods, in seconds.");
        s.num("skybox/rotation", 0.004, 0, 0.02, "Slow rotation of the sky, in radians per second.");
        s.text("skybox/sync_aura", "off", Arrays.asList("off", "ground_ring", "body_veil", "head_halo"), "Takes the color of this aura layer (off = the mood's own color).");
        return s;
    }

    private void hsl(String base, double hue, double saturation, double lightness) {
        num(base + "/hue", hue, 0, 360, "HSL hue, in degrees.");
        num(base + "/saturation", saturation, 0, 1, "HSL saturation.");
        num(base + "/lightness", lightness, 0, 1, "HSL lightness.");
    }

    /** An effect: switch, intensity, HSL color (unless it comes from the game), duration and density. Intensity 0 or density 0 = effect with no cost. */
    private void fx(String base, String what, double intensity, double hue, double saturation, double lightness, double duration, double density, boolean color) {
        flag(base + "/enabled", true, "Shows " + what + ".");
        num(base + "/intensity", intensity, 0, 1, "Intensity of " + what + " (0 = no effect, no cost).");
        if (color) hsl(base, hue, saturation, lightness);
        num(base + "/duration", duration, 0.05, 3, "Duration of " + what + ", in seconds.");
        num(base + "/density", density, 0, 1, "Particle density of " + what + " (0 = none).");
    }

    private void flag(String path, boolean def, String doc) {
        add(Kind.FLAG, path, def ? 1 : 0, 0, 1, null, null, doc);
    }

    private void integer(String path, int def, int min, int max, String doc) {
        add(Kind.INT, path, def, min, max, null, null, doc);
    }

    private void num(String path, double def, double min, double max, String doc) {
        add(Kind.NUM, path, def, min, max, null, null, doc);
    }

    private void text(String path, String def, List<String> choices, String doc) {
        add(Kind.TEXT, path, 0, 0, 0, def, choices == null ? null : Collections.unmodifiableList(new ArrayList<String>(choices)), doc);
    }

    private void add(Kind kind, String path, double def, double min, double max, String defText, List<String> choices, String doc) {
        if (byPath.containsKey(path)) throw new IllegalStateException("duplicate parameter: " + path);
        if (kind == Kind.TEXT ? choices != null && !choices.contains(defText) : def < min || def > max) {
            throw new IllegalStateException("default out of range: " + path);
        }
        Param p = new Param(params.size(), path, kind, def, min, max, defText, choices, GLOBAL_ROOTS.contains(path.split("/")[0]), doc);
        params.add(p);
        byPath.put(path, p);
        Node node = root;
        for (String segment : p.segments) {
            Node child = node.children.get(segment);
            if (child == null) {
                child = new Node();
                node.children.put(segment, child);
            }
            node = child;
        }
        if (node.leaf != null || !node.children.isEmpty()) throw new IllegalStateException("ambiguous path: " + path);
        node.leaf = p;
    }

    // --- outputs

    /** The default file: version_schema, active_preset, all the parameters in catalog order, then the supplied presets. */
    public Map<String, Object> defaultTree(Map<String, Map<String, Object>> presets) {
        Map<String, Object> tree = new LinkedHashMap<String, Object>();
        tree.put("version_schema", Double.valueOf(VERSION));
        tree.put("active_preset", CosmeticsConfig.BASE);
        for (Param p : params) {
            Object value = p.kind == Kind.FLAG ? (Object) Boolean.valueOf(p.def != 0) : p.kind == Kind.TEXT ? (Object) p.defText : (Object) Double.valueOf(p.def);
            put(tree, p.segments, value);
        }
        tree.put("presets", presets);
        return tree;
    }

    static void put(Map<String, Object> tree, String[] segments, Object value) {
        Map<String, Object> node = tree;
        for (int i = 0; i < segments.length - 1; i++) {
            Object child = node.get(segments[i]);
            if (!(child instanceof Map)) {
                child = new LinkedHashMap<String, Object>();
                node.put(segments[i], child);
            }
            node = Json.obj(child);
        }
        node.put(segments[segments.length - 1], value);
    }

    /** config.schema.json: the documentation of each parameter (type, default, bounds, role). */
    public String describe() {
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("version_schema", Double.valueOf(VERSION));
        doc.put("fichier", "config.json: an object. A missing parameter takes its default; an unknown key is reported then ignored; an invalid value makes the whole file rejected (the previous config stays active).");
        Map<String, Object> special = new LinkedHashMap<String, Object>();
        special.put("version_schema", "Required, equals " + VERSION + ". A schema newer than the client's is rejected.");
        special.put("active_preset", "Name of the applied preset: \"" + CosmeticsConfig.BASE + "\" (none) or a key of presets.");
        special.put("presets", "Object name -> partial values. A preset can override any parameter except those marked global.");
        doc.put("cles_speciales", special);
        List<Object> list = new ArrayList<Object>();
        for (Param p : params) {
            Map<String, Object> e = new LinkedHashMap<String, Object>();
            e.put("path", p.path);
            e.put("type", p.kind == Kind.FLAG ? "booleen" : p.kind == Kind.INT ? "entier" : p.kind == Kind.NUM ? "nombre" : "texte");
            e.put("defaut", p.kind == Kind.FLAG ? (Object) Boolean.valueOf(p.def != 0) : p.kind == Kind.TEXT ? (Object) p.defText : (Object) Double.valueOf(p.def));
            if (p.kind == Kind.INT || p.kind == Kind.NUM) {
                e.put("min", Double.valueOf(p.min));
                e.put("max", Double.valueOf(p.max));
            }
            if (p.choices != null) e.put("choix", new ArrayList<String>(p.choices));
            if (p.global) e.put("global", Boolean.TRUE);
            e.put("doc", p.doc);
            list.add(e);
        }
        doc.put("parametres", list);
        return Json.write(doc, true) + "\n";
    }

    /** The candidate closest to key (edit distance at most 2), or null: for the "unknown key, did you mean ..." hint. */
    static String closest(String key, Collection<String> candidates) {
        String best = null;
        int bestDistance = 3;
        for (String c : candidates) {
            int d = distance(key, c);
            if (d < bestDistance) {
                bestDistance = d;
                best = c;
            }
        }
        return best;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
