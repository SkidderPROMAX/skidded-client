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
 * Le catalogue des paramètres de config.json, version 1 : l'unique source du fichier par défaut, de sa documentation
 * (config.schema.json) et du validateur. Ajouter un paramètre = une ligne ici ; un paramètre absent du fichier de l'utilisateur
 * prend son défaut, donc l'ajout ne casse aucune config existante et ne demande pas de nouvelle version de schéma.
 */
public final class Schema {
    public static final int VERSION = 1;
    /** Les huit emplacements de cosmétiques, tels que le cahier des charges les nomme. */
    public static final List<String> SLOTS = Collections.unmodifiableList(Arrays.asList(
            "head", "back", "chest", "ceinture.L", "ceinture.R", "main.L", "main.R", "pieds"));
    public static final List<String> AURAS = Collections.unmodifiableList(Arrays.asList("ground_ring", "body_veil", "head_halo"));
    public static final int ORBITERS = 5;
    private static final List<String> GLOBAL_ROOTS = Arrays.asList("toggle_key", "hot_reload", "reload_poll_ticks", "safety");
    private static final Schema V1 = build();

    /** Un niveau du fichier : des sous-objets, ou une feuille (le paramètre). */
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

    /** Le paramètre de ce chemin ; IllegalArgumentException s'il n'existe pas (une faute de frappe dans le code, pas dans le fichier). */
    public Param find(String path) {
        Param p = byPath.get(path);
        if (p == null) throw new IllegalArgumentException("parametre inconnu : " + path);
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

    // --- construction du catalogue

    private static Schema build() {
        Schema s = new Schema();
        s.text("toggle_key", "F9", Keys.names(), "Touche qui active ou desactive le module (F1 a F12 ou INSERT : jamais saisies dans un champ de texte).");
        s.flag("hot_reload", true, "Relit ce fichier des qu'il change sur le disque.");
        s.integer("reload_poll_ticks", 20, 5, 1200, "Delai entre deux verifications du fichier, en ticks du jeu (20 = 1 seconde).");
        s.integer("safety/max_errors", 3, 1, 20, "Exceptions de rendu tolerees avant que le module se coupe de lui-meme, jusqu'au prochain rechargement.");

        s.num("performance/lod_distance", 32, 4, 128, "Au-dela de cette distance (blocs), l'avatar passe au modele basse definition.");
        s.num("performance/aura_distance", 64, 4, 128, "Au-dela (blocs), les auras et les orbiteurs ne sont plus dessines.");
        s.num("performance/cull_distance", 96, 8, 256, "Au-dela (blocs), plus rien de l'avatar n'est dessine : seul le skybox reste.");
        s.integer("performance/draw_call_budget", 12, 1, 12, "Appels de dessin au plus pour l'avatar complet (12 est le maximum garanti).");
        s.integer("performance/triangle_budget", 4500, 300, 4500, "Triangles au plus pour l'avatar complet (4500 est le maximum garanti).");
        s.integer("performance/max_particles", 220, 0, 220, "Particules simultanees au plus, tous effets confondus (0 = aucune, aucun cout).");

        s.flag("avatar/enabled", true, "Remplace le modele du joueur par le modele du module.");
        s.text("avatar/model", "steve_grotesque_hd", null, "Identifiant du modele (dossier model/).");
        s.integer("avatar/variant", 0, 0, 7, "Variante de l'atlas de textures (0 = atlas de base).");
        s.flag("avatar/first_person", true, "Remplace aussi le bras vanilla en premiere personne.");

        s.flag("emotes/enabled", true, "Autorise les emotes.");
        s.num("emotes/blend_in", 0.15, 0, 1, "Fondu d'entree d'une animation, en secondes.");
        s.num("emotes/blend_out", 0.2, 0, 1, "Fondu de sortie d'une animation, en secondes.");
        s.text("emotes/easing", "ease_in_out", Arrays.asList("linear", "ease_in", "ease_out", "ease_in_out", "smoothstep", "expo_out", "back_out"),
                "Courbe des fondus entre animations.");

        s.flag("cosmetics/enabled", true, "Affiche les cosmetiques (les huit emplacements).");
        for (String slot : SLOTS) {
            s.flag("cosmetics/slots/" + slot + "/enabled", true, "Affiche l'emplacement " + slot + ".");
            s.integer("cosmetics/slots/" + slot + "/variant", 0, 0, 1, "Variante de la piece de l'emplacement " + slot + " (0 ou 1).");
        }

        double[][] auras = {{0.6, 280, 0.9, 0.6, 0.5}, {0.35, 295, 0.8, 0.65, 0.3}, {0.5, 265, 0.9, 0.7, 0.8}};
        for (int i = 0; i < AURAS.size(); i++) {
            String base = "auras/" + AURAS.get(i);
            s.flag(base + "/enabled", true, "Affiche cette couche d'aura.");
            s.num(base + "/intensity", auras[i][0], 0, 1, "Intensite de la couche (0 = invisible).");
            s.hsl(base, auras[i][1], auras[i][2], auras[i][3]);
            s.num(base + "/speed", auras[i][4], 0, 4, "Vitesse de rotation de la couche, en tours par seconde.");
            s.text(base + "/direction", "cw", Arrays.asList("cw", "ccw"), "Sens de rotation : cw (horaire) ou ccw (antihoraire).");
        }

        s.flag("orbiters/enabled", true, "Affiche les orbiteurs.");
        s.integer("orbiters/count", 3, 0, ORBITERS, "Nombre d'orbiteurs affiches (les n premiers de o1 a o5).");
        double[] phases = {0, 120, 240, 60, 180};
        double[] heights = {1.0, 1.3, 0.7, 1.6, 0.4};
        for (int i = 0; i < ORBITERS; i++) {
            String base = "orbiters/o" + (i + 1);
            s.num(base + "/radius", 0.9, 0.3, 3, "Rayon de l'orbite, en blocs.");
            s.num(base + "/height", heights[i], -0.5, 2.5, "Hauteur du centre de l'orbite au-dessus des pieds, en blocs.");
            s.num(base + "/speed", 1.5, -12.6, 12.6, "Vitesse angulaire autour du joueur, en radians par seconde (negative : sens inverse).");
            s.num(base + "/phase", phases[i], 0, 360, "Angle de depart, en degres.");
            s.num(base + "/scale", 0.35, 0.1, 2, "Echelle de la piece.");
            s.num(base + "/spin", 2, -12.6, 12.6, "Rotation propre de la piece, en radians par seconde.");
            s.text(base + "/path", "circle", Arrays.asList("circle", "helix"), "Trajectoire : cercle ou helice.");
            s.num(base + "/helix_amplitude", 0.4, 0, 1.5, "Amplitude verticale de l'helice, en blocs (ignoree en cercle).");
            s.num(base + "/trail", 0.5, 0, 1, "Longueur de la traine, proportionnelle a la vitesse (0 = aucune).");
        }

        s.flag("hit_fx/enabled", true, "Affiche les effets d'impact (a l'attaque et aux degats recus).");
        s.num("hit_fx/shake", 0.08, 0, 0.3, "Amplitude de la secousse a l'impact, en blocs.");
        s.fx("hit_fx/normal", "un coup normal", 0.8, 0, 0, 1, 0.35, 0.5, true);
        s.fx("hit_fx/critical", "un coup critique", 1, 45, 1, 0.55, 0.5, 0.8, true);
        s.fx("hit_fx/blocked", "un coup pare", 0.6, 200, 0.6, 0.6, 0.25, 0.3, true);

        s.flag("walk_fx/enabled", true, "Affiche les effets de marche.");
        s.fx("walk_fx/dust", "la poussiere au contact du pied", 0.5, 35, 0.2, 0.6, 0.6, 0.4, true);
        s.fx("walk_fx/sole_trail", "la traine de semelle", 0.5, 280, 0.9, 0.6, 0.8, 0.5, true);
        s.fx("walk_fx/water_splash", "l'eclaboussure dans l'eau", 0.7, 200, 0.8, 0.7, 0.5, 0.6, true);
        s.fx("walk_fx/block_particles", "les particules du bloc sous les pieds", 0.5, 0, 0, 0, 0.6, 0.5, false);

        s.flag("skybox/enabled", true, "Remplace le ciel.");
        s.text("skybox/mood", "nebula", Arrays.asList("nebula", "painted_storm", "night_city"), "Ambiance : nebuleuse, tempete peinte ou ville de nuit.");
        s.text("skybox/format", "cubemap", Arrays.asList("cubemap", "equirect"), "Source du ciel : cubemap 6 x 1024 ou equirectangulaire 4096 x 2048.");
        s.num("skybox/fade_seconds", 2, 0, 10, "Duree du fondu entre deux ambiances, en secondes.");
        s.num("skybox/rotation", 0.004, 0, 0.02, "Rotation lente du ciel, en radians par seconde.");
        s.text("skybox/sync_aura", "off", Arrays.asList("off", "ground_ring", "body_veil", "head_halo"), "Reprend la couleur de cette couche d'aura (off = couleur propre a l'ambiance).");
        return s;
    }

    private void hsl(String base, double hue, double saturation, double lightness) {
        num(base + "/hue", hue, 0, 360, "Teinte HSL, en degres.");
        num(base + "/saturation", saturation, 0, 1, "Saturation HSL.");
        num(base + "/lightness", lightness, 0, 1, "Luminosite HSL.");
    }

    /** Un effet : interrupteur, intensité, couleur HSL (sauf si elle vient du jeu), durée et densité. Intensité 0 ou densité 0 = effet sans coût. */
    private void fx(String base, String what, double intensity, double hue, double saturation, double lightness, double duration, double density, boolean color) {
        flag(base + "/enabled", true, "Affiche " + what + ".");
        num(base + "/intensity", intensity, 0, 1, "Intensite de " + what + " (0 = aucun effet, aucun cout).");
        if (color) hsl(base, hue, saturation, lightness);
        num(base + "/duration", duration, 0.05, 3, "Duree de " + what + ", en secondes.");
        num(base + "/density", density, 0, 1, "Densite de particules de " + what + " (0 = aucune).");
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
        if (byPath.containsKey(path)) throw new IllegalStateException("parametre en double : " + path);
        if (kind == Kind.TEXT ? choices != null && !choices.contains(defText) : def < min || def > max) {
            throw new IllegalStateException("defaut hors plage : " + path);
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
        if (node.leaf != null || !node.children.isEmpty()) throw new IllegalStateException("chemin ambigu : " + path);
        node.leaf = p;
    }

    // --- sorties

    /** Le fichier par défaut : version_schema, active_preset, tous les paramètres dans l'ordre du catalogue, puis les presets fournis. */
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

    /** config.schema.json : la documentation de chaque paramètre (type, défaut, bornes, rôle). */
    public String describe() {
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("version_schema", Double.valueOf(VERSION));
        doc.put("fichier", "config.json : un objet. Un parametre absent prend son defaut ; une cle inconnue est signalee puis ignoree ; une valeur invalide fait refuser tout le fichier (l'ancienne config reste active).");
        Map<String, Object> special = new LinkedHashMap<String, Object>();
        special.put("version_schema", "Obligatoire, vaut " + VERSION + ". Un schema plus recent que celui du client est refuse.");
        special.put("active_preset", "Nom du preset applique : \"" + CosmeticsConfig.BASE + "\" (aucun) ou une cle de presets.");
        special.put("presets", "Objet nom -> valeurs partielles. Un preset peut redefinir tout parametre sauf ceux marques global.");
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

    /** Le candidat le plus proche de key (distance d'édition au plus 2), ou null : pour « cle inconnue, vouliez-vous dire … ». */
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
