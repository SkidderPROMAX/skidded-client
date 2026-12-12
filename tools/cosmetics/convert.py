#!/usr/bin/env python3
"""Conversion hors jeu : FBX, GLB ou glTF -> animations JSON du module cosmetique (skidded-anim/1), retargetees sur le rig fige.

    python convert.py emote.fbx -o out/ [--clip nom] [--fps 30] [--loop] [--blender chemin]
    python convert.py modele.glb --list          liste les animations du fichier
    python convert.py --validate out/wave.anim.json

Chaine : FBX -> (Blender, en arriere-plan) -> GLB -> animations echantillonnees a 30 images/s -> retarget sur le rig de destination
(platform/src/main/resources/skidded/cosmetics/model/rig.json, fige) -> reduction des cles -> un fichier <nom>.anim.json par animation.

Retarget : pour chaque os du rig dont la source est trouvee (retarget_map.json), la rotation monde de l'os source est comparee a sa
rotation monde au repos (delta monde), puis corrigee de la difference de pose de repos entre le squelette source (en T pour Mixamo) et
le rig (bras le long du corps) : D = delta * P^-1, ou P est l'arc le plus court qui amene la direction de l'os source au repos (vers son
os fils) sur celle de l'os du rig. L'orientation de l'avatar source (+Z ou -Z) est detectee par la position de ses hanches gauche et
droite. Le deplacement horizontal net du clip est retire (un cosmetique ne deplace jamais le joueur ; le balancement des hanches reste) ;
la hauteur des hanches est mise a l'echelle du rig. Rotations en quaternions (x, y, z, w), positions en pixels de modele, temps en images entieres.

Python 3 standard seulement. Les fichiers lus sont des donnees non fiables : aucun n'est execute, tout est borne et verifie.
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
MAX_BYTES = 256 * 1024 * 1024          # un fichier source plus gros n'est pas lu
MAX_FRAMES = 30 * 60                   # une animation d'une minute au plus
# l'os fils qui definit la direction d'un os du rig (le motif de .L/.R est applique ensuite)
MAIN_CHILD = {"hips": "spine", "spine": "chest", "chest": "neck", "neck": "head", "clavicle": "arm", "arm": "forearm", "forearm": "hand",
              "thigh": "shin", "shin": "foot"}
# un os sans fils dans le rig prend la correction de pose de repos de son parent
LEAF_LIKE_PARENT = {"head": "neck", "hand": "forearm", "foot": "shin"}
# sous cet ecart (degres) entre la direction d'un os source au repos et celle du rig, la difference vient des proportions, pas de la pose
# (clavicule un peu relevee, colonne legerement inclinee) : la corriger ajouterait une rotation constante a chaque animation
POSE_MIN_DEG = 12.0


class ConvertError(Exception):
    pass


# --------------------------------------------------------------------------------------------------------------------------------
# quaternions (x, y, z, w) et matrices 4x4 en colonnes (comme glTF)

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
    """Angle en degres de la rotation qui amene a sur b (le plus court)."""
    d = abs(q_dot(q_norm(a), q_norm(b)))
    return math.degrees(2.0 * math.acos(min(1.0, d)))


def q_rotate(q, v):
    x, y, z, w = q
    # v' = v + 2w (u x v) + 2 u x (u x v), u = (x, y, z)
    ux, uy, uz = y * v[2] - z * v[1], z * v[0] - x * v[2], x * v[1] - y * v[0]
    vx, vy, vz = y * uz - z * uy, z * ux - x * uz, x * uy - y * ux
    return (v[0] + 2 * (w * ux + vx), v[1] + 2 * (w * uy + vy), v[2] + 2 * (w * uz + vz))


def q_from_to(u, v):
    """Rotation de plus court arc qui amene la direction u sur la direction v."""
    u, v = vnorm(u), vnorm(v)
    d = sum(a * b for a, b in zip(u, v))
    if d > 1 - 1e-9:
        return (0.0, 0.0, 0.0, 1.0)
    if d < -1 + 1e-9:   # directions opposees : un demi-tour autour de n'importe quel axe perpendiculaire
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
    """Rotation d'une matrice dont l'echelle est positive (uniforme ou non) : les colonnes sont normalisees."""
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
# lecture glTF / GLB

_COMPONENTS = {5120: ("b", 1, 127.0), 5121: ("B", 1, 255.0), 5122: ("h", 2, 32767.0), 5123: ("H", 2, 65535.0), 5125: ("I", 4, None), 5126: ("f", 4, None)}
_WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


class Gltf:
    def __init__(self, doc, buffers):
        self.doc = doc
        self.buffers = buffers

    def accessor(self, index):
        accessors = self.doc.get("accessors", [])
        if not 0 <= index < len(accessors):
            raise ConvertError("accessor %s hors du fichier" % index)
        a = accessors[index]
        if "bufferView" not in a:
            raise ConvertError("accessor %d sans bufferView (donnees creuses non gerees)" % index)
        if a.get("componentType") not in _COMPONENTS or a.get("type") not in _WIDTH:
            raise ConvertError("accessor %d : type non gere" % index)
        fmt, size, norm = _COMPONENTS[a["componentType"]]
        width = _WIDTH[a["type"]]
        view = self.doc["bufferViews"][a["bufferView"]]
        data = self.buffers[view["buffer"]]
        start = view.get("byteOffset", 0) + a.get("byteOffset", 0)
        stride = view.get("byteStride") or size * width
        count = a["count"]
        if count < 0 or count > 5_000_000 or start < 0 or start + stride * (count - 1) + size * width > len(data):
            raise ConvertError("accessor %d deborde de son tampon" % index)
        out = []
        for i in range(count):
            row = struct.unpack_from("<" + fmt * width, data, start + i * stride)
            if a.get("normalized") and norm:
                row = tuple(max(c / norm, -1.0) for c in row)
            out.append(tuple(float(c) for c in row))
        return out


def load_gltf(path):
    if os.path.getsize(path) > MAX_BYTES:
        raise ConvertError("fichier trop gros (plus de %d Mo)" % (MAX_BYTES // 1048576))
    with open(path, "rb") as f:
        raw = f.read()
    base = os.path.dirname(os.path.abspath(path))
    if raw[:4] == b"glTF":
        if len(raw) < 20:
            raise ConvertError("GLB tronque")
        version, length = struct.unpack_from("<II", raw, 4)
        if version != 2 or length > len(raw):
            raise ConvertError("GLB : version %d ou longueur %d invalide" % (version, length))
        pos, doc, blob = 12, None, b""
        while pos + 8 <= length:
            n, kind = struct.unpack_from("<II", raw, pos)
            body = raw[pos + 8:pos + 8 + n]
            if len(body) != n:
                raise ConvertError("GLB : morceau tronque")
            if kind == 0x4E4F534A:
                doc = json.loads(body.decode("utf-8"))
            elif kind == 0x004E4942 and not blob:
                blob = body
            pos += 8 + n + (-n % 4)
        if doc is None:
            raise ConvertError("GLB sans JSON")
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
    if not path.startswith(base):   # un uri ne sort pas du dossier du fichier
        raise ConvertError("uri hors du dossier : " + uri)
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
    """Les noeuds d'un glTF : hierarchie, repos, animations."""

    def __init__(self, gltf):
        self.gltf = gltf
        doc = gltf.doc
        self.nodes = doc.get("nodes", [])
        n = len(self.nodes)
        if n == 0 or n > 20000:
            raise ConvertError("nombre de noeuds invalide : %d" % n)
        self.parent = [-1] * n
        for i, node in enumerate(self.nodes):
            for c in node.get("children", []):
                if not 0 <= c < n or self.parent[c] != -1:
                    raise ConvertError("hierarchie invalide au noeud %d" % i)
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
                    raise ConvertError("cycle dans la hierarchie")
            depth[i] = d
        return sorted(range(n), key=lambda i: depth[i])

    @staticmethod
    def _rest_trs(node):
        if "matrix" in node:
            return m_decompose(node["matrix"])
        return (tuple(node.get("translation", (0.0, 0.0, 0.0))), q_norm(tuple(node.get("rotation", (0.0, 0.0, 0.0, 1.0)))), tuple(node.get("scale", (1.0, 1.0, 1.0))))

    def world(self, overrides=None):
        """Matrices monde de tous les noeuds ; overrides : {noeud: (t, q, s)} remplace le repos de ces noeuds."""
        w = [None] * len(self.nodes)
        for i in self.order:
            t, q, s = (overrides or {}).get(i, self.rest[i])
            local = m_from_trs(t, q, s)
            w[i] = local if self.parent[i] == -1 else m_mul(w[self.parent[i]], local)
        return w

    def clips(self):
        """[(nom, [Channel])] pour chaque animation du fichier."""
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
                    raise ConvertError("animation %d : echantillons incoherents" % ai)
                if any(b < a for a, b in zip(times, times[1:])):
                    raise ConvertError("animation %d : temps non croissants" % ai)
                channels.append(Channel(target["node"], path, times, values, interp))
            out.append((anim.get("name") or "anim%d" % ai, channels))
        return out


# --------------------------------------------------------------------------------------------------------------------------------
# rig, correspondance des os

def load_rig(path=RIG_PATH):
    with open(path, encoding="utf-8") as f:
        rig = json.load(f)
    bones = {b["name"]: b for b in rig["bones"]}
    return rig, bones


def normalize(name, prefixes):
    s = re.sub(r"_\d+$", "", name).lower()   # l'export glTF de Sketchfab ajoute _01, _02... aux noms d'os (mixamorig:Hips_01)
    for p in prefixes:
        if s.startswith(p):
            s = s[len(p):]
    return re.sub(r"[^a-z0-9]", "", s)


def map_bones(scene, rig_bones, map_doc):
    """{os du rig: noeud source}. Pour chaque os, le premier nom de la liste qui existe dans le fichier."""
    prefixes = [p.lower() for p in map_doc.get("strip_prefixes", [])]
    by_name = {}
    for i, node in enumerate(scene.nodes):
        by_name.setdefault(normalize(node.get("name", ""), prefixes), i)
    mapping = {}
    for bone, candidates in map_doc["bones"].items():
        if bone not in rig_bones:
            raise ConvertError("retarget_map : os inconnu du rig : " + bone)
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
            raise ConvertError("os 'hips' introuvable dans le fichier : voir retarget_map.json (--map)")
        self.rest_world = scene.world()
        self.rest_q = {b: m_quat(self.rest_world[n]) for b, n in mapping.items()}
        self.rest_p = {b: (self.rest_world[n][12], self.rest_world[n][13], self.rest_world[n][14]) for b, n in mapping.items()}
        self.facing = self._facing()
        self.order = [b["name"] for b in rig["bones"]]   # parents avant enfants
        self.pose = self._pose_correction()
        self.scale = self._height_scale()

    def _facing(self):
        """Rotation qui amene le repere du fichier sur celui du rig (l'avatar regarde vers +Z, sa gauche est du cote +X)."""
        if "thigh.L" in self.rest_p and "thigh.R" in self.rest_p:
            left = [a - b for a, b in zip(self.rest_p["thigh.L"], self.rest_p["thigh.R"])]
            if left[0] < 0:   # sa gauche est du cote -X : il regarde vers -Z, un demi-tour autour de Y
                return (0.0, 1.0, 0.0, 0.0)
        return (0.0, 0.0, 0.0, 1.0)

    def _pose_correction(self):
        """P[os] : arc le plus court de la direction de l'os source au repos vers celle de l'os du rig au repos."""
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
        """Pixels du rig par unite du fichier : hauteur des hanches du rig / hauteur des hanches au-dessus des pieds du fichier."""
        feet = [self.rest_p[f][1] for f in ("foot.L", "foot.R") if f in self.rest_p]
        floor = min(feet) if feet else 0.0
        height = self.rest_p["hips"][1] - floor
        if height < 1e-6:
            raise ConvertError("hanches au niveau des pieds : impossible de mettre a l'echelle")
        return self.rig_bones["hips"]["pivot"][1] / height

    def source_world(self, channels, t):
        """Matrices monde de tous les noeuds du fichier a l'instant t."""
        over = {}
        for ch in channels:
            cur = over.get(ch.node, list(self.scene.rest[ch.node]))
            cur[{"translation": 0, "rotation": 1, "scale": 2}[ch.path]] = ch.sample(t)
            over[ch.node] = cur
        return self.scene.world({n: tuple(v) for n, v in over.items()})

    def frame(self, channels, t):
        """{os: [quaternion local, position]} pour l'instant t ; la position n'est renseignee que pour hips (pivot + deplacement mis a l'echelle)."""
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
    """Retire le deplacement horizontal net du clip (fin - debut, reparti lineairement) : le balancement des hanches reste,
    la derive de marche disparait et le clip revient a sa position de depart (un cosmetique ne deplace jamais le joueur)."""
    n = len(pos) - 1
    if n < 1:
        return pos
    dx, dz = pos[n][0] - pos[0][0], pos[n][2] - pos[0][2]
    return [(p[0] - dx * i / n, p[1], p[2] - dz * i / n) for i, p in enumerate(pos)]


def reduce_track(frames, values, tol, dist, lerp):
    """Ramer-Douglas-Peucker sur le temps : garde les extremites et chaque cle dont l'omission depasse tol."""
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
        raise ConvertError("animation '%s' : aucune duree" % name)
    if n > MAX_FRAMES:
        raise ConvertError("animation '%s' : %d images, %d au plus" % (name, n, MAX_FRAMES))
    frames = list(range(n + 1))
    rest = rt.rig_bones["hips"]["pivot"]
    rot = {b: [] for b in rt.order}
    pos = []
    for f in frames:
        pose = rt.frame(channels, f / fps)
        for b in rt.order:
            q = pose[b][0]
            if rot[b] and q_dot(rot[b][-1], q) < 0:   # meme hemisphere que l'image precedente : l'interpolation prend le chemin court
                q = tuple(-c for c in q)
            rot[b].append(q)
        pos.append(pose["hips"][1])
    if not rt.keep_root:
        pos = remove_drift(pos, rest)
    bones = {}
    for b in rt.order:
        track = rot[b]
        if max(q_angle(q, (0.0, 0.0, 0.0, 1.0)) for q in track) < rot_tol:
            continue   # jamais loin du repos : pas de piste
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
    """Liste des problemes d'un fichier d'animation (vide : valide)."""
    problems = []
    if doc.get("format") != FORMAT:
        problems.append("format %r au lieu de %r" % (doc.get("format"), FORMAT))
    if doc.get("fps") != FPS:
        problems.append("fps %r au lieu de %d" % (doc.get("fps"), FPS))
    length = doc.get("length")
    if not isinstance(length, int) or length < 1:
        problems.append("length doit etre un entier >= 1")
        length = 0
    if not isinstance(doc.get("loop"), bool):
        problems.append("loop doit etre un booleen")
    if not re.fullmatch(r"[a-z0-9_]+", str(doc.get("name", ""))):
        problems.append("name doit etre en snake_case")
    for bone, tracks in doc.get("bones", {}).items():
        if bone not in rig_bones:
            problems.append("os inconnu du rig : " + bone)
            continue
        if not tracks or set(tracks) - {"rot", "pos"}:
            problems.append("%s : pistes permises : rot, pos" % bone)
            continue
        for kind, width in (("rot", 5), ("pos", 4)):
            keys = tracks.get(kind)
            if keys is None:
                continue
            last = -1
            for k in keys:
                if len(k) != width or not all(isinstance(c, (int, float)) and math.isfinite(c) for c in k):
                    problems.append("%s.%s : cle mal formee %r" % (bone, kind, k))
                    break
                if not isinstance(k[0], int) or k[0] <= last or k[0] > length:
                    problems.append("%s.%s : image %r hors ordre ou hors de 0..%d" % (bone, kind, k[0], length))
                    break
                last = k[0]
                if kind == "rot" and abs(math.sqrt(sum(c * c for c in k[1:])) - 1) > 1e-3:
                    problems.append("%s.rot : quaternion non unitaire a l'image %d" % (bone, k[0]))
                    break
            else:
                if keys and (keys[0][0] != 0 or keys[-1][0] != length):
                    problems.append("%s.%s : une piste commence a l'image 0 et finit a l'image %d" % (bone, kind, length))
    return problems


# --------------------------------------------------------------------------------------------------------------------------------
# FBX -> GLB par Blender, ligne de commande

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
    raise ConvertError("Blender introuvable : --blender chemin, ou la variable BLENDER (necessaire pour lire un FBX)")


def fbx_to_glb(fbx, blender, out_dir):
    out = os.path.join(out_dir, "converted.glb")
    cmd = [blender, "-b", "--factory-startup", "--python", BLENDER_SCRIPT, "--", os.path.abspath(fbx), out]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
    if r.returncode != 0 or not os.path.isfile(out):
        raise ConvertError("Blender a echoue (code %d) : %s" % (r.returncode, (r.stderr or r.stdout)[-600:]))
    return out


# --------------------------------------------------------------------------------------------------------------------------------

def convert_file(path, out_dir, clip=None, fps=FPS, loop=False, rot_tol=0.5, pos_tol=0.05, blender=None, map_path=MAP_PATH, keep_root=False, name=None):
    """Convertit les animations d'un fichier ; renvoie ([(chemin ecrit, doc)], os du rig sans source)."""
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
            raise ConvertError("aucune animation dans " + path)
        if clip is not None:
            clips = [c for c in clips if c[0] == clip]
            if not clips:
                raise ConvertError("animation '%s' introuvable" % clip)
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
                raise ConvertError("fichier produit invalide : " + "; ".join(problems[:3]))
            target = os.path.join(out_dir, doc["name"] + ".anim.json")
            with open(target, "w", encoding="utf-8", newline="\n") as f:
                json.dump(doc, f, separators=(",", ":"))
                f.write("\n")
            written.append((target, doc))
        return written, sorted(set(rig_bones) - set(mapping) - {"root"})


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input", nargs="?", help="fichier .fbx, .glb ou .gltf")
    ap.add_argument("-o", "--out", default="out", help="dossier de sortie (defaut : out)")
    ap.add_argument("--clip", help="une seule animation, par son nom (defaut : toutes)")
    ap.add_argument("--name", help="nom du fichier produit quand il n'y a qu'une animation (defaut : nom du fichier source)")
    ap.add_argument("--list", action="store_true", help="liste les animations du fichier et sort")
    ap.add_argument("--validate", metavar="FICHIER", help="verifie un .anim.json et sort")
    ap.add_argument("--loop", action="store_true", help="marque l'animation comme boucle")
    ap.add_argument("--fps", type=int, default=FPS, help="doit valoir %d (le format est fige)" % FPS)
    ap.add_argument("--rot-tol", type=float, default=0.5, help="erreur de rotation tolere a la reduction, en degres (0,5)")
    ap.add_argument("--pos-tol", type=float, default=0.05, help="erreur de position tolere, en pixels de modele (0,05)")
    ap.add_argument("--keep-root-motion", action="store_true", help="garde le mouvement de racine horizontal (un cosmetique n'en veut pas)")
    ap.add_argument("--blender", help="chemin de blender (FBX seulement)")
    ap.add_argument("--map", default=MAP_PATH, help="correspondance des os (defaut : retarget_map.json)")
    args = ap.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    try:
        if args.validate:
            _, rig_bones = load_rig()
            with open(args.validate, encoding="utf-8") as f:
                problems = validate_anim(json.load(f), rig_bones)
            print("valide" if not problems else "\n".join(problems))
            return 0 if not problems else 1
        if not args.input:
            ap.error("un fichier est requis")
        if args.fps != FPS:
            raise ConvertError("le format est fige a %d images par seconde" % FPS)
        if args.list:
            path = args.input
            with tempfile.TemporaryDirectory(prefix="skidded-convert-") as tmp:
                if path.lower().endswith(".fbx"):
                    path = fbx_to_glb(path, find_blender(args.blender), tmp)
                for cname, channels in Scene(load_gltf(path)).clips():
                    print("%s : %.2f s, %d pistes" % (cname, max((c.times[-1] for c in channels), default=0.0), len(channels)))
            return 0
        written, unmapped = convert_file(args.input, args.out, args.clip, args.fps, args.loop, args.rot_tol, args.pos_tol, args.blender, args.map,
                                         args.keep_root_motion, args.name)
        for target, doc in written:
            keys = sum(len(t) for tracks in doc["bones"].values() for t in tracks.values())
            print("%s : %d images, %d os animes, %d cles" % (target, doc["length"], len(doc["bones"]), keys))
        if unmapped:
            print("os du rig sans source (non animes) : " + ", ".join(unmapped))
        return 0
    except (ConvertError, OSError, ValueError, KeyError, subprocess.SubprocessError) as e:
        print("erreur : %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
