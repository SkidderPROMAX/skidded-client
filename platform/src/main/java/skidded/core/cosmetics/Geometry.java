package skidded.core.cosmetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import skidded.core.json.Json;

/**
 * La géométrie d'un modèle, format JSON de type Bedrock (« skidded-geo/1 ») :
 * <pre>
 * { "format": "skidded-geo/1", "texture_size": [128, 128],
 *   "bones": [ { "name": "head", "parent": "neck", "pivot": [0, 26, 0] }, ... ],
 *   "cubes": [ { "bone": "head", "origin": [-5, 26, -5], "size": [10, 10, 10], "uv": [0, 0],
 *                "rotation": [0, 0, 0], "pivot": [0, 31, 0], "inflate": 0, "detail": false }, ... ] }
 * </pre>
 * Conventions : unités de pixels (16 = un bloc), Y vers le haut, l'avatar regarde vers +Z, sa gauche est du côté +X ; origin est le coin
 * minimal du cube. Les faces portent le nom de la direction qu'elles regardent : north (-Z, dos), south (+Z, face), east (+X, côté gauche),
 * west (-X, côté droit), up, down. « uv » est soit [u, v] (dépliage de boîte comme la peau vanilla : dessus et dessous sur la première
 * ligne, west, south, east, north sur la seconde), soit un objet par face { "south": [u, v, largeur, hauteur], ... } où une face absente
 * n'est pas générée ; v compte vers le bas depuis le haut de la texture. rotation : degrés, appliquée X puis Y puis Z autour de pivot
 * (le centre du cube par défaut) ; inflate grossit le cube de chaque côté sans toucher aux uv ; detail marque un cube absent du modèle
 * basse définition. Un os n'a ni rotation ni échelle au repos : l'animation seule les donne.
 */
public final class Geometry {
    public static final String FORMAT = "skidded-geo/1";
    public static final int TRIANGLE_BUDGET = 4500;
    public static final int MAX_BONES = 64;
    public static final int MAX_TEXTURE = 4096;
    static final int NORTH = 0, SOUTH = 1, EAST = 2, WEST = 3, UP = 4, DOWN = 5;
    static final String[] FACES = {"north", "south", "east", "west", "up", "down"};
    private static final String BONE_NAME = "[a-z][a-z0-9_]*(\\.[LR])?";
    private static final float LIMIT = MAX_TEXTURE;   // coordonnées, tailles et uv : de quoi couvrir la plus grande texture
    private static final float EPSILON = 1e-4f;

    static final class Cube {
        int bone;
        float[] origin;
        float[] size;
        float[] rotation;
        float[] pivot;
        float inflate;
        boolean detail;
        final float[][] rect = new float[6][];   // [u, v, largeur, hauteur] en pixels de texture, null : face absente

        int triangles() {
            int n = 0;
            for (float[] r : rect) {
                if (r != null) n += 2;
            }
            return n;
        }
    }

    public static final class Result {
        /** null si le fichier a au moins une erreur. */
        public final Geometry geometry;
        public final List<Issue> issues;

        Result(Geometry geometry, List<Issue> issues) {
            this.geometry = geometry;
            this.issues = Collections.unmodifiableList(issues);
        }
    }

    final int textureWidth;
    final int textureHeight;
    final String[] boneNames;
    final int[] boneParent;
    final float[] bonePivot;
    final Cube[] cubes;

    private Geometry(int textureWidth, int textureHeight, String[] boneNames, int[] boneParent, float[] bonePivot, Cube[] cubes) {
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
        this.boneNames = boneNames;
        this.boneParent = boneParent;
        this.bonePivot = bonePivot;
        this.cubes = cubes;
    }

    public int textureWidth() {
        return textureWidth;
    }

    public int textureHeight() {
        return textureHeight;
    }

    public int boneCount() {
        return boneNames.length;
    }

    public String boneName(int bone) {
        return boneNames[bone];
    }

    /** Triangles du modèle à ce niveau de détail : 0 = complet, 1 = sans les cubes « detail ». */
    public int triangles(int lod) {
        int n = 0;
        for (Cube c : cubes) {
            if (lod == 0 || !c.detail) n += c.triangles();
        }
        return n;
    }

    // --- lecture et validation

    public static Result parse(String text) {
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
        Object format = root.get("format");
        if (format != null && !FORMAT.equals(format)) issues.add(new Issue(true, "format", "= " + Json.write(format, false) + " : attendu \"" + FORMAT + "\""));
        int[] tex = textureSize(root.get("texture_size"), issues);
        int w = tex[0], h = tex[1];

        List<Object> boneList = Json.arr(root.get("bones"));
        if (boneList.isEmpty()) issues.add(new Issue(true, "bones", "attendu un tableau non vide d'os"));
        if (boneList.size() > MAX_BONES) issues.add(new Issue(true, "bones", boneList.size() + " os pour " + MAX_BONES + " au plus"));
        int nb = Math.min(boneList.size(), MAX_BONES);
        String[] names = new String[nb];
        int[] parents = new int[nb];
        float[] pivots = new float[nb * 3];
        Map<String, Integer> index = new HashMap<String, Integer>();
        for (int i = 0; i < nb; i++) {
            String where = "bones[" + i + "]";
            Map<String, Object> b = Json.obj(boneList.get(i));
            Object name = b.get("name");
            names[i] = name instanceof String ? (String) name : "?";
            if (!(name instanceof String) || !names[i].matches(BONE_NAME)) {
                issues.add(new Issue(true, where, "name = " + Json.write(name, false) + " : attendu snake_case, avec .L ou .R en suffixe (head, upper_arm.L)"));
            } else if (index.put(names[i], i) != null) {
                issues.add(new Issue(true, where, "os \"" + names[i] + "\" en double"));
            }
            Object parent = b.get("parent");
            parents[i] = -1;
            if (parent != null) {
                Integer p = parent instanceof String ? index.get(parent) : null;
                if (p == null || p >= i) issues.add(new Issue(true, where, "parent = " + Json.write(parent, false) + " : inconnu ou declare apres l'os (les parents viennent d'abord)"));
                else parents[i] = p;
            }
            float[] pv = vec(b.get("pivot"), 3, where + "/pivot", issues, new float[3]);
            System.arraycopy(pv, 0, pivots, i * 3, 3);
        }

        List<Object> cubeList = Json.arr(root.get("cubes"));
        if (cubeList.isEmpty()) issues.add(new Issue(true, "cubes", "attendu un tableau non vide de cubes"));
        Cube[] cubes = new Cube[cubeList.size()];
        for (int i = 0; i < cubes.length; i++) cubes[i] = cube(i, Json.obj(cubeList.get(i)), index, names, w, h, issues);

        Geometry g = new Geometry(w, h, names, parents, pivots, cubes);
        boolean ok = true;
        for (Issue i : issues) ok &= !i.error;
        if (ok) {
            int tris = g.triangles(0);
            if (tris > TRIANGLE_BUDGET) {
                issues.add(new Issue(true, "cubes", tris + " triangles pour un budget de " + TRIANGLE_BUDGET));
                ok = false;
            }
        }
        return new Result(ok ? g : null, issues);
    }

    private static int[] textureSize(Object v, List<Issue> issues) {
        List<Object> list = Json.arr(v);
        boolean ok = v instanceof List && list.size() == 2;
        int[] size = {1, 1};
        for (int i = 0; ok && i < 2; i++) {
            double d = Json.num(list.get(i), Double.NaN);
            ok = d == Math.rint(d) && d >= 1 && d <= MAX_TEXTURE;   // NaN échoue aussi
            if (ok) size[i] = (int) d;
        }
        if (ok) return size;
        issues.add(new Issue(true, "texture_size", v == null ? "absent" : "= " + Json.write(v, false) + " : attendu deux entiers entre 1 et " + MAX_TEXTURE));
        return new int[] {1, 1};
    }

    private static Cube cube(int i, Map<String, Object> c, Map<String, Integer> bones, String[] names, int tw, int th, List<Issue> issues) {
        Cube cube = new Cube();
        Object boneName = c.get("bone");
        Integer bone = boneName instanceof String ? bones.get(boneName) : null;
        String where = "cubes[" + i + "]";
        if (bone == null) {
            issues.add(new Issue(true, where, "bone = " + Json.write(boneName, false) + " : os inconnu"));
            cube.bone = 0;
        } else {
            cube.bone = bone;
            where += " (os " + names[bone] + ")";
        }
        cube.origin = required(c.get("origin"), 3, where + "/origin", issues);
        cube.size = required(c.get("size"), 3, where + "/size", issues);
        int flat = 0;
        for (float s : cube.size) {
            if (s < 0) issues.add(new Issue(true, where + "/size", "une taille ne peut pas etre negative"));
            if (s == 0) flat++;
        }
        if (flat > 1) issues.add(new Issue(true, where + "/size", "volume nul : au plus une dimension peut valoir 0 (un plan)"));
        cube.rotation = vec(c.get("rotation"), 3, where + "/rotation", issues, new float[3]);
        cube.pivot = c.get("pivot") == null
                ? new float[] {cube.origin[0] + cube.size[0] / 2, cube.origin[1] + cube.size[1] / 2, cube.origin[2] + cube.size[2] / 2}
                : vec(c.get("pivot"), 3, where + "/pivot", issues, new float[3]);
        Object inflate = c.get("inflate");
        cube.inflate = inflate == null ? 0f : (float) Json.num(inflate, Double.NaN);
        if (Float.isNaN(cube.inflate) || cube.inflate < -1f || cube.inflate > 4f) issues.add(new Issue(true, where + "/inflate", "attendu un nombre entre -1 et 4"));
        Object detail = c.get("detail");
        if (detail != null && !(detail instanceof Boolean)) issues.add(new Issue(true, where + "/detail", "attendu true ou false"));
        cube.detail = Json.bool(detail, false);

        Object uv = c.get("uv");
        if (uv instanceof List) {
            float[] o = vec(uv, 2, where + "/uv", issues, new float[2]);
            float sx = cube.size[0], sy = cube.size[1], sz = cube.size[2];
            cube.rect[UP] = new float[] {o[0] + sz, o[1], sx, sz};
            cube.rect[DOWN] = new float[] {o[0] + sz + sx, o[1], sx, sz};
            cube.rect[WEST] = new float[] {o[0], o[1] + sz, sz, sy};
            cube.rect[SOUTH] = new float[] {o[0] + sz, o[1] + sz, sx, sy};
            cube.rect[EAST] = new float[] {o[0] + sz + sx, o[1] + sz, sz, sy};
            cube.rect[NORTH] = new float[] {o[0] + 2 * sz + sx, o[1] + sz, sx, sy};
            for (int f = 0; f < 6; f++) {
                if (cube.rect[f][2] <= 0 || cube.rect[f][3] <= 0) cube.rect[f] = null;   // la face d'un plan n'a pas d'épaisseur
            }
        } else if (uv instanceof Map) {
            Map<String, Object> faces = Json.obj(uv);
            for (Map.Entry<String, Object> e : faces.entrySet()) {
                int f = faceIndex(e.getKey());
                if (f < 0) {
                    issues.add(new Issue(true, where + "/uv", "face \"" + e.getKey() + "\" inconnue (north, south, east, west, up, down)"));
                    continue;
                }
                float[] r = vec(e.getValue(), 4, where + "/uv/" + e.getKey(), issues, null);
                if (r == null) continue;
                if (r[2] <= 0 || r[3] <= 0) issues.add(new Issue(true, where + "/uv/" + e.getKey(), "largeur et hauteur doivent etre positives"));
                else cube.rect[f] = r;
            }
            if (faces.isEmpty()) issues.add(new Issue(true, where + "/uv", "au moins une face attendue"));
        } else {
            issues.add(new Issue(true, where + "/uv", "attendu [u, v] ou un objet { face : [u, v, largeur, hauteur] }"));
        }
        for (int f = 0; f < 6; f++) {
            float[] r = cube.rect[f];
            if (r != null && (r[0] < 0 || r[1] < 0 || r[0] + r[2] > tw + EPSILON || r[1] + r[3] > th + EPSILON)) {
                issues.add(new Issue(true, where + "/uv", "face " + FACES[f] + " [" + Param.number(r[0]) + ", " + Param.number(r[1]) + ", " + Param.number(r[2]) + ", "
                        + Param.number(r[3]) + "] sort de la texture " + tw + "x" + th));
            }
        }
        return cube;
    }

    private static int faceIndex(String name) {
        for (int f = 0; f < 6; f++) {
            if (FACES[f].equals(name)) return f;
        }
        return -1;
    }

    /** Comme vec, pour une valeur obligatoire : absente ou invalide, une erreur et des zéros. */
    private static float[] required(Object v, int n, String where, List<Issue> issues) {
        float[] out = vec(v, n, where, issues, null);
        return out == null ? new float[n] : out;
    }

    /** n nombres finis de valeur absolue au plus 4096 ; absent : fallback (null : une erreur « absent ») ; invalide : une erreur et fallback. */
    private static float[] vec(Object v, int n, String where, List<Issue> issues, float[] fallback) {
        if (v == null) {
            if (fallback == null) issues.add(new Issue(true, where, "absent"));
            return fallback;
        }
        List<Object> list = Json.arr(v);
        float[] out = new float[n];
        boolean ok = v instanceof List && list.size() == n;
        for (int i = 0; ok && i < n; i++) {
            double d = Json.num(list.get(i), Double.NaN);
            ok = !Double.isNaN(d) && !Double.isInfinite(d) && Math.abs(d) <= LIMIT;
            out[i] = (float) d;
        }
        if (!ok) {
            issues.add(new Issue(true, where, "= " + Json.write(v, false) + " : attendu " + n + " nombres entre -" + (int) LIMIT + " et " + (int) LIMIT));
            return fallback;
        }
        return out;
    }
}
