"""Checks for convert.py: python -I tools/cosmetics/test_convert.py (standard library only).

The source files are built here (Mixamo-style T-pose skeleton, facing +Z or -Z, in meters or centimeters): no downloaded
file is needed. Two checks read real data and are skipped when it is missing: the GLBs in catalog/models
and an FBX produced by Blender (which must be installed).
"""
import json
import math
import os
import random
import struct
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import convert as C  # noqa: E402

REPO = os.path.normpath(os.path.join(HERE, "..", ".."))
IDENT = (0.0, 0.0, 0.0, 1.0)

# name -> (parent, world position at rest in meters): T-pose, facing +Z, its left on the +X side
_LEFT = {
    "mixamorig:LeftShoulder": ("mixamorig:Spine2", (0.05, 1.45, 0)),
    "mixamorig:LeftArm": ("mixamorig:LeftShoulder", (0.20, 1.45, 0)),
    "mixamorig:LeftForeArm": ("mixamorig:LeftArm", (0.50, 1.45, 0)),
    "mixamorig:LeftHand": ("mixamorig:LeftForeArm", (0.75, 1.45, 0)),
    "mixamorig:LeftUpLeg": ("mixamorig:Hips", (0.10, 0.95, 0)),
    "mixamorig:LeftLeg": ("mixamorig:LeftUpLeg", (0.10, 0.50, 0)),
    "mixamorig:LeftFoot": ("mixamorig:LeftLeg", (0.10, 0.05, 0)),
}
REST = {
    "mixamorig:Hips": (None, (0, 1.0, 0)),
    "mixamorig:Spine": ("mixamorig:Hips", (0, 1.1, 0)),
    "mixamorig:Spine1": ("mixamorig:Spine", (0, 1.2, 0)),
    "mixamorig:Spine2": ("mixamorig:Spine1", (0, 1.3, 0)),
    "mixamorig:Neck": ("mixamorig:Spine2", (0, 1.5, 0)),
    "mixamorig:Head": ("mixamorig:Neck", (0, 1.6, 0)),
}
for _n, (_p, _pos) in _LEFT.items():
    REST[_n] = (_p, _pos)
    REST[_n.replace("Left", "Right")] = (_p.replace("Left", "Right"), (-_pos[0], _pos[1], _pos[2]))


def qz(deg):
    return (0.0, 0.0, math.sin(math.radians(deg) / 2), math.cos(math.radians(deg) / 2))


def pack_glb(doc, blob):
    js = json.dumps(doc, separators=(",", ":")).encode()
    js += b" " * (-len(js) % 4)
    blob = bytes(blob) + b"\0" * (-len(blob) % 4)
    total = 12 + 8 + len(js) + 8 + len(blob)
    return (b"glTF" + struct.pack("<II", 2, total) + struct.pack("<II", len(js), 0x4E4F534A) + js
            + struct.pack("<II", len(blob), 0x004E4942) + blob)


def make_gltf(anims, back=False, small=False, interp="LINEAR", sketchfab=False):
    """(doc, blob): the REST skeleton under an 'Armature' node (turned 180 degrees if back, scaled by 0.01 in centimeters if small).
    anims: [(name, [(bone, 'rotation'|'translation', times, values)])]; translations are given in character meters."""
    unit = 100.0 if small else 1.0
    names = ["Armature"] + list(REST)
    index = {n: i for i, n in enumerate(names)}
    nodes = []
    for n in names:
        if n == "Armature":
            node = {"name": n, "children": [index["mixamorig:Hips"]]}
            if back:
                node["rotation"] = [0, 1, 0, 0]
            if small:
                node["scale"] = [0.01] * 3
        else:
            parent, pos = REST[n]
            ppos = REST[parent][1] if parent else (0, 0, 0)
            node = {"name": "%s_%02d" % (n, index[n]) if sketchfab else n, "translation": [(a - b) * unit for a, b in zip(pos, ppos)]}
            kids = [index[k] for k, (p, _) in REST.items() if p == n]
            if kids:
                node["children"] = kids
        nodes.append(node)
    blob, views, accessors, animations = bytearray(), [], [], []

    def add(values, kind):
        flat = [c for v in values for c in (v if isinstance(v, (tuple, list)) else (v,))]
        views.append({"buffer": 0, "byteOffset": len(blob), "byteLength": 4 * len(flat)})
        blob.extend(struct.pack("<%df" % len(flat), *flat))
        accessors.append({"bufferView": len(views) - 1, "componentType": 5126, "count": len(values), "type": kind})
        return len(accessors) - 1

    for name, tracks in anims:
        samplers, channels = [], []
        for bone, path, times, values in tracks:
            if path == "translation":
                values = [tuple(c * unit for c in v) for v in values]
            samplers.append({"input": add(times, "SCALAR"), "output": add(values, "VEC4" if path == "rotation" else "VEC3"), "interpolation": interp})
            channels.append({"sampler": len(samplers) - 1, "target": {"node": index[bone], "path": path}})
        animations.append({"name": name, "samplers": samplers, "channels": channels})
    doc = {"asset": {"version": "2.0"}, "nodes": nodes, "scenes": [{"nodes": [0]}], "buffers": [{"byteLength": len(blob)}],
           "bufferViews": views, "accessors": accessors, "animations": animations}
    return doc, blob


def write_glb(directory, anims, name="test.glb", **kw):
    doc, blob = make_gltf(anims, **kw)
    path = os.path.join(directory, name)
    with open(path, "wb") as f:
        f.write(pack_glb(doc, blob))
    return path


ARMS_DOWN = ("arms_down", [("mixamorig:LeftArm", "rotation", [0.0, 1.0], [IDENT, qz(-90)]),
                           ("mixamorig:RightArm", "rotation", [0.0, 1.0], [IDENT, qz(90)])])


def retargeter(path, keep_root=False):
    rig, bones = C.load_rig()
    with open(C.MAP_PATH, encoding="utf-8") as f:
        mp = json.load(f)
    scene = C.Scene(C.load_gltf(path))
    rt = C.Retargeter(scene, rig, bones, C.map_bones(scene, bones, mp), keep_root)
    return scene, rt


def rb(path):
    with open(path, "rb") as f:
        return f.read()


def wb(path, data, mode="wb"):
    with open(path, mode) as f:
        f.write(data)


def near(a, b, tol=1e-4):
    return all(abs(x - y) <= tol for x, y in zip(a, b))


def same_rotation(a, b, deg=0.5):
    return C.q_angle(a, b) <= deg


class Maths(unittest.TestCase):
    def test_quaternions(self):
        rnd = random.Random(7)
        for _ in range(200):
            q = C.q_norm(tuple(rnd.uniform(-1, 1) for _ in range(4)))
            self.assertTrue(near(C.q_mul(q, C.q_inv(q)), IDENT, 1e-9))
            v = tuple(rnd.uniform(-2, 2) for _ in range(3))
            m = C.m_from_trs((0, 0, 0), q, (1, 1, 1))
            mv = tuple(sum(m[c * 4 + r] * v[c] for c in range(3)) for r in range(3))
            self.assertTrue(near(C.q_rotate(q, v), mv, 1e-9), "vector rotation != matrix")
            self.assertTrue(same_rotation(C.m_quat(m), q, 1e-3), "matrix -> quaternion")
            t, qq, s = C.m_decompose(C.m_from_trs((1, 2, 3), q, (2, 3, 4)))
            self.assertTrue(near(t, (1, 2, 3), 1e-9) and near(s, (2, 3, 4), 1e-9) and same_rotation(qq, q, 1e-3))

    def test_from_to(self):
        rnd = random.Random(3)
        for _ in range(200):
            u = C.vnorm(tuple(rnd.uniform(-1, 1) for _ in range(3)))
            v = C.vnorm(tuple(rnd.uniform(-1, 1) for _ in range(3)))
            self.assertTrue(near(C.q_rotate(C.q_from_to(u, v), u), v, 1e-9))
        for u in ((1.0, 0, 0), (0, 1.0, 0), (0, 0, -1.0)):   # half-turn: the axis is arbitrary but perpendicular
            back = tuple(-c for c in u)
            self.assertTrue(near(C.q_rotate(C.q_from_to(u, back), u), back, 1e-9))
        self.assertTrue(near(C.q_from_to((0, 1, 0), (0, 2, 0)), IDENT))

    def test_slerp(self):
        a, b = qz(0), qz(90)
        self.assertTrue(same_rotation(C.q_slerp(a, b, 0.5), qz(45), 1e-3))
        self.assertTrue(same_rotation(C.q_slerp(a, tuple(-c for c in b), 0.5), qz(45), 1e-3), "opposite hemisphere")
        self.assertAlmostEqual(C.q_angle(qz(10), qz(-30)), 40.0, 4)
        self.assertAlmostEqual(C.q_angle(qz(10), tuple(-c for c in qz(10))), 0.0, 4)


class Sampling(unittest.TestCase):
    def test_step_linear_cubic(self):
        ch = C.Channel(0, "translation", [0.0, 1.0], [(0.0, 0.0, 0.0), (2.0, 4.0, 6.0)], "LINEAR")
        self.assertEqual(ch.sample(0.5), (1.0, 2.0, 3.0))
        self.assertEqual(ch.sample(-1), (0.0, 0.0, 0.0))
        self.assertEqual(ch.sample(9), (2.0, 4.0, 6.0))
        self.assertEqual(C.Channel(0, "translation", ch.times, ch.values, "STEP").sample(0.99), (0.0, 0.0, 0.0))
        zero = (0.0, 0.0, 0.0)   # zero tangents: Hermite at the midpoint = average
        cubic = C.Channel(0, "translation", [0.0, 1.0], [zero, (0.0, 0.0, 0.0), zero, zero, (2.0, 4.0, 6.0), zero], "CUBICSPLINE")
        self.assertTrue(near(cubic.sample(0.5), (1.0, 2.0, 3.0), 1e-9))
        rot = C.Channel(0, "rotation", [0.0, 1.0], [IDENT, qz(90)], "LINEAR")
        self.assertTrue(same_rotation(rot.sample(0.5), qz(45), 1e-3))

    def test_reduction_bound(self):
        frames = list(range(121))   # 4 s, a 40-degree oscillation every 2 s
        vals = [qz(40 * math.sin(2 * math.pi * f / 60)) for f in frames]
        keep = C.reduce_track(frames, vals, 0.5, C.q_angle, C.q_slerp)
        self.assertLess(len(keep), 60, "the sine wave must be reduced by half: %d keys" % len(keep))
        self.assertEqual((keep[0], keep[-1]), (0, 120))
        for f in frames:   # interpolation between kept keys stays within the tolerance
            hi = next(k for k in keep if k >= f)
            lo = max(k for k in keep if k <= f)
            got = vals[f] if hi == lo else C.q_slerp(vals[lo], vals[hi], (f - lo) / (hi - lo))
            self.assertLessEqual(C.q_angle(got, vals[f]), 0.5 + 1e-6, "frame %d" % f)
        straight = C.reduce_track(frames, [qz(f * 0.5) for f in frames], 0.5, C.q_angle, C.q_slerp)
        self.assertEqual(straight, [0, 120], "a ramp reduces to its two endpoints")


class Gltf(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def test_rejects_broken_files(self):
        path = write_glb(self.dir, [ARMS_DOWN])
        raw = rb(path)
        for label, data in (("truncated", raw[:60]), ("length", raw[:8] + struct.pack("<I", len(raw) + 99) + raw[12:]), ("version", raw[:4] + struct.pack("<I", 1) + raw[8:])):
            bad = os.path.join(self.dir, label + ".glb")
            wb(bad, data)
            with self.assertRaises((C.ConvertError, struct.error, ValueError), msg=label):
                C.Scene(C.load_gltf(bad))
        doc, blob = make_gltf([ARMS_DOWN])
        doc["accessors"][0]["count"] = 10 ** 6   # overflows the buffer
        bad = os.path.join(self.dir, "overflow.glb")
        wb(bad, pack_glb(doc, blob))
        with self.assertRaises(C.ConvertError):
            C.Scene(C.load_gltf(bad)).clips()
        doc, blob = make_gltf([ARMS_DOWN])
        doc["nodes"][1]["children"] = [0]   # cycle
        bad = os.path.join(self.dir, "cycle.glb")
        wb(bad, pack_glb(doc, blob))
        with self.assertRaises(C.ConvertError):
            C.Scene(C.load_gltf(bad))
        doc, blob = make_gltf([ARMS_DOWN])
        doc["buffers"][0]["uri"] = "../outside.bin"   # a uri does not leave the folder
        bad = os.path.join(self.dir, "uri.gltf")
        wb(bad, json.dumps(doc), "w")
        with self.assertRaises(C.ConvertError):
            C.load_gltf(bad)
        sub = os.path.join(self.dir, "m")
        os.makedirs(os.path.join(self.dir, "m2"))
        os.makedirs(sub)
        wb(os.path.join(self.dir, "m2", "x.bin"), bytes(blob))
        doc["buffers"][0]["uri"] = "../m2/x.bin"   # a sibling folder sharing the prefix is still outside
        wb(os.path.join(sub, "prefix.gltf"), json.dumps(doc), "w")
        with self.assertRaises(C.ConvertError):
            C.load_gltf(os.path.join(sub, "prefix.gltf"))
        doc, blob = make_gltf([ARMS_DOWN])
        doc["animations"][0]["channels"][0]["sampler"] = 99   # index out of range: readable error, no traceback
        bad = os.path.join(self.dir, "sampler.glb")
        wb(bad, pack_glb(doc, blob))
        self.assertEqual(C.main([bad, "-o", os.path.join(self.dir, "out")]), 1)

    def test_reads_clips(self):
        path = write_glb(self.dir, [ARMS_DOWN, ("other", [("mixamorig:Head", "rotation", [0.0, 2.0], [IDENT, qz(20)])])])
        clips = C.Scene(C.load_gltf(path)).clips()
        self.assertEqual([c[0] for c in clips], ["arms_down", "other"])
        self.assertEqual(len(clips[0][1]), 2)

    def test_mapping(self):
        path = write_glb(self.dir, [ARMS_DOWN])
        scene, rt = retargeter(path)
        self.assertEqual(len(rt.mapping), 19)
        self.assertNotIn("arm_twist.L", rt.mapping)
        self.assertEqual(scene.nodes[rt.mapping["chest"]]["name"], "mixamorig:Spine2")
        self.assertEqual(scene.nodes[rt.mapping["arm.R"]]["name"], "mixamorig:RightArm")
        scene, rt = retargeter(write_glb(self.dir, [ARMS_DOWN], name="sketchfab.glb", sketchfab=True))
        self.assertEqual(len(rt.mapping), 19, "names suffixed by Sketchfab (mixamorig:Hips_01)")
        self.assertTrue(scene.nodes[rt.mapping["hips"]]["name"].startswith("mixamorig:Hips_"))


class Retarget(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def convert(self, anims, **kw):
        keep = kw.pop("keep_root", False)
        path = write_glb(self.dir, anims, **kw)
        scene, rt = retargeter(path, keep)
        name, channels = scene.clips()[0]
        return rt, C.convert_clip(rt, name, channels, loop=False), channels

    def check_arms_down(self, doc):
        first = lambda b, k: doc["bones"][b][k][0][1:]
        last = lambda b, k: doc["bones"][b][k][-1][1:]
        self.assertEqual(doc["length"], 30)
        self.assertTrue(same_rotation(first("arm.L", "rot"), qz(90), 1), "source T-pose = rig T-pose at frame 0: %s" % (first("arm.L", "rot"),))
        self.assertTrue(same_rotation(last("arm.L", "rot"), IDENT, 1), "arms along the body at the end: %s" % (last("arm.L", "rot"),))
        self.assertTrue(same_rotation(first("arm.R", "rot"), qz(-90), 1))
        self.assertTrue(same_rotation(last("arm.R", "rot"), IDENT, 1))
        self.assertEqual(len(doc["bones"]["arm.L"]["rot"]), 2, "a ramp keeps only its endpoints")
        for quiet in ("spine", "chest", "neck", "thigh.L", "shin.R", "clavicle.L", "forearm.L"):
            self.assertNotIn(quiet, doc["bones"], quiet + " does not move: no track")
        self.assertNotIn("hips", doc["bones"], "hips still: no track")

    def test_arms_down(self):
        rt, doc, _ = self.convert([ARMS_DOWN])
        self.assertEqual(rt.facing, IDENT)
        self.check_arms_down(doc)
        self.assertEqual(C.validate_anim(doc, rt.rig_bones), [])

    def test_facing_and_units(self):
        for kw in ({"back": True}, {"small": True}, {"back": True, "small": True}):
            rt, doc, _ = self.convert([ARMS_DOWN], **kw)
            self.assertEqual(rt.facing == IDENT, not kw.get("back"), kw)
            self.check_arms_down(doc)

    def test_forward_kinematics(self):
        """For arbitrary poses, each rig bone points in the same direction as its source bone."""
        rnd = random.Random(11)
        driven = ["Spine", "Spine2", "Neck", "Head", "LeftArm", "LeftForeArm", "RightArm", "RightForeArm", "LeftUpLeg", "LeftLeg", "RightUpLeg", "RightLeg"]

        def pose():
            out = []
            for n in driven:
                axis = C.vnorm((rnd.uniform(-1, 1), rnd.uniform(-1, 1), rnd.uniform(-1, 1)))
                a = math.radians(rnd.uniform(-70, 70)) / 2
                out.append(("mixamorig:" + n, "rotation", [0.0, 1.0], [IDENT, (axis[0] * math.sin(a), axis[1] * math.sin(a), axis[2] * math.sin(a), math.cos(a))]))
            return out
        for back in (False, True):
            path = write_glb(self.dir, [("p", pose())], back=back)
            scene, rt = retargeter(path)
            channels = scene.clips()[0][1]
            checked = 0
            for t in (0.0, 1.0):
                local = rt.frame(channels, t)
                world, src = {}, rt.source_world(channels, t)
                for b in rt.order:
                    parent = rt.rig_bones[b]["parent"]
                    world[b] = C.q_mul(world[parent] if parent else IDENT, local[b][0])
                for b in rt.order:
                    child = C.main_child(b)
                    if not child or b not in rt.mapping or child not in rt.mapping or b.startswith("clavicle"):
                        continue
                    d_rig = C.q_rotate(world[b], tuple(c - p for c, p in zip(rt.rig_bones[child]["pivot"], rt.rig_bones[b]["pivot"])))
                    m, c = src[rt.mapping[b]], src[rt.mapping[child]]
                    d_src = C.q_rotate(rt.facing, (c[12] - m[12], c[13] - m[13], c[14] - m[14]))
                    ang = math.degrees(math.acos(max(-1, min(1, sum(x * y for x, y in zip(C.vnorm(d_rig), C.vnorm(d_src)))))))
                    self.assertLess(ang, 0.5, "%s at t=%s (back=%s): %.2f degrees off" % (b, t, back, ang))
                    checked += 1
            self.assertGreaterEqual(checked, 16)

    def test_hips_scale_and_drift(self):
        times = [0.0, 1.0]
        squat = ("squat", [("mixamorig:Hips", "translation", times, [(0.0, 1.0, 0.0), (0.0, 0.8, 0.5)])])
        scale = 14.0 / (1.0 - 0.05)   # rig hip height / hip height above the feet in the file
        for kw in ({}, {"small": True}, {"back": True}):
            rt, doc, _ = self.convert([squat], **kw)
            self.assertAlmostEqual(rt.scale, scale, 3)
            keys = doc["bones"]["hips"]["pos"]
            self.assertTrue(near(keys[0][1:], (0, 14, 0), 1e-3), keys[0])
            self.assertTrue(near(keys[-1][1:], (0, 14 - 0.2 * scale, 0), 5e-3), "no horizontal drift, height scaled: %s" % (keys[-1],))
        rt, doc, _ = self.convert([squat], keep_root=True)
        self.assertTrue(near(doc["bones"]["hips"]["pos"][-1][1:], (0, 14 - 0.2 * scale, 0.5 * scale), 5e-3), "--keep-root-motion keeps the drift")
        sway = ("sway", [("mixamorig:Hips", "translation", [0.0, 0.5, 1.0], [(0.0, 1.0, 0.0), (0.1, 1.0, 0.0), (0.0, 1.0, 0.0)])])
        rt, doc, _ = self.convert([sway])
        self.assertTrue(near(doc["bones"]["hips"]["pos"][1][1:], (0.1 * scale, 14, 0), 5e-3), "the hip sway stays: %s" % (doc["bones"]["hips"]["pos"],))

    def test_validation(self):
        rt, doc, _ = self.convert([ARMS_DOWN])
        bones = rt.rig_bones

        def broken(edit):
            d = json.loads(json.dumps(doc))
            edit(d)
            return C.validate_anim(d, bones)
        cases = {
            "format": lambda d: d.update(format="x"),
            "fps": lambda d: d.update(fps=24),
            "length": lambda d: d.update(length=0),
            "loop": lambda d: d.update(loop=1),
            "name": lambda d: d.update(name="Bras Bas"),
            "unknown bone": lambda d: d["bones"].update({"queue": {"rot": [[0, 0, 0, 0, 1]]}}),
            "unknown track": lambda d: d["bones"]["arm.L"].update(scale=[[0, 1, 1, 1]]),
            "width": lambda d: d["bones"]["arm.L"]["rot"].__setitem__(0, [0, 0, 0, 1]),
            "order": lambda d: d["bones"]["arm.L"]["rot"].__setitem__(1, [0] + d["bones"]["arm.L"]["rot"][1][1:]),
            "beyond duration": lambda d: d["bones"]["arm.L"]["rot"].__setitem__(1, [31] + d["bones"]["arm.L"]["rot"][1][1:]),
            "non-unit": lambda d: d["bones"]["arm.L"]["rot"].__setitem__(0, [0, 0, 0, 0, 2]),
            "start": lambda d: d["bones"]["arm.L"]["rot"].pop(0),
            "nan": lambda d: d["bones"]["arm.L"]["rot"].__setitem__(0, [0, float("nan"), 0, 0, 1]),
        }
        for label, edit in cases.items():
            self.assertTrue(broken(edit), "rejection expected: " + label)

    def test_cli(self):
        path = write_glb(self.dir, [ARMS_DOWN], name="hello.glb")
        out = os.path.join(self.dir, "output")
        self.assertEqual(C.main([path, "-o", out]), 0)
        produced = os.path.join(out, "hello.anim.json")
        self.assertTrue(os.path.isfile(produced), "a single clip: the file takes the source name")
        self.assertEqual(C.main(["--validate", produced]), 0)
        data = rb(produced)
        self.assertTrue(data.endswith(b"}\n") and b"\r" not in data)
        self.assertEqual(C.main([path, "-o", out, "--fps", "24"]), 1)
        self.assertEqual(C.main([path, "-o", out, "--clip", "unknown"]), 1)
        bad = write_glb(self.dir, [("x", [("mixamorig:Head", "rotation", [0.0, 1.0], [IDENT, qz(30)])])], name="without.glb")
        doc, blob = make_gltf([("x", [("mixamorig:Head", "rotation", [0.0, 1.0], [IDENT, qz(30)])])])
        for node in doc["nodes"]:
            if node["name"] == "mixamorig:Hips":
                node["name"] = "Unknown_pelvis"
        wb(bad, pack_glb(doc, blob))
        self.assertEqual(C.main([bad, "-o", out]), 1, "without a hips bone: readable error, no traceback")
        two = write_glb(self.dir, [ARMS_DOWN, ("other", [("mixamorig:Head", "rotation", [0.0, 1.0], [IDENT, qz(30)])])], name="two.glb")
        self.assertEqual(C.main([two, "-o", out]), 0)
        self.assertTrue(os.path.isfile(os.path.join(out, "arms_down.anim.json")) and os.path.isfile(os.path.join(out, "other.anim.json")))


class RealData(unittest.TestCase):
    def test_catalog_models_do_not_crash(self):
        """The downloaded GLBs (catalog/models, outside the repo): read without error; conversion if a Mixamo skeleton is in them."""
        folder = os.path.join(REPO, "catalog", "models")
        files = sorted(f for f in os.listdir(folder) if f.endswith(".glb")) if os.path.isdir(folder) else []
        if not files:
            self.skipTest("catalog/models missing")
        for f in files:
            scene = C.Scene(C.load_gltf(os.path.join(folder, f)))
            scene.clips()

    def test_fbx_through_blender(self):
        try:
            blender = C.find_blender()
        except C.ConvertError:
            self.skipTest("Blender missing")
        with tempfile.TemporaryDirectory() as tmp:
            script = os.path.join(tmp, "make_fbx.py")
            fbx = os.path.join(tmp, "gesture.fbx")
            with open(script, "w", encoding="utf-8") as f:
                f.write(MAKE_FBX)
            r = subprocess.run([blender, "-b", "--factory-startup", "--python", script, "--", fbx], capture_output=True, text=True, timeout=300)
            self.assertTrue(os.path.isfile(fbx), "Blender did not write the FBX: " + (r.stdout + r.stderr)[-500:])
            out = os.path.join(tmp, "out")
            written, _ = C.convert_file(fbx, out, blender=blender)
            self.assertEqual(len(written), 1)
            doc = written[0][1]
            self.assertEqual(doc["name"], "gesture")
            self.assertEqual(C.validate_anim(doc, C.load_rig()[1]), [])
            self.assertIn("arm.L", doc["bones"], "the arm animated in Blender must give a track")
            self.assertGreaterEqual(C.q_angle(doc["bones"]["arm.L"]["rot"][0][1:], doc["bones"]["arm.L"]["rot"][-1][1:]), 60, "arm raised then lowered by 90 degrees")


# Blender: Mixamo-style T-pose armature (Z up, facing Blender's -Y = glTF's +Z; the retarget detects the facing anyway),
# left arm animated from the T-pose downward over 30 frames, exported as FBX.
MAKE_FBX = r'''
import sys, math, bpy
dst = sys.argv[sys.argv.index("--") + 1]
bpy.ops.wm.read_factory_settings(use_empty=True)
arm_data = bpy.data.armatures.new("Armature")
obj = bpy.data.objects.new("Armature", arm_data)
bpy.context.scene.collection.objects.link(obj)
bpy.context.view_layer.objects.active = obj
bpy.ops.object.mode_set(mode="EDIT")
def bone(name, head, tail, parent=None):
    b = arm_data.edit_bones.new(name)
    b.head, b.tail = head, tail
    if parent:
        b.parent = arm_data.edit_bones[parent]
    return b
P = "mixamorig:"
bone(P + "Hips", (0, 0, 1.0), (0, 0, 1.1))
bone(P + "Spine", (0, 0, 1.1), (0, 0, 1.2), P + "Hips")
bone(P + "Spine1", (0, 0, 1.2), (0, 0, 1.3), P + "Spine")
bone(P + "Spine2", (0, 0, 1.3), (0, 0, 1.5), P + "Spine1")
bone(P + "Neck", (0, 0, 1.5), (0, 0, 1.6), P + "Spine2")
bone(P + "Head", (0, 0, 1.6), (0, 0, 1.8), P + "Neck")
for side, sx in (("Left", 1), ("Right", -1)):
    bone(P + side + "Shoulder", (0.05 * sx, 0, 1.45), (0.20 * sx, 0, 1.45), P + "Spine2")
    bone(P + side + "Arm", (0.20 * sx, 0, 1.45), (0.50 * sx, 0, 1.45), P + side + "Shoulder")
    bone(P + side + "ForeArm", (0.50 * sx, 0, 1.45), (0.75 * sx, 0, 1.45), P + side + "Arm")
    bone(P + side + "Hand", (0.75 * sx, 0, 1.45), (0.90 * sx, 0, 1.45), P + side + "ForeArm")
    bone(P + side + "UpLeg", (0.10 * sx, 0, 0.95), (0.10 * sx, 0, 0.50), P + "Hips")
    bone(P + side + "Leg", (0.10 * sx, 0, 0.50), (0.10 * sx, 0, 0.05), P + side + "UpLeg")
    bone(P + side + "Foot", (0.10 * sx, 0, 0.05), (0.10 * sx, 0.12, 0.0), P + side + "Leg")
bpy.ops.object.mode_set(mode="POSE")
pb = obj.pose.bones[P + "LeftArm"]
pb.rotation_mode = "QUATERNION"
bpy.context.scene.frame_start, bpy.context.scene.frame_end = 1, 31
for frame, ang in ((1, 0.0), (31, -90.0)):
    pb.rotation_quaternion = (math.cos(math.radians(ang) / 2), math.sin(math.radians(ang) / 2), 0, 0)   # local X axis of a bone pointing toward +X: the arm lowers
    pb.keyframe_insert("rotation_quaternion", frame=frame)
bpy.ops.object.mode_set(mode="OBJECT")
bpy.ops.export_scene.fbx(filepath=dst, add_leaf_bones=False, bake_anim=True, bake_anim_use_all_actions=False, bake_anim_use_nla_strips=False)
'''


class Emotes(unittest.TestCase):
    """The original emotes of emotes.py: valid skidded-anim/1, hands that meet in clap, no horizontal drift."""

    def test_emotes(self):
        import emotes
        rig = json.load(open(emotes.RIG, encoding="utf-8"))
        self.assertGreaterEqual(len(emotes.EMOTES), 6)
        for name, (length, loop, keys) in emotes.EMOTES.items():
            doc = emotes.build(name, length, loop, keys, rig)   # raises on any validation problem
            rest = {b["name"]: b["pivot"] for b in rig["bones"]}["hips"]
            for k in doc["bones"].get("hips", {}).get("pos", []):
                self.assertEqual((k[1], k[3]), (rest[0], rest[2]), name + ": a cosmetic never moves the player sideways")
        clap = emotes.build("clap", *emotes.EMOTES["clap"], rig)
        _, tips = emotes.world(rig, emotes.sample(clap, 5))
        self.assertLess(math.dist(tips["hand.L"], tips["hand.R"]), 3.0)


if __name__ == "__main__":
    unittest.main(verbosity=1)
