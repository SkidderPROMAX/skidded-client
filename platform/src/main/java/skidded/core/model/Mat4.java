package skidded.core.model;

/**
 * Column-major 4x4 matrices (glTF and OpenGL convention) and quaternions (x, y, z, w) on float[] with an offset: no allocation.
 * Unless stated otherwise, the output must not overlap the inputs.
 */
public final class Mat4 {
    private Mat4() {
    }

    public static void identity(float[] m, int o) {
        for (int i = 0; i < 16; i++) m[o + i] = 0f;
        m[o] = m[o + 5] = m[o + 10] = m[o + 15] = 1f;
    }

    /** out = T * R * S ; t = (x,y,z), r = unit quaternion (x,y,z,w), s = (x,y,z). */
    public static void fromTrs(float[] out, int oo, float[] t, int to, float[] r, int ro, float[] s, int so) {
        float x = r[ro], y = r[ro + 1], z = r[ro + 2], w = r[ro + 3];
        float x2 = x + x, y2 = y + y, z2 = z + z;
        float xx = x * x2, xy = x * y2, xz = x * z2, yy = y * y2, yz = y * z2, zz = z * z2, wx = w * x2, wy = w * y2, wz = w * z2;
        float sx = s[so], sy = s[so + 1], sz = s[so + 2];
        out[oo] = (1f - (yy + zz)) * sx;
        out[oo + 1] = (xy + wz) * sx;
        out[oo + 2] = (xz - wy) * sx;
        out[oo + 3] = 0f;
        out[oo + 4] = (xy - wz) * sy;
        out[oo + 5] = (1f - (xx + zz)) * sy;
        out[oo + 6] = (yz + wx) * sy;
        out[oo + 7] = 0f;
        out[oo + 8] = (xz + wy) * sz;
        out[oo + 9] = (yz - wx) * sz;
        out[oo + 10] = (1f - (xx + yy)) * sz;
        out[oo + 11] = 0f;
        out[oo + 12] = t[to];
        out[oo + 13] = t[to + 1];
        out[oo + 14] = t[to + 2];
        out[oo + 15] = 1f;
    }

    /** out = a * b. */
    public static void mul(float[] out, int oo, float[] a, int ao, float[] b, int bo) {
        for (int c = 0; c < 4; c++) {
            float b0 = b[bo + c * 4], b1 = b[bo + c * 4 + 1], b2 = b[bo + c * 4 + 2], b3 = b[bo + c * 4 + 3];
            for (int r = 0; r < 4; r++) {
                out[oo + c * 4 + r] = a[ao + r] * b0 + a[ao + 4 + r] * b1 + a[ao + 8 + r] * b2 + a[ao + 12 + r] * b3;
            }
        }
    }

    /** General inverse; returns false (and leaves the identity) if the matrix is singular. */
    public static boolean invert(float[] out, int oo, float[] m, int mo) {
        float a00 = m[mo], a01 = m[mo + 1], a02 = m[mo + 2], a03 = m[mo + 3];
        float a10 = m[mo + 4], a11 = m[mo + 5], a12 = m[mo + 6], a13 = m[mo + 7];
        float a20 = m[mo + 8], a21 = m[mo + 9], a22 = m[mo + 10], a23 = m[mo + 11];
        float a30 = m[mo + 12], a31 = m[mo + 13], a32 = m[mo + 14], a33 = m[mo + 15];
        float b00 = a00 * a11 - a01 * a10, b01 = a00 * a12 - a02 * a10, b02 = a00 * a13 - a03 * a10;
        float b03 = a01 * a12 - a02 * a11, b04 = a01 * a13 - a03 * a11, b05 = a02 * a13 - a03 * a12;
        float b06 = a20 * a31 - a21 * a30, b07 = a20 * a32 - a22 * a30, b08 = a20 * a33 - a23 * a30;
        float b09 = a21 * a32 - a22 * a31, b10 = a21 * a33 - a23 * a31, b11 = a22 * a33 - a23 * a32;
        float det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06;
        if (Math.abs(det) < 1e-20f) {
            identity(out, oo);
            return false;
        }
        float inv = 1f / det;
        out[oo] = (a11 * b11 - a12 * b10 + a13 * b09) * inv;
        out[oo + 1] = (a02 * b10 - a01 * b11 - a03 * b09) * inv;
        out[oo + 2] = (a31 * b05 - a32 * b04 + a33 * b03) * inv;
        out[oo + 3] = (a22 * b04 - a21 * b05 - a23 * b03) * inv;
        out[oo + 4] = (a12 * b08 - a10 * b11 - a13 * b07) * inv;
        out[oo + 5] = (a00 * b11 - a02 * b08 + a03 * b07) * inv;
        out[oo + 6] = (a32 * b02 - a30 * b05 - a33 * b01) * inv;
        out[oo + 7] = (a20 * b05 - a22 * b02 + a23 * b01) * inv;
        out[oo + 8] = (a10 * b10 - a11 * b08 + a13 * b06) * inv;
        out[oo + 9] = (a01 * b08 - a00 * b10 - a03 * b06) * inv;
        out[oo + 10] = (a30 * b04 - a31 * b02 + a33 * b00) * inv;
        out[oo + 11] = (a21 * b02 - a20 * b04 - a23 * b00) * inv;
        out[oo + 12] = (a11 * b07 - a10 * b09 - a12 * b06) * inv;
        out[oo + 13] = (a00 * b09 - a01 * b07 + a02 * b06) * inv;
        out[oo + 14] = (a31 * b01 - a30 * b03 - a32 * b00) * inv;
        out[oo + 15] = (a20 * b03 - a21 * b01 + a22 * b00) * inv;
        return true;
    }

    /** Decomposes an affine matrix into translation, quaternion and scale (without shear). */
    public static void decompose(float[] m, int mo, float[] t, int to, float[] r, int ro, float[] s, int so) {
        t[to] = m[mo + 12];
        t[to + 1] = m[mo + 13];
        t[to + 2] = m[mo + 14];
        float sx = (float) Math.sqrt(m[mo] * m[mo] + m[mo + 1] * m[mo + 1] + m[mo + 2] * m[mo + 2]);
        float sy = (float) Math.sqrt(m[mo + 4] * m[mo + 4] + m[mo + 5] * m[mo + 5] + m[mo + 6] * m[mo + 6]);
        float sz = (float) Math.sqrt(m[mo + 8] * m[mo + 8] + m[mo + 9] * m[mo + 9] + m[mo + 10] * m[mo + 10]);
        float det = m[mo] * (m[mo + 5] * m[mo + 10] - m[mo + 6] * m[mo + 9]) - m[mo + 4] * (m[mo + 1] * m[mo + 10] - m[mo + 2] * m[mo + 9])
                + m[mo + 8] * (m[mo + 1] * m[mo + 6] - m[mo + 2] * m[mo + 5]);
        if (det < 0f) sx = -sx;
        s[so] = sx;
        s[so + 1] = sy;
        s[so + 2] = sz;
        float isx = sx == 0f ? 0f : 1f / sx, isy = sy == 0f ? 0f : 1f / sy, isz = sz == 0f ? 0f : 1f / sz;
        float m00 = m[mo] * isx, m01 = m[mo + 1] * isx, m02 = m[mo + 2] * isx;
        float m10 = m[mo + 4] * isy, m11 = m[mo + 5] * isy, m12 = m[mo + 6] * isy;
        float m20 = m[mo + 8] * isz, m21 = m[mo + 9] * isz, m22 = m[mo + 10] * isz;
        float trace = m00 + m11 + m22;
        float qx, qy, qz, qw;
        if (trace > 0f) {
            float k = (float) Math.sqrt(trace + 1f) * 2f;
            qw = 0.25f * k;
            qx = (m12 - m21) / k;
            qy = (m20 - m02) / k;
            qz = (m01 - m10) / k;
        } else if (m00 > m11 && m00 > m22) {
            float k = (float) Math.sqrt(1f + m00 - m11 - m22) * 2f;
            qw = (m12 - m21) / k;
            qx = 0.25f * k;
            qy = (m10 + m01) / k;
            qz = (m20 + m02) / k;
        } else if (m11 > m22) {
            float k = (float) Math.sqrt(1f + m11 - m00 - m22) * 2f;
            qw = (m20 - m02) / k;
            qx = (m10 + m01) / k;
            qy = 0.25f * k;
            qz = (m21 + m12) / k;
        } else {
            float k = (float) Math.sqrt(1f + m22 - m00 - m11) * 2f;
            qw = (m01 - m10) / k;
            qx = (m20 + m02) / k;
            qy = (m21 + m12) / k;
            qz = 0.25f * k;
        }
        r[ro] = qx;
        r[ro + 1] = qy;
        r[ro + 2] = qz;
        r[ro + 3] = qw;
        normalize(r, ro);
    }

    public static void normalize(float[] q, int o) {
        float len = (float) Math.sqrt(q[o] * q[o] + q[o + 1] * q[o + 1] + q[o + 2] * q[o + 2] + q[o + 3] * q[o + 3]);
        if (!(len >= 1e-12f && len < Float.POSITIVE_INFINITY)) {   // null, NaN or infinite: identity rather than a non-unit quaternion
            q[o] = q[o + 1] = q[o + 2] = 0f;
            q[o + 3] = 1f;
            return;
        }
        float inv = 1f / len;
        q[o] *= inv;
        q[o + 1] *= inv;
        q[o + 2] *= inv;
        q[o + 3] *= inv;
    }

    /** Spherical interpolation from a to b (shortest path), unit result in out (may overlap a or b). */
    public static void slerp(float[] out, int oo, float[] a, int ao, float[] b, int bo, float t) {
        float ax = a[ao], ay = a[ao + 1], az = a[ao + 2], aw = a[ao + 3];
        float bx = b[bo], by = b[bo + 1], bz = b[bo + 2], bw = b[bo + 3];
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0f) {
            dot = -dot;
            bx = -bx;
            by = -by;
            bz = -bz;
            bw = -bw;
        }
        float ka, kb;
        if (dot > 0.9995f) {
            ka = 1f - t;
            kb = t;
        } else {
            float theta = (float) Math.acos(dot);
            float sin = (float) Math.sin(theta);
            ka = (float) Math.sin((1f - t) * theta) / sin;
            kb = (float) Math.sin(t * theta) / sin;
        }
        out[oo] = ka * ax + kb * bx;
        out[oo + 1] = ka * ay + kb * by;
        out[oo + 2] = ka * az + kb * bz;
        out[oo + 3] = ka * aw + kb * bw;
        normalize(out, oo);
    }

    /** Quaternion of the intrinsic euler rotation X then Y then Z (Blockbench / Three.js "XYZ" convention), angles in radians. */
    public static void fromEulerXyz(float[] q, int o, float x, float y, float z) {
        float c1 = (float) Math.cos(x / 2), c2 = (float) Math.cos(y / 2), c3 = (float) Math.cos(z / 2);
        float s1 = (float) Math.sin(x / 2), s2 = (float) Math.sin(y / 2), s3 = (float) Math.sin(z / 2);
        q[o] = s1 * c2 * c3 + c1 * s2 * s3;
        q[o + 1] = c1 * s2 * c3 - s1 * c2 * s3;
        q[o + 2] = c1 * c2 * s3 + s1 * s2 * c3;
        q[o + 3] = c1 * c2 * c3 - s1 * s2 * s3;
    }

    /**
     * Quaternion of the rotation Rz * Ry * Rx: X first, then Y, then Z, around the fixed axes of the frame (the convention of Blockbench,
     * Bedrock and ModelPart), angles in radians.
     */
    public static void fromEulerZyx(float[] q, int o, float x, float y, float z) {
        float cx = (float) Math.cos(x / 2), cy = (float) Math.cos(y / 2), cz = (float) Math.cos(z / 2);
        float sx = (float) Math.sin(x / 2), sy = (float) Math.sin(y / 2), sz = (float) Math.sin(z / 2);
        q[o] = sx * cy * cz - cx * sy * sz;
        q[o + 1] = cx * sy * cz + sx * cy * sz;
        q[o + 2] = cx * cy * sz - sx * sy * cz;
        q[o + 3] = cx * cy * cz + sx * sy * sz;
    }

    /** Quaternion of the rotation by an angle (radians) around a unit axis. */
    public static void fromAxisAngle(float[] q, int o, float ax, float ay, float az, float angle) {
        float h = angle * 0.5f, s = (float) Math.sin(h);
        q[o] = ax * s;
        q[o + 1] = ay * s;
        q[o + 2] = az * s;
        q[o + 3] = (float) Math.cos(h);
    }

    /** Point transformed by the matrix, written into out (may overlap p). */
    public static void point(float[] out, int oo, float[] m, int mo, float[] p, int po) {
        float x = p[po], y = p[po + 1], z = p[po + 2];
        out[oo] = m[mo] * x + m[mo + 4] * y + m[mo + 8] * z + m[mo + 12];
        out[oo + 1] = m[mo + 1] * x + m[mo + 5] * y + m[mo + 9] * z + m[mo + 13];
        out[oo + 2] = m[mo + 2] * x + m[mo + 6] * y + m[mo + 10] * z + m[mo + 14];
    }
}
