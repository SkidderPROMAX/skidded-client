#!/usr/bin/env python3
"""Offline conversion: FBX, GLB or glTF -> cosmetic-module JSON animations (skidded-anim/1), retargeted onto the frozen rig.

    python convert.py emote.fbx -o out/ [--clip name] [--fps 30] [--loop] [--blender path]
    python convert.py model.glb --list           lists the animations in the file
    python convert.py --validate out/wave.anim.json

Pipeline: FBX -> (Blender, in the background) -> GLB -> animations sampled at 30 frames/s -> retarget onto the destination rig
(platform/src/main/resources/skidded/cosmetics/model/rig.json, frozen) -> key reduction -> one <name>.anim.json file per animation.

Retarget: for each rig bone whose source is found (retarget_map.json), the source bone's world rotation is compared with its world
rotation at rest (world delta), then corrected for the rest-pose difference between the source skeleton (T-pose for Mixamo) and
the rig (arms along the body): D = delta * P^-1, where P is the shortest arc that takes the direction of the source bone at rest (toward its
child bone) onto that of the rig bone. The source avatar's orientation (+Z or -Z) is detected from the positions of its left and
right hips. The clip's net horizontal displacement is removed (a cosmetic never moves the player; the hip sway stays);
the hip height is scaled to the rig. Rotations are quaternions (x, y, z, w), positions are in model pixels, times are whole frames.

Python 3 standard library only. Input files are untrusted data: none is executed, everything is bounded and checked.
"""
import argparse
import base64
import json
import math
import os
import re
import struct
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
RIG_PATH = os.path.normpath(os.path.join(HERE, "..", "..", "platform", "src", "main", "resources", "skidded", "cosmetics", "model", "rig.json"))
MAP_PATH = os.path.join(HERE, "retarget_map.json")
BLENDER_SCRIPT = os.path.join(HERE, "blender_fbx_to_glb.py")
FORMAT = "skidded-anim/1"
FPS = 30
MAX_BYTES = 256 * 1024 * 1024          # a larger source file is not read
MAX_FRAMES = 30 * 60                   # an animation of one minute at most
# the child bone that defines the direction of a rig bone (the .L/.R pattern is applied afterwards)
MAIN_CHILD = {"hips": "spine", "spine": "chest", "chest": "neck", "neck": "head", "clavicle": "arm", "arm": "forearm", "forearm": "hand",
              "thigh": "shin", "shin": "foot"}
# a bone with no child in the rig takes the rest-pose correction of its parent
LEAF_LIKE_PARENT = {"head": "neck", "hand": "forearm", "foot": "shin"}
# below this gap (degrees) between a source bone's rest direction and the rig's, the difference comes from proportions, not from the pose
# (slightly raised clavicle, slightly tilted spine): correcting it would add a constant rotation to every animation
POSE_MIN_DEG = 12.0


class ConvertError(Exception):
    pass


# --------------------------------------------------------------------------------------------------------------------------------
# quaternions (x, y, z, w) and 4x4 column-major matrices (as in glTF)

def q_mul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz)


def q_inv(q):
    return (-q[0], -q[1], -q[2], q[3])


def q_norm(q):
    n = math.sqrt(sum(c * c for c in q))
    if n < 1e-12:
        return (0.0, 0.0, 0.0, 1.0)
    return tuple(c / n for c in q)


def q_dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def q_slerp(a, b, t):
    d = q_dot(a, b)
    if d < 0:
        b = tuple(-c for c in b)
        d = -d
    if d > 0.9995:
        return q_norm(tuple(x + (y - x) * t for x, y in zip(a, b)))
    th = math.acos(min(1.0, d))
    s = math.sin(th)
    ka, kb = math.sin((1 - t) * th) / s, math.sin(t * th) / s
    return q_norm(tuple(ka * x + kb * y for x, y in zip(a, b)))


def q_angle(a, b):
    """Angle in degrees of the rotation that takes a onto b (the shortest)."""
    d = abs(q_dot(q_norm(a), q_norm(b)))
    return math.degrees(2.0 * math.acos(min(1.0, d)))


def q_rotate(q, v):
    x, y, z, w = q
    # v' = v + 2w (u x v) + 2 u x (u x v), u = (x, y, z)
    ux, uy, uz = y * v[2] - z * v[1], z * v[0] - x * v[2], x * v[1] - y * v[0]
    vx, vy, vz = y * uz - z * uy, z * ux - x * uz, x * uy - y * ux
    return (v[0] + 2 * (w * ux + vx), v[1] + 2 * (w * uy + vy), v[2] + 2 * (w * uz + vz))


def q_from_to(u, v):
    """Shortest-arc rotation that takes direction u onto direction v."""
    u, v = vnorm(u), vnorm(v)
    d = sum(a * b for a, b in zip(u, v))
    if d > 1 - 1e-9:
        return (0.0, 0.0, 0.0, 1.0)
    if d < -1 + 1e-9:   # opposite directions: a half-turn around any perpendicular axis
        axis = vcross(u, (1.0, 0.0, 0.0))
        if sum(c * c for c in axis) < 1e-6:
            axis = vcross(u, (0.0, 1.0, 0.0))
        axis = vnorm(axis)
        return (axis[0], axis[1], axis[2], 0.0)
    c = vcross(u, v)
    return q_norm((c[0], c[1], c[2], 1.0 + d))


def vnorm(v):
    n = math.sqrt(sum(c * c for c in v))
    return (0.0, 0.0, 0.0) if n < 1e-12 else tuple(c / n for c in v)


def vcross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def m_from_trs(t, q, s):
    x, y, z, w = q
    x2, y2, z2 = x + x, y + y, z + z
    xx, xy, xz, yy, yz, zz, wx, wy, wz = x * x2, x * y2, x * z2, y * y2, y * z2, z * z2, w * x2, w * y2, w * z2
    return [(1 - (yy + zz)) * s[0], (xy + wz) * s[0], (xz - wy) * s[0], 0.0,
            (xy - wz) * s[1], (1 - (xx + zz)) * s[1], (yz + wx) * s[1], 0.0,
            (xz + wy) * s[2], (yz - wx) * s[2], (1 - (xx + yy)) * s[2], 0.0,
            t[0], t[1], t[2], 1.0]


def m_mul(a, b):
    out = [0.0] * 16
    for c in range(4):
        for r in range(4):
            out[c * 4 + r] = sum(a[k * 4 + r] * b[c * 4 + k] for k in range(4))
    return out


def m_quat(m):
    """Rotation of a matrix with positive scale (uniform or not): the columns are normalized."""
    cols = [vnorm((m[i * 4], m[i * 4 + 1], m[i * 4 + 2])) for i in range(3)]
    r00, r10, r20 = cols[0]
    r01, r11, r21 = cols[1]
    r02, r12, r22 = cols[2]
    tr = r00 + r11 + r22
    if tr > 0:
        s = math.sqrt(tr + 1.0) * 2
        q = ((r21 - r12) / s, (r02 - r20) / s, (r10 - r01) / s, 0.25 * s)
    elif r00 > r11 and r00 > r22:
        s = math.sqrt(1.0 + r00 - r11 - r22) * 2
        q = (0.25 * s, (r01 + r10) / s, (r02 + r20) / s, (r21 - r12) / s)
    elif r11 > r22:
        s = math.sqrt(1.0 + r11 - r00 - r22) * 2
        q = ((r01 + r10) / s, 0.25 * s, (r12 + r21) / s, (r02 - r20) / s)
    else:
        s = math.sqrt(1.0 + r22 - r00 - r11) * 2
        q = ((r02 + r20) / s, (r12 + r21) / s, 0.25 * s, (r10 - r01) / s)
    return q_norm(q)


def m_decompose(m):
    t = (m[12], m[13], m[14])
    s = tuple(math.sqrt(m[i * 4] ** 2 + m[i * 4 + 1] ** 2 + m[i * 4 + 2] ** 2) for i in range(3))
    return t, m_quat(m), s


# --------------------------------------------------------------------------------------------------------------------------------
# glTF / GLB reading

_COMPONENTS = {5120: ("b", 1, 127.0), 5121: ("B", 1, 255.0), 5122: ("h", 2, 32767.0), 5123: ("H", 2, 65535.0), 5125: ("I", 4, None), 5126: ("f", 4, None)}
_WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


class Gltf:
    def __init__(self, doc, buffers):
        self.doc = doc
        self.buffers = buffers

    def accessor(self, index):
        accessors = self.doc.get("accessors", [])
        if not 0 <= index < len(accessors):
            raise ConvertError("accessor %s outside the file" % index)
        a = accessors[index]
        if "bufferView" not in a:
            raise ConvertError("accessor %d without bufferView (sparse data not supported)" % index)
        if a.get("componentType") not in _COMPONENTS or a.get("type") not in _WIDTH:
            raise ConvertError("accessor %d: unsupported type" % index)
        fmt, size, norm = _COMPONENTS[a["componentType"]]
        width = _WIDTH[a["type"]]
        view = self.doc["bufferViews"][a["bufferView"]]
        data = self.buffers[view["buffer"]]
        start = view.get("byteOffset", 0) + a.get("byteOffset", 0)
        stride = view.get("byteStride") or size * width
        count = a["count"]
        if count < 0 or count > 5_000_000 or start < 0 or start + stride * (count - 1) + size * width > len(data):
            raise ConvertError("accessor %d overflows its buffer" % index)
        out = []
        for i in range(count):
            row = struct.unpack_from("<" + fmt * width, data, start + i * stride)
            if a.get("normalized") and norm:
                row = tuple(max(c / norm, -1.0) for c in row)
            out.append(tuple(float(c) for c in row))
        return out


def load_gltf(path):
    if os.path.getsize(path) > MAX_BYTES:
        raise ConvertError("file too large (over %d MB)" % (MAX_BYTES // 1048576))
    with open(path, "rb") as f:
        raw = f.read()
    base = os.path.dirname(os.path.abspath(path))
    if raw[:4] == b"glTF":
        if len(raw) < 20:
            raise ConvertError("GLB truncated")
        version, length = struct.unpack_from("<II", raw, 4)
        if version != 2 or length > len(raw):
            raise ConvertError("GLB: invalid version %d or length %d" % (version, length))
        pos, doc, blob = 12, None, b""
        while pos + 8 <= length:
            n, kind = struct.unpack_from("<II", raw, pos)
            body = raw[pos + 8:pos + 8 + n]
            if len(body) != n:
                raise ConvertError("GLB: truncated chunk")
            if kind == 0x4E4F534A:
                doc = json.loads(body.decode("utf-8"))
            elif kind == 0x004E4942 and not blob:
                blob = body
            pos += 8 + n + (-n % 4)
        if doc is None:
            raise ConvertError("GLB without JSON")
        buffers = []
        for i, b in enumerate(doc.get("buffers", [])):
            buffers.append(blob if "uri" not in b else read_uri(b["uri"], base))
        return Gltf(doc, buffers)
    doc = json.loads(raw.decode("utf-8"))
    return Gltf(doc, [read_uri(b["uri"], base) for b in doc.get("buffers", [])])


def read_uri(uri, base):
    if uri.startswith("data:"):
        return base64.b64decode(uri.split(",", 1)[1])
    path = os.path.normpath(os.path.join(base, uri))
    if os.path.commonpath([path, base]) != base:   # a uri does not leave the file's folder (a sibling "<base>2" shares the prefix)
        raise ConvertError("uri outside the folder: " + uri)
    with open(path, "rb") as f:
        return f.read()


class Channel:
    def __init__(self, node, path, times, values, interp):
        self.node, self.path, self.times, self.values, self.interp = node, path, times, values, interp

    def sample(self, t):
        times, values = self.times, self.values
        stride = 3 if self.interp == "CUBICSPLINE" else 1
        value = (lambda k: values[k * stride + (1 if stride == 3 else 0)])
        if t <= times[0]:
            return value(0)
        if t >= times[-1]:
            return value(len(times) - 1)
        lo, hi = 0, len(times) - 1
        while hi - lo > 1:
            mid = (lo + hi) // 2
            if times[mid] <= t:
                lo = mid
            else:
                hi = mid
        t0, t1 = times[lo], times[hi]
        u = (t - t0) / (t1 - t0)
        a, b = value(lo), value(hi)
        if self.interp == "STEP":
            return a
        if self.interp == "CUBICSPLINE":
            dt = t1 - t0
            out_tangent, in_tangent = values[lo * 3 + 2], values[hi * 3]
            u2, u3 = u * u, u * u * u
            h = (2 * u3 - 3 * u2 + 1, u3 - 2 * u2 + u, -2 * u3 + 3 * u2, u3 - u2)
            res = tuple(h[0] * a[i] + h[1] * dt * out_tangent[i] + h[2] * b[i] + h[3] * dt * in_tangent[i] for i in range(len(a)))
            return q_norm(res) if self.path == "rotation" else res
        if self.path == "rotation":
            return q_slerp(a, b, u)
        return tuple(x + (y - x) * u for x, y in zip(a, b))


class Scene:
    """The nodes of a glTF: hierarchy, rest pose, animations."""

    def __init__(self, gltf):
        self.gltf = gltf
        doc = gltf.doc
        self.nodes = doc.get("nodes", [])
        n = len(self.nodes)
        if n == 0 or n > 20000:
            raise ConvertError("invalid node count: %d" % n)
        self.parent = [-1] * n
        for i, node in enumerate(self.nodes):
            for c in node.get("children", []):
                if not 0 <= c < n or self.parent[c] != -1:
                    raise ConvertError("invalid hierarchy at node %d" % i)
                self.parent[c] = i
        self.order = self._topological()
        self.rest = [self._rest_trs(node) for node in self.nodes]

    def _topological(self):
        n = len(self.nodes)
        depth = [0] * n
        for i in range(n):
            d, p, guard = 0, self.parent[i], 0
            while p != -1:
                d += 1
                p = self.parent[p]
                guard += 1
                if guard > n:
                    raise ConvertError("cycle in the hierarchy")
            depth[i] = d
        return sorted(range(n), key=lambda i: depth[i])

    @staticmethod
    def _rest_trs(node):
        if "matrix" in node:
            return m_decompose(node["matrix"])
        return (tuple(node.get("translation", (0.0, 0.0, 0.0))), q_norm(tuple(node.get("rotation", (0.0, 0.0, 0.0, 1.0)))), tuple(node.get("scale", (1.0, 1.0, 1.0))))

    def world(self, overrides=None):
        """World matrices of all nodes; overrides: {node: (t, q, s)} replaces the rest pose of those nodes."""
        w = [None] * len(self.nodes)
        for i in self.order:
            t, q, s = (overrides or {}).get(i, self.rest[i])
            local = m_from_trs(t, q, s)
            w[i] = local if self.parent[i] == -1 else m_mul(w[self.parent[i]], local)
        return w

    def clips(self):
        """[(name, [Channel])] for each animation in the file."""
        out = []
        for ai, anim in enumerate(self.gltf.doc.get("animations", [])):
            channels = []
            samplers = anim.get("samplers", [])
            for ch in anim.get("channels", []):
                target = ch.get("target", {})
                path = target.get("path")
                if path not in ("translation", "rotation", "scale") or "node" not in target or not 0 <= target["node"] < len(self.nodes):
                    continue
                s = samplers[ch["sampler"]]
                times = [v[0] for v in self.gltf.accessor(s["input"])]
                values = self.gltf.accessor(s["output"])
                interp = s.get("interpolation", "LINEAR")
                stride = 3 if interp == "CUBICSPLINE" else 1
                if not times or len(values) != len(times) * stride:
                    raise ConvertError("animation %d: inconsistent samples" % ai)
                if any(b < a for a, b in zip(times, times[1:])):
                    raise ConvertError("animation %d: non-increasing times" % ai)
                channels.append(Channel(target["node"], path, times, values, interp))
            out.append((anim.get("name") or "anim%d" % ai, channels))
        return out


# --------------------------------------------------------------------------------------------------------------------------------
# rig, bone mapping

def load_rig(path=RIG_PATH):
    with open(path, encoding="utf-8") as f:
        rig = json.load(f)
    bones = {b["name"]: b for b in rig["bones"]}
    return rig, bones


def normalize(name, prefixes):
    s = re.sub(r"_\d+$", "", name).lower()   # the Sketchfab glTF export appends _01, _02... to bone names (mixamorig:Hips_01)
    for p in prefixes:
        if s.startswith(p):
            s = s[len(p):]
    return re.sub(r"[^a-z0-9]", "", s)


def map_bones(scene, rig_bones, map_doc):
    """{rig bone: source node}. For each bone, the first name in the list that exists in the file."""
    prefixes = [p.lower() for p in map_doc.get("strip_prefixes", [])]
    by_name = {}
    for i, node in enumerate(scene.nodes):
        by_name.setdefault(normalize(node.get("name", ""), prefixes), i)
    mapping = {}
    for bone, candidates in map_doc["bones"].items():
        if bone not in rig_bones:
            raise ConvertError("retarget_map: bone unknown to the rig: " + bone)
        for c in candidates:
            key = normalize(c, prefixes)
            if key in by_name:
                mapping[bone] = by_name[key]
                break
    return mapping


def bone_side(name):
    return name[-2:] if name.endswith((".L", ".R")) else ""


def main_child(bone):
    base, side = bone.split(".")[0], bone_side(bone)
    child = MAIN_CHILD.get(base)
    return None if child is None else child + side


# --------------------------------------------------------------------------------------------------------------------------------
# retarget

class Retargeter:
    def __init__(self, scene, rig, rig_bones, mapping, keep_root_motion=False):
        self.scene, self.rig, self.rig_bones, self.mapping, self.keep_root = scene, rig, rig_bones, mapping, keep_root_motion
        if "hips" not in mapping:
            raise ConvertError("bone 'hips' not found in the file: see retarget_map.json (--map)")
        self.rest_world = scene.world()
        self.rest_q = {b: m_quat(self.rest_world[n]) for b, n in mapping.items()}
        self.rest_p = {b: (self.rest_world[n][12], self.rest_world[n][13], self.rest_world[n][14]) for b, n in mapping.items()}
        self.facing = self._facing()
        self.order = [b["name"] for b in rig["bones"]]   # parents before children
        self.pose = self._pose_correction()
        self.scale = self._height_scale()

    def _facing(self):
        """Rotation that takes the file's frame onto the rig's (the avatar faces +Z, its left is on the +X side)."""
        if "thigh.L" in self.rest_p and "thigh.R" in self.rest_p:
            left = [a - b for a, b in zip(self.rest_p["thigh.L"], self.rest_p["thigh.R"])]
            if left[0] < 0:   # its left is on the -X side: it faces -Z, a half-turn around Y
                return (0.0, 1.0, 0.0, 0.0)
        return (0.0, 0.0, 0.0, 1.0)

    def _pose_correction(self):
        """P[bone]: shortest arc from the source bone's rest direction to the rig bone's rest direction."""
        pose = {}
        for bone in self.order:
            child = main_child(bone)
            if child and bone in self.mapping and child in self.mapping:
                ds = q_rotate(self.facing, tuple(c - p for c, p in zip(self.rest_p[child], self.rest_p[bone])))
                dd = tuple(c - p for c, p in zip(self.rig_bones[child]["pivot"], self.rig_bones[bone]["pivot"]))
                arc = q_from_to(ds, dd)
                if q_angle(arc, (0.0, 0.0, 0.0, 1.0)) >= POSE_MIN_DEG:
                    pose[bone] = arc
        for leaf, parent in LEAF_LIKE_PARENT.items():
            for side in ("", ".L", ".R"):
                if leaf + side in self.rig_bones and parent + side in pose:
                    pose[leaf + side] = pose[parent + side]
        return pose

    def _height_scale(self):
        """Rig pixels per file unit: rig hip height / hip height above the feet in the file."""
        feet = [self.rest_p[f][1] for f in ("foot.L", "foot.R") if f in self.rest_p]
        floor = min(feet) if feet else 0.0
        height = self.rest_p["hips"][1] - floor
        if height < 1e-6:
            raise ConvertError("hips at foot level: cannot scale")
        return self.rig_bones["hips"]["pivot"][1] / height

    def source_world(self, channels, t):
        """World matrices of all nodes in the file at time t."""
        over = {}
        for ch in channels:
            cur = over.get(ch.node, list(self.scene.rest[ch.node]))
            cur[{"translation": 0, "rotation": 1, "scale": 2}[ch.path]] = ch.sample(t)
            over[ch.node] = cur
        return self.scene.world({n: tuple(v) for n, v in over.items()})

    def frame(self, channels, t):
        """{bone: [local quaternion, position]} at time t; the position is only filled in for hips (pivot + scaled displacement)."""
        world = self.source_world(channels, t)
        world_q = {}
        for bone in self.order:
            if bone not in self.mapping:
                continue
            delta = q_mul(m_quat(world[self.mapping[bone]]), q_inv(self.rest_q[bone]))
            delta = q_mul(q_mul(self.facing, delta), q_inv(self.facing))
            world_q[bone] = q_mul(delta, q_inv(self.pose.get(bone, (0.0, 0.0, 0.0, 1.0))))
        local, cache = {}, {}
        for bone in self.order:
            parent = self.rig_bones[bone]["parent"]
            parent_world = cache[parent] if parent else (0.0, 0.0, 0.0, 1.0)
            mine = world_q.get(bone, parent_world)
            cache[bone] = mine
            local[bone] = [q_norm(q_mul(q_inv(parent_world), mine)), None]
        h = world[self.mapping["hips"]]
        d = tuple(c - r for c, r in zip((h[12], h[13], h[14]), self.rest_p["hips"]))
        d = q_rotate(self.facing, d)
        pivot = self.rig_bones["hips"]["pivot"]
        local["hips"][1] = tuple(pivot[i] + d[i] * self.scale for i in range(3))
        return local


def remove_drift(pos, pivot):
    """Removes the clip's net horizontal displacement (end - start, spread linearly): the hip sway stays,
    the walking drift disappears and the clip returns to its starting position (a cosmetic never moves the player)."""
    n = len(pos) - 1
    if n < 1:
        return pos
    dx, dz = pos[n][0] - pos[0][0], pos[n][2] - pos[0][2]
    return [(p[0] - dx * i / n, p[1], p[2] - dz * i / n) for i, p in enumerate(pos)]


def reduce_track(frames, values, tol, dist, lerp):
    """Ramer-Douglas-Peucker over time: keeps the endpoints and every key whose omission exceeds tol."""
    keep = {0, len(frames) - 1}
    stack = [(0, len(frames) - 1)]
    while stack:
        lo, hi = stack.pop()
        worst, at = tol, -1
        for i in range(lo + 1, hi):
            e = dist(values[i], lerp(values[lo], values[hi], (frames[i] - frames[lo]) / (frames[hi] - frames[lo])))
            if e > worst:
                worst, at = e, i
        if at >= 0:
            keep.add(at)
            stack.append((lo, at))
            stack.append((at, hi))
    return sorted(keep)


def euclid(a, b):
    return math.sqrt(sum((x - y) ** 2 for x, y in zip(a, b)))


def lerp(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def convert_clip(rt, name, channels, fps=FPS, rot_tol=0.5, pos_tol=0.05, loop=False, source=""):
    duration = max((ch.times[-1] for ch in channels), default=0.0)
    n = int(round(duration * fps))
    if n < 1:
        raise ConvertError("animation '%s': no duration" % name)
    if n > MAX_FRAMES:
        raise ConvertError("animation '%s': %d frames, %d at most" % (name, n, MAX_FRAMES))
    frames = list(range(n + 1))
    rest = rt.rig_bones["hips"]["pivot"]
    rot = {b: [] for b in rt.order}
    pos = []
    for f in frames:
        pose = rt.frame(channels, f / fps)
        for b in rt.order:
            q = pose[b][0]
            if rot[b] and q_dot(rot[b][-1], q) < 0:   # same hemisphere as the previous frame: interpolation takes the short path
                q = tuple(-c for c in q)
            rot[b].append(q)
        pos.append(pose["hips"][1])
    if not rt.keep_root:
        pos = remove_drift(pos, rest)
    bones = {}
    for b in rt.order:
        track = rot[b]
        if max(q_angle(q, (0.0, 0.0, 0.0, 1.0)) for q in track) < rot_tol:
            continue   # never far from rest: no track
        keep = reduce_track(frames, track, rot_tol, q_angle, q_slerp)
        bones.setdefault(b, {})["rot"] = [[frames[i]] + [round(c, 5) for c in track[i]] for i in keep]
    if max(euclid(p, rest) for p in pos) >= pos_tol:
        keep = reduce_track(frames, pos, pos_tol, euclid, lerp)
        bones.setdefault("hips", {})["pos"] = [[frames[i]] + [round(c, 3) for c in pos[i]] for i in keep]
    doc = {"format": FORMAT, "name": slug(name), "fps": fps, "length": n, "loop": bool(loop), "rig": rt.rig["format"], "source": source, "bones": bones}
    return doc


def slug(name):
    s = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
    return s or "anim"


def validate_anim(doc, rig_bones):
    """List of the problems of an animation file (empty: valid)."""
    problems = []
    if doc.get("format") != FORMAT:
        problems.append("format %r instead of %r" % (doc.get("format"), FORMAT))
    if doc.get("fps") != FPS:
        problems.append("fps %r instead of %d" % (doc.get("fps"), FPS))
    length = doc.get("length")
    if not isinstance(length, int) or length < 1:
        problems.append("length must be an integer >= 1")
        length = 0
    if not isinstance(doc.get("loop"), bool):
        problems.append("loop must be a boolean")
    if not re.fullmatch(r"[a-z0-9_]+", str(doc.get("name", ""))):
        problems.append("name must be snake_case")
    for bone, tracks in doc.get("bones", {}).items():
        if bone not in rig_bones:
            problems.append("bone unknown to the rig: " + bone)
            continue
        if not tracks or set(tracks) - {"rot", "pos"}:
            problems.append("%s: allowed tracks: rot, pos" % bone)
            continue
        for kind, width in (("rot", 5), ("pos", 4)):
            keys = tracks.get(kind)
            if keys is None:
                continue
            last = -1
            for k in keys:
                if len(k) != width or not all(isinstance(c, (int, float)) and math.isfinite(c) for c in k):
                    problems.append("%s.%s: malformed key %r" % (bone, kind, k))
                    break
                if not isinstance(k[0], int) or k[0] <= last or k[0] > length:
                    problems.append("%s.%s: frame %r out of order or outside 0..%d" % (bone, kind, k[0], length))
                    break
                last = k[0]
                if kind == "rot" and abs(math.sqrt(sum(c * c for c in k[1:])) - 1) > 1e-3:
                    problems.append("%s.rot: non-unit quaternion at frame %d" % (bone, k[0]))
                    break
            else:
                if keys and (keys[0][0] != 0 or keys[-1][0] != length):
                    problems.append("%s.%s: a track starts at frame 0 and ends at frame %d" % (bone, kind, length))
    return problems


# --------------------------------------------------------------------------------------------------------------------------------
# FBX -> GLB through Blender, command line

def find_blender(explicit=None):
    candidates = [explicit, os.environ.get("BLENDER")]
    for root in (os.environ.get("ProgramFiles", r"C:\Program Files"),):
        base = os.path.join(root, "Blender Foundation")
        if os.path.isdir(base):
            for d in sorted(os.listdir(base), reverse=True):
                candidates.append(os.path.join(base, d, "blender.exe"))
    candidates += ["/usr/bin/blender", "/Applications/Blender.app/Contents/MacOS/Blender"]
    for c in candidates:
        if c and os.path.isfile(c):
            return c
    raise ConvertError("Blender not found: --blender path, or the BLENDER variable (required to read an FBX)")


def fbx_to_glb(fbx, blender, out_dir):
    out = os.path.join(out_dir, "converted.glb")
    cmd = [blender, "-b", "--factory-startup", "--python", BLENDER_SCRIPT, "--", os.path.abspath(fbx), out]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
    if r.returncode != 0 or not os.path.isfile(out):
        raise ConvertError("Blender failed (code %d): %s" % (r.returncode, (r.stderr or r.stdout)[-600:]))
    return out


# --------------------------------------------------------------------------------------------------------------------------------

def convert_file(path, out_dir, clip=None, fps=FPS, loop=False, rot_tol=0.5, pos_tol=0.05, blender=None, map_path=MAP_PATH, keep_root=False, name=None):
    """Converts the animations of a file; returns ([(path written, doc)], rig bones without a source)."""
    rig, rig_bones = load_rig()
    with open(map_path, encoding="utf-8") as f:
        map_doc = json.load(f)
    os.makedirs(out_dir, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="skidded-convert-") as tmp:
        src = path
        if path.lower().endswith(".fbx"):
            src = fbx_to_glb(path, find_blender(blender), tmp)
        scene = Scene(load_gltf(src))
        clips = scene.clips()
        if not clips:
            raise ConvertError("no animation in " + path)
        if clip is not None:
            clips = [c for c in clips if c[0] == clip]
            if not clips:
                raise ConvertError("animation '%s' not found" % clip)
        mapping = map_bones(scene, rig_bones, map_doc)
        rt = Retargeter(scene, rig, rig_bones, mapping, keep_root)
        written, used = [], set()
        for cname, channels in clips:
            label = cname
            if len(clips) == 1:
                label = name or os.path.splitext(os.path.basename(path))[0]
            doc = convert_clip(rt, label, channels, fps, rot_tol, pos_tol, loop, "%s#%s" % (os.path.basename(path), cname))
            while doc["name"] in used:
                doc["name"] += "_2"
            used.add(doc["name"])
            problems = validate_anim(doc, rig_bones)
            if problems:
                raise ConvertError("invalid output file: " + "; ".join(problems[:3]))
            target = os.path.join(out_dir, doc["name"] + ".anim.json")
            with open(target, "w", encoding="utf-8", newline="\n") as f:
                json.dump(doc, f, separators=(",", ":"))
                f.write("\n")
            written.append((target, doc))
        return written, sorted(set(rig_bones) - set(mapping) - {"root"})


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input", nargs="?", help=".fbx, .glb or .gltf file")
    ap.add_argument("-o", "--out", default="out", help="output folder (default: out)")
    ap.add_argument("--clip", help="a single animation, by name (default: all)")
    ap.add_argument("--name", help="name of the produced file when there is only one animation (default: source file name)")
    ap.add_argument("--list", action="store_true", help="list the animations in the file and exit")
    ap.add_argument("--validate", metavar="FILE", help="check an .anim.json and exit")
    ap.add_argument("--loop", action="store_true", help="mark the animation as looping")
    ap.add_argument("--fps", type=int, default=FPS, help="must be %d (the format is frozen)" % FPS)
    ap.add_argument("--rot-tol", type=float, default=0.5, help="rotation error tolerated by the reduction, in degrees (0.5)")
    ap.add_argument("--pos-tol", type=float, default=0.05, help="position error tolerated, in model pixels (0.05)")
    ap.add_argument("--keep-root-motion", action="store_true", help="keep the horizontal root motion (a cosmetic does not want it)")
    ap.add_argument("--blender", help="path to blender (FBX only)")
    ap.add_argument("--map", default=MAP_PATH, help="bone mapping (default: retarget_map.json)")
    args = ap.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    try:
        if args.validate:
            _, rig_bones = load_rig()
            with open(args.validate, encoding="utf-8") as f:
                problems = validate_anim(json.load(f), rig_bones)
            print("valid" if not problems else "\n".join(problems))
            return 0 if not problems else 1
        if not args.input:
            ap.error("a file is required")
        if args.fps != FPS:
            raise ConvertError("the format is frozen at %d frames per second" % FPS)
        if args.list:
            path = args.input
            with tempfile.TemporaryDirectory(prefix="skidded-convert-") as tmp:
                if path.lower().endswith(".fbx"):
                    path = fbx_to_glb(path, find_blender(args.blender), tmp)
                for cname, channels in Scene(load_gltf(path)).clips():
                    print("%s: %.2f s, %d tracks" % (cname, max((c.times[-1] for c in channels), default=0.0), len(channels)))
            return 0
        written, unmapped = convert_file(args.input, args.out, args.clip, args.fps, args.loop, args.rot_tol, args.pos_tol, args.blender, args.map,
                                         args.keep_root_motion, args.name)
        for target, doc in written:
            keys = sum(len(t) for tracks in doc["bones"].values() for t in tracks.values())
            print("%s: %d frames, %d animated bones, %d keys" % (target, doc["length"], len(doc["bones"]), keys))
        if unmapped:
            print("rig bones without a source (not animated): " + ", ".join(unmapped))
        return 0
    # IndexError, TypeError, struct.error: a malformed file (index out of range, wrong JSON type, short buffer), not a crash
    except (ConvertError, OSError, ValueError, KeyError, IndexError, TypeError, struct.error, subprocess.SubprocessError) as e:
        print("error: %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
