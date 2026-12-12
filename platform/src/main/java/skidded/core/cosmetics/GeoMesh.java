package skidded.core.cosmetics;

import skidded.core.model.Mat4;

/**
 * Le maillage d'une {@link Geometry} : des tableaux plats, sommets rangés par face (quatre par face, deux triangles), un os par sommet
 * (rigide : un sommet suit un seul os). Construit une fois puis conservé dans le {@link MeshCache} ; ne pas modifier les tableaux.
 * Triangles dans le sens antihoraire vu de l'extérieur ; v des uv compte vers le bas (origine en haut à gauche de la texture, comme
 * un fichier PNG), à retourner côté rendu si l'API graphique compte vers le haut.
 */
public final class GeoMesh {
    // Les quatre coins d'une face dans l'ordre haut-gauche, haut-droit, bas-droit, bas-gauche, vue de l'extérieur : 0 = bord minimal de
    // l'axe, 1 = bord maximal, par axe x, y, z. Dessus : le devant (+Z) est en bas de la face ; dessous : le devant est en haut.
    private static final int[][][] CORNERS = {
        {{1, 1, 0}, {0, 1, 0}, {0, 0, 0}, {1, 0, 0}},   // north
        {{0, 1, 1}, {1, 1, 1}, {1, 0, 1}, {0, 0, 1}},   // south
        {{1, 1, 1}, {1, 1, 0}, {1, 0, 0}, {1, 0, 1}},   // east
        {{0, 1, 0}, {0, 1, 1}, {0, 0, 1}, {0, 0, 0}},   // west
        {{0, 1, 0}, {1, 1, 0}, {1, 1, 1}, {0, 1, 1}},   // up
        {{0, 0, 1}, {1, 0, 1}, {1, 0, 0}, {0, 0, 0}},   // down
    };
    private static final float[][] NORMALS = {{0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
    private static final float[] ZERO = {0f, 0f, 0f};
    private static final float[] ONE = {1f, 1f, 1f};

    public final int vertexCount;
    public final int triangleCount;
    /** x, y, z par sommet, en pixels de modèle (16 = un bloc). */
    public final float[] pos;
    public final float[] nrm;
    /** u, v normalisés (0 à 1) par sommet. */
    public final float[] uv;
    public final short[] idx;
    /** L'os de chaque sommet. */
    public final byte[] bone;
    public final String[] boneNames;
    public final int[] boneParent;
    /** x, y, z du pivot de chaque os. */
    public final float[] bonePivot;

    private GeoMesh(int vertexCount, float[] pos, float[] nrm, float[] uv, short[] idx, byte[] bone, Geometry g) {
        this.vertexCount = vertexCount;
        this.triangleCount = idx.length / 3;
        this.pos = pos;
        this.nrm = nrm;
        this.uv = uv;
        this.idx = idx;
        this.bone = bone;
        this.boneNames = g.boneNames;
        this.boneParent = g.boneParent;
        this.bonePivot = g.bonePivot;
    }

    /** lod 0 : tous les cubes ; lod 1 : sans les cubes « detail » (le modèle basse définition). */
    public static GeoMesh build(Geometry g, int lod) {
        int faces = g.triangles(lod) / 2;
        float[] pos = new float[faces * 12];
        float[] nrm = new float[faces * 12];
        float[] uv = new float[faces * 8];
        short[] idx = new short[faces * 6];
        byte[] bone = new byte[faces * 4];
        float[] m = new float[16];
        float[] q = new float[4];
        float[] p = new float[3];
        int v = 0;
        int t = 0;
        for (Geometry.Cube c : g.cubes) {
            if (lod != 0 && c.detail) continue;
            boolean rotated = c.rotation[0] != 0f || c.rotation[1] != 0f || c.rotation[2] != 0f;
            if (rotated) {
                float k = (float) (Math.PI / 180.0);
                Mat4.fromEulerZyx(q, 0, c.rotation[0] * k, c.rotation[1] * k, c.rotation[2] * k);
                Mat4.fromTrs(m, 0, ZERO, 0, q, 0, ONE, 0);
            }
            for (int f = 0; f < 6; f++) {
                float[] r = c.rect[f];
                if (r == null) continue;
                for (int k = 0; k < 4; k++) {
                    int[] corner = CORNERS[f][k];
                    for (int a = 0; a < 3; a++) {
                        p[a] = corner[a] == 0 ? c.origin[a] - c.inflate : c.origin[a] + c.size[a] + c.inflate;
                    }
                    float[] n = NORMALS[f];
                    int o = v * 3;
                    if (rotated) {
                        for (int a = 0; a < 3; a++) p[a] -= c.pivot[a];
                        Mat4.point(p, 0, m, 0, p, 0);
                        for (int a = 0; a < 3; a++) p[a] += c.pivot[a];
                        Mat4.point(nrm, o, m, 0, n, 0);
                    } else {
                        System.arraycopy(n, 0, nrm, o, 3);
                    }
                    System.arraycopy(p, 0, pos, o, 3);
                    uv[v * 2] = (k == 0 || k == 3 ? r[0] : r[0] + r[2]) / g.textureWidth;
                    uv[v * 2 + 1] = (k < 2 ? r[1] : r[1] + r[3]) / g.textureHeight;
                    bone[v] = (byte) c.bone;
                    v++;
                }
                int base = v - 4;   // (haut-gauche, bas-gauche, bas-droit) puis (haut-gauche, bas-droit, haut-droit)
                idx[t++] = (short) base;
                idx[t++] = (short) (base + 3);
                idx[t++] = (short) (base + 2);
                idx[t++] = (short) base;
                idx[t++] = (short) (base + 2);
                idx[t++] = (short) (base + 1);
            }
        }
        return new GeoMesh(v, pos, nrm, uv, idx, bone, g);
    }

    /** Taille approximative en mémoire, pour le budget du {@link MeshCache}. */
    public int bytes() {
        return 4 * (pos.length + nrm.length + uv.length) + 2 * idx.length + bone.length;
    }
}
