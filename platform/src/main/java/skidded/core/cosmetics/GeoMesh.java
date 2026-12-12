package skidded.core.cosmetics;

import skidded.core.model.Mat4;

/**
 * The mesh of a {@link Geometry}: flat arrays, vertices stored per face (four per face, two triangles), one bone per vertex
 * (rigid: a vertex follows a single bone). Built once then kept in the {@link MeshCache}; do not modify the arrays.
 * Triangles are counter-clockwise seen from outside; uv v counts downward (origin at the top left of the texture, like
 * a PNG file), to be flipped on the render side if the graphics API counts upward.
 */
public final class GeoMesh {
    // The four corners of a face in the order top-left, top-right, bottom-right, bottom-left, seen from outside: 0 = minimal edge of
    // the axis, 1 = maximal edge, per axis x, y, z. Top: the front (+Z) is at the bottom of the face; bottom: the front is at the top.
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
    /** x, y, z per vertex, in model pixels (16 = one block). */
    public final float[] pos;
    public final float[] nrm;
    /** Normalized u, v (0 to 1) per vertex. */
    public final float[] uv;
    public final short[] idx;
    /** The bone of each vertex. */
    public final byte[] bone;
    public final String[] boneNames;
    public final int[] boneParent;
    /** x, y, z of each bone's pivot. */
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

    /** lod 0: all the cubes; lod 1: without the "detail" cubes (the low-definition model). */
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
                int base = v - 4;   // (top-left, bottom-left, bottom-right) then (top-left, bottom-right, top-right)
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

    /** Approximate size in memory, for the {@link MeshCache} budget. */
    public int bytes() {
        return 4 * (pos.length + nrm.length + uv.length) + 2 * idx.length + bone.length;
    }
}
