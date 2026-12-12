package skidded.core.cosmetics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import skidded.core.cosmetics.Param.Kind;
import skidded.core.cosmetics.Schema.Node;
import skidded.core.json.Json;

/**
 * Le contenu validé d'un config.json : les valeurs de base et celles de chaque preset (déjà résolues : base puis preset), plus le
 * preset actif. La lecture est tout ou rien : une seule erreur et {@link Result#config} est null, l'appelant garde alors sa config
 * précédente ; les avertissements (clé inconnue) n'empêchent rien. Toutes les erreurs sont rendues d'un coup, chacune avec son
 * chemin, la valeur lue, ce qui est permis et le défaut.
 */
public final class CosmeticsConfig {
    /** Le preset qui n'en est pas un : la config telle qu'écrite dans le fichier. */
    public static final String BASE = "base";
    private static final String PRESET_NAME = "[a-z0-9_]{1,24}";
    private static final List<String> SPECIAL = Collections.unmodifiableList(Arrays.asList("version_schema", "active_preset", "presets"));

    public static final class Result {
        /** null si le fichier a au moins une erreur. */
        public final CosmeticsConfig config;
        public final List<Issue> issues;

        Result(CosmeticsConfig config, List<Issue> issues) {
            this.config = config;
            this.issues = Collections.unmodifiableList(issues);
        }

        public int errors() {
            int n = 0;
            for (Issue i : issues) {
                if (i.error) n++;
            }
            return n;
        }
    }

    private final Schema schema;
    private final Map<String, Values> presets;
    private String active;

    private CosmeticsConfig(Schema schema, Map<String, Values> presets, String active) {
        this.schema = schema;
        this.presets = presets;
        this.active = active;
    }

    public Schema schema() {
        return schema;
    }

    /** Les valeurs du preset actif : à relire par {@link Param} ; l'objet change quand on choisit un autre preset, jamais en place. */
    public Values active() {
        return presets.get(active);
    }

    public String activeName() {
        return active;
    }

    /** « base » puis les presets du fichier, dans l'ordre du fichier. */
    public List<String> presetNames() {
        return Collections.unmodifiableList(new ArrayList<String>(presets.keySet()));
    }

    public Values preset(String name) {
        return presets.get(name);
    }

    /** Choisit le preset actif ; faux (rien ne change) si le nom n'existe pas. */
    public boolean select(String name) {
        if (!presets.containsKey(name)) return false;
        active = name;
        return true;
    }

    // --- le fichier par défaut

    /** Les presets livrés : « sober » (modèle seul, aucun effet, aucune particule) et « max » (tout au maximum du budget). */
    static Map<String, Map<String, Object>> builtinPresets() {
        Map<String, Object> sober = new LinkedHashMap<String, Object>();
        set(sober, "cosmetics/enabled", Boolean.FALSE);
        for (String layer : Schema.AURAS) set(sober, "auras/" + layer + "/enabled", Boolean.FALSE);
        set(sober, "orbiters/enabled", Boolean.FALSE);
        set(sober, "hit_fx/enabled", Boolean.FALSE);
        set(sober, "walk_fx/enabled", Boolean.FALSE);
        set(sober, "skybox/enabled", Boolean.FALSE);
        set(sober, "performance/max_particles", Double.valueOf(0));
        Map<String, Object> max = new LinkedHashMap<String, Object>();
        set(max, "cosmetics/enabled", Boolean.TRUE);
        for (String layer : Schema.AURAS) {
            set(max, "auras/" + layer + "/enabled", Boolean.TRUE);
            set(max, "auras/" + layer + "/intensity", Double.valueOf(1));
        }
        set(max, "orbiters/enabled", Boolean.TRUE);
        set(max, "orbiters/count", Double.valueOf(Schema.ORBITERS));
        set(max, "hit_fx/enabled", Boolean.TRUE);
        set(max, "walk_fx/enabled", Boolean.TRUE);
        set(max, "skybox/enabled", Boolean.TRUE);
        set(max, "performance/max_particles", Double.valueOf(220));
        Map<String, Map<String, Object>> all = new LinkedHashMap<String, Map<String, Object>>();
        all.put("sober", sober);
        all.put("max", max);
        return all;
    }

    private static void set(Map<String, Object> tree, String path, Object value) {
        Schema.put(tree, path.split("/"), value);
    }

    /** Le texte de config.json livré avec le module et écrit au premier lancement. */
    public static String defaultJson() {
        Schema s = Schema.v1();
        Map<String, Map<String, Object>> presets = builtinPresets();
        return Json.write(s.defaultTree(presets), true) + "\n";
    }

    public static CosmeticsConfig defaults() {
        Result r = parse(defaultJson());
        if (r.config == null) throw new IllegalStateException("le config.json par defaut est invalide : " + r.issues);
        return r.config;
    }

    // --- lecture et validation

    public static Result parse(String text) {
        Schema schema = Schema.v1();
        List<Issue> issues = new ArrayList<Issue>();
        Object parsed;
        try {
            parsed = Json.parse(text);
        } catch (IllegalArgumentException e) {
            issues.add(new Issue(true, "", "JSON invalide : " + e.getMessage()));
            return new Result(null, issues);
        }
        if (!(parsed instanceof Map)) {
            issues.add(new Issue(true, "", "la racine doit etre un objet { ... }"));
            return new Result(null, issues);
        }
        Map<String, Object> root = Json.obj(parsed);
        checkVersion(root.get("version_schema"), issues);
        Values base = schema.defaults();
        readNode(root, schema.root, base, "", false, true, issues);

        Map<String, Values> presets = new LinkedHashMap<String, Values>();
        presets.put(BASE, base);
        Object declared = root.get("presets");
        if (declared != null && !(declared instanceof Map)) {
            issues.add(new Issue(true, "presets", "attendu un objet { nom : valeurs partielles }"));
        } else {
            for (Map.Entry<String, Object> e : Json.obj(declared).entrySet()) {
                String where = "presets/" + e.getKey();
                if (!e.getKey().matches(PRESET_NAME)) {
                    issues.add(new Issue(true, where, "nom de preset invalide (a-z, 0-9 et _ ; 24 caracteres au plus)"));
                    continue;
                }
                if (e.getKey().equals(BASE)) {
                    issues.add(new Issue(true, where, "\"" + BASE + "\" est reserve : c'est la config sans preset"));
                    continue;
                }
                if (!(e.getValue() instanceof Map)) {
                    issues.add(new Issue(true, where, "attendu un objet de valeurs partielles"));
                    continue;
                }
                Values resolved = base.copy();
                readNode(Json.obj(e.getValue()), schema.root, resolved, where + "/", true, true, issues);
                presets.put(e.getKey(), resolved);
            }
        }

        String active = BASE;
        Object wanted = root.get("active_preset");
        if (wanted != null) {
            if (!(wanted instanceof String) || !presets.containsKey(wanted)) {
                issues.add(new Issue(true, "active_preset", "= " + show(wanted) + " : preset inconnu (disponibles : " + presets.keySet() + ")"));
            } else {
                active = (String) wanted;
            }
        }
        boolean ok = true;
        for (Issue i : issues) ok &= !i.error;
        return new Result(ok ? new CosmeticsConfig(schema, presets, active) : null, issues);
    }

    private static void checkVersion(Object v, List<Issue> issues) {
        if (v == null) {
            issues.add(new Issue(true, "version_schema", "absent (attendu " + Schema.VERSION + ")"));
        } else if (!(v instanceof Double) || ((Double) v).doubleValue() != Math.rint(((Double) v).doubleValue())) {
            issues.add(new Issue(true, "version_schema", "= " + show(v) + " : attendu l'entier " + Schema.VERSION));
        } else if (((Double) v).intValue() > Schema.VERSION) {
            issues.add(new Issue(true, "version_schema", "= " + show(v) + " : schema plus recent que ce client (" + Schema.VERSION + "), mettez le client a jour"));
        } else if (((Double) v).intValue() != Schema.VERSION) {
            issues.add(new Issue(true, "version_schema", "= " + show(v) + " : schema obsolete, attendu " + Schema.VERSION));
        }
    }

    private static void readNode(Map<String, Object> json, Node node, Values out, String prefix, boolean preset, boolean atRoot, List<Issue> issues) {
        for (Map.Entry<String, Object> e : json.entrySet()) {
            String key = e.getKey();
            String path = prefix + key;
            if (atRoot && SPECIAL.contains(key)) {   // lus à part ; dans un preset ils n'ont pas de sens
                if (preset) issues.add(new Issue(true, path, "interdit dans un preset"));
                continue;
            }
            Node child = node.children.get(key);
            if (child == null) {
                List<String> known = new ArrayList<String>(node.children.keySet());
                if (atRoot) known.addAll(SPECIAL);
                String near = Schema.closest(key, known);
                issues.add(new Issue(false, path, "cle inconnue, ignoree" + (near == null ? "" : " (vouliez-vous dire \"" + near + "\" ?)")));
            } else if (child.leaf != null) {
                readLeaf(child.leaf, e.getValue(), out, path, preset, issues);
            } else if (e.getValue() instanceof Map) {
                readNode(Json.obj(e.getValue()), child, out, path + "/", preset, false, issues);
            } else {
                issues.add(new Issue(true, path, "= " + show(e.getValue()) + " : attendu un objet { ... }"));
            }
        }
    }

    private static void readLeaf(Param p, Object v, Values out, String path, boolean preset, List<Issue> issues) {
        String suffix = " (defaut " + p.defaultText() + ")";
        if (preset && p.global) {
            issues.add(new Issue(true, path, "reglage global : un preset ne peut pas le redefinir"));
            return;
        }
        String head = "= " + show(v) + " : ";
        switch (p.kind) {
            case FLAG:
                if (v instanceof Boolean) out.set(p, ((Boolean) v).booleanValue() ? 1 : 0);
                else issues.add(new Issue(true, path, head + "attendu " + p.expected() + suffix));
                return;
            case TEXT:
                if (!(v instanceof String)) {
                    issues.add(new Issue(true, path, head + "attendu " + p.expected() + suffix));
                } else if (p.choices != null ? !p.choices.contains(v) : !((String) v).matches("[a-z0-9_]{1,48}")) {
                    issues.add(new Issue(true, path, head + "valeur non permise, attendu " + p.expected() + suffix));
                } else {
                    out.set(p, (String) v);
                }
                return;
            default:
                break;
        }
        if (!(v instanceof Double) || Double.isNaN(((Double) v).doubleValue()) || Double.isInfinite(((Double) v).doubleValue())) {
            issues.add(new Issue(true, path, head + "attendu " + p.expected() + suffix));
            return;
        }
        double d = ((Double) v).doubleValue();
        if (p.kind == Kind.INT && d != Math.rint(d)) issues.add(new Issue(true, path, head + "attendu " + p.expected() + suffix));
        else if (d < p.min || d > p.max) issues.add(new Issue(true, path, head + "hors plage [" + Param.number(p.min) + " ; " + Param.number(p.max) + "]" + suffix));
        else out.set(p, d);
    }

    private static String show(Object v) {
        String s = Json.write(v, false);
        return s.length() > 40 ? s.substring(0, 37) + "..." : s;
    }
}
