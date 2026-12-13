"""Original emotes, authored as key poses on the frozen rig and written as skidded-anim/1.

    python -I emotes.py -o <anims folder> [--preview <png folder>]

Each emote is a list of key poses: (frame, {bone: (x, y, z) degrees}, optional hips offset in px). A bone keeps its last angle
until its next key; between two keys the runtime interpolates (slerp). Angles are local to the bone, applied Z, then X, then Y.
Axes of the rig: Y up, the avatar faces +Z, its left is +X. Arm hanging down; X -90 raises it forward, Z +90 (left) / Z -90
(right) raises it sideways.

--preview draws each emote as a stick figure (front and side view, 8 frames) computed from the rig, to check the poses by eye.
"""
import argparse
import json
import math
import os
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import convert  # noqa: E402  (FORMAT, FPS, validate_anim)

RIG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "platform", "src", "main", "resources", "skidded",
                   "cosmetics", "model", "rig.json")

L, R = ".L", ".R"


def arms(l, r):
    """Both arms as (arm, forearm) angle pairs: shortcut for symmetrical poses."""
    return {"arm.L": l[0], "forearm.L": l[1], "arm.R": r[0], "forearm.R": r[1]}


def pose(*parts, **bones):
    out = {}
    for p in parts:
        out.update(p)
    out.update({k.replace("_L", ".L").replace("_R", ".R"): v for k, v in bones.items()})
    return out


Z0 = (0, 0, 0)

# name: (length in frames, loop, [(frame, pose, hips offset or None)])
EMOTES = {
    "wave": (60, False, [
        (0, pose(arms((Z0, Z0), (Z0, Z0))), None),
        (10, pose(arms((Z0, Z0), ((0, 0, -150), (0, 0, -20)))), None),
        (20, pose(arms((Z0, Z0), ((0, 0, -150), (0, 0, 25))), head=(0, -10, 5)), None),
        (30, pose(arms((Z0, Z0), ((0, 0, -150), (0, 0, -25)))), None),
        (40, pose(arms((Z0, Z0), ((0, 0, -150), (0, 0, 25))), head=(0, -10, 5)), None),
        (50, pose(arms((Z0, Z0), ((0, 0, -150), (0, 0, -20)))), None),
        (60, pose(arms((Z0, Z0), (Z0, Z0)), head=Z0), None),
    ]),
    "cheer": (45, False, [
        (0, pose(arms((Z0, Z0), (Z0, Z0)), thigh_L=Z0, thigh_R=Z0, shin_L=Z0, shin_R=Z0), (0, 0, 0)),
        (8, pose(arms(((-20, 0, 20), (-30, 0, 0)), ((-20, 0, -20), (-30, 0, 0))), thigh_L=(-30, 0, 0), thigh_R=(-30, 0, 0),
                 shin_L=(45, 0, 0), shin_R=(45, 0, 0)), (0, -2, 0)),
        (16, pose(arms(((0, 0, 165), (0, 0, 10)), ((0, 0, -165), (0, 0, -10))), thigh_L=Z0, thigh_R=Z0, shin_L=Z0,
                  shin_R=Z0, head=(-15, 0, 0)), (0, 3, 0)),
        (24, pose(arms(((0, 0, 160), (0, 0, 20)), ((0, 0, -160), (0, 0, -20))), thigh_L=(-15, 0, 0), thigh_R=(-15, 0, 0),
                  shin_L=(20, 0, 0), shin_R=(20, 0, 0)), (0, 0, 0)),
        (34, pose(arms(((0, 0, 160), (0, 0, 20)), ((0, 0, -160), (0, 0, -20))), thigh_L=Z0, thigh_R=Z0, shin_L=Z0, shin_R=Z0,
                  head=(-15, 0, 0)), (0, 0, 0)),
        (45, pose(arms((Z0, Z0), (Z0, Z0)), head=Z0), (0, 0, 0)),
    ]),
    # arms forward; open: slightly outward, shut: turned inward about Y until the hands meet in front of the chest
    "clap": (40, True, [
        (0, pose(arms(((-75, 10, 0), (-15, 0, 0)), ((-75, -10, 0), (-15, 0, 0)))), None),
        (5, pose(arms(((-75, -28, 0), (-15, 0, 0)), ((-75, 28, 0), (-15, 0, 0)))), None),
        (10, pose(arms(((-75, 10, 0), (-15, 0, 0)), ((-75, -10, 0), (-15, 0, 0)))), None),
        (15, pose(arms(((-75, -28, 0), (-15, 0, 0)), ((-75, 28, 0), (-15, 0, 0)))), None),
        (20, pose(arms(((-75, 10, 0), (-15, 0, 0)), ((-75, -10, 0), (-15, 0, 0))), head=(0, 15, 0)), None),
        (25, pose(arms(((-75, -28, 0), (-15, 0, 0)), ((-75, 28, 0), (-15, 0, 0)))), None),
        (30, pose(arms(((-75, 10, 0), (-15, 0, 0)), ((-75, -10, 0), (-15, 0, 0))), head=(0, -15, 0)), None),
        (35, pose(arms(((-75, -28, 0), (-15, 0, 0)), ((-75, 28, 0), (-15, 0, 0)))), None),
        (40, pose(arms(((-75, 10, 0), (-15, 0, 0)), ((-75, -10, 0), (-15, 0, 0))), head=Z0), None),
    ]),
    "headbang": (30, True, [
        (0, pose(arms(((-30, 0, 15), (-80, 0, 0)), ((-30, 0, -15), (-80, 0, 0))), chest=(-5, 0, 0), neck=(-10, 0, 0),
                 head=(-20, 0, 0)), (0, 0, 0)),
        (8, pose(arms(((-50, 0, 15), (-100, 0, 0)), ((-50, 0, -15), (-100, 0, 0))), chest=(15, 0, 0), neck=(15, 0, 0),
                 head=(25, 0, 0)), (0, -1, 0)),
        (15, pose(arms(((-30, 0, 15), (-80, 0, 0)), ((-30, 0, -15), (-80, 0, 0))), chest=(-5, 0, 0), neck=(-10, 0, 0),
                  head=(-20, 0, 0)), (0, 0, 0)),
        (23, pose(arms(((-50, 0, 15), (-100, 0, 0)), ((-50, 0, -15), (-100, 0, 0))), chest=(15, 0, 0), neck=(15, 0, 0),
                  head=(25, 0, 0)), (0, -1, 0)),
        (30, pose(arms(((-30, 0, 15), (-80, 0, 0)), ((-30, 0, -15), (-80, 0, 0))), chest=(-5, 0, 0), neck=(-10, 0, 0),
                  head=(-20, 0, 0)), (0, 0, 0)),
    ]),
    "robot": (60, True, [
        (0, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=Z0, chest=Z0), None),
        (6, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=(0, 30, 0), chest=Z0), None),
        (15, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=(0, 30, 0), chest=(0, 20, 0)), None),
        (21, pose(arms(((0, 0, 0), (-90, 0, 0)), ((-90, 0, 0), (0, 0, 0))), head=(0, 30, 0), chest=(0, 20, 0)), None),
        (30, pose(arms(((0, 0, 0), (-90, 0, 0)), ((-90, 0, 0), (0, 0, 0))), head=(0, -30, 0), chest=(0, 20, 0)), None),
        (36, pose(arms(((0, 0, 0), (-90, 0, 0)), ((-90, 0, 0), (0, 0, 0))), head=(0, -30, 0), chest=(0, -20, 0)), None),
        (45, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=(0, -30, 0), chest=(0, -20, 0)), None),
        (51, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=Z0, chest=(0, -20, 0)), None),
        (60, pose(arms(((-90, 0, 0), (0, 0, 0)), ((0, 0, 0), (-90, 0, 0))), head=Z0, chest=Z0), None),
    ]),
    "shuffle": (40, True, [
        (0, pose(arms(((-40, 0, 20), (-70, 0, 0)), ((20, 0, -20), (-40, 0, 0))), hips=(0, 15, 0), thigh_L=(-50, 0, 0),
                 shin_L=(70, 0, 0), thigh_R=(5, 0, 0), shin_R=(5, 0, 0)), (0, -1, 0)),
        (10, pose(arms(((0, 0, 15), (-30, 0, 0)), ((0, 0, -15), (-30, 0, 0))), hips=(0, 0, 0), thigh_L=(-10, 0, 0),
                  shin_L=(15, 0, 0), thigh_R=(-10, 0, 0), shin_R=(15, 0, 0)), (0, -1.5, 0)),
        (20, pose(arms(((20, 0, 20), (-40, 0, 0)), ((-40, 0, -20), (-70, 0, 0))), hips=(0, -15, 0), thigh_L=(5, 0, 0),
                  shin_L=(5, 0, 0), thigh_R=(-50, 0, 0), shin_R=(70, 0, 0)), (0, -1, 0)),
        (30, pose(arms(((0, 0, 15), (-30, 0, 0)), ((0, 0, -15), (-30, 0, 0))), hips=(0, 0, 0), thigh_L=(-10, 0, 0),
                  shin_L=(15, 0, 0), thigh_R=(-10, 0, 0), shin_R=(15, 0, 0)), (0, -1.5, 0)),
        (40, pose(arms(((-40, 0, 20), (-70, 0, 0)), ((20, 0, -20), (-40, 0, 0))), hips=(0, 15, 0), thigh_L=(-50, 0, 0),
                  shin_L=(70, 0, 0), thigh_R=(5, 0, 0), shin_R=(5, 0, 0)), (0, -1, 0)),
    ]),
    "bow": (60, False, [
        (0, pose(arms((Z0, Z0), (Z0, Z0)), spine=Z0, chest=Z0, head=Z0), None),
        (15, pose(arms(((-20, 0, 5), (-20, 0, 0)), ((-60, 30, 0), (-80, 0, 0))), spine=(25, 0, 0), chest=(20, 0, 0),
                  head=(10, 0, 0)), None),
        (40, pose(arms(((-20, 0, 5), (-20, 0, 0)), ((-60, 30, 0), (-80, 0, 0))), spine=(25, 0, 0), chest=(20, 0, 0),
                  head=(10, 0, 0)), None),
        (60, pose(arms((Z0, Z0), (Z0, Z0)), spine=Z0, chest=Z0, head=Z0), None),
    ]),
}


# --- quaternions (x, y, z, w)

def q_axis(axis, deg):
    h = math.radians(deg) / 2
    s = math.sin(h)
    return (axis[0] * s, axis[1] * s, axis[2] * s, math.cos(h))


def q_mul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (aw * bx + ax * bw + ay * bz - az * by, aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw, aw * bw - ax * bx - ay * by - az * bz)


def q_euler(e):
    """Z first, then X, then Y (q = qy * qx * qz)."""
    return q_mul(q_axis((0, 1, 0), e[1]), q_mul(q_axis((1, 0, 0), e[0]), q_axis((0, 0, 1), e[2])))


def q_rot(q, v):
    x, y, z, w = q
    p = q_mul(q_mul(q, (v[0], v[1], v[2], 0.0)), (-x, -y, -z, w))
    return p[:3]


def q_slerp(a, b, t):
    d = sum(x * y for x, y in zip(a, b))
    if d < 0:
        b, d = tuple(-c for c in b), -d
    if d > 0.9995:
        r = tuple(x + (y - x) * t for x, y in zip(a, b))
    else:
        th = math.acos(d)
        s = math.sin(th)
        r = tuple((math.sin((1 - t) * th) * x + math.sin(t * th) * y) / s for x, y in zip(a, b))
    n = math.sqrt(sum(c * c for c in r))
    return tuple(c / n for c in r)


# --- building

def build(name, length, loop, keys, rig):
    pivots = {b["name"]: b["pivot"] for b in rig["bones"]}
    bones = {}
    named = sorted({b for _, p, _ in keys for b in p})
    for b in named:
        if b not in pivots:
            raise ValueError("%s: bone unknown to the rig: %s" % (name, b))
        track, last = [], Z0
        for frame, p, _ in keys:
            last = p.get(b, last)
            q = q_euler(last)
            if track and sum(x * y for x, y in zip(track[-1][1:], q)) < 0:
                q = tuple(-c for c in q)   # same hemisphere as the previous key: slerp takes the short path
            track.append([frame] + [round(c, 5) for c in q])
        bones[b] = {"rot": track}
    if any(h is not None for _, _, h in keys):
        rest = pivots["hips"]
        track, last = [], (0, 0, 0)
        for frame, _, h in keys:
            last = h if h is not None else last
            track.append([frame] + [round(rest[i] + last[i], 3) for i in range(3)])
        bones["hips"] = dict(bones.get("hips", {}), pos=track)
    doc = {"format": convert.FORMAT, "name": name, "fps": convert.FPS, "length": length, "loop": loop, "rig": rig["format"],
           "source": "original, authored in tools/cosmetics/emotes.py (GPL-3.0, this project)", "bones": bones}
    problems = convert.validate_anim(doc, pivots)
    if problems:
        raise ValueError("%s: %s" % (name, "; ".join(problems)))
    return doc


def sample(doc, frame):
    """Local rotations and hips position at a frame (linear between keys, like the runtime)."""
    out = {}
    for b, tracks in doc["bones"].items():
        for kind, keys in tracks.items():
            k0 = max((k for k in keys if k[0] <= frame), key=lambda k: k[0])
            k1 = min((k for k in keys if k[0] >= frame), key=lambda k: k[0])
            t = 0 if k1[0] == k0[0] else (frame - k0[0]) / (k1[0] - k0[0])
            if kind == "rot":
                out[(b, "rot")] = q_slerp(tuple(k0[1:]), tuple(k1[1:]), t)
            else:
                out[(b, "pos")] = tuple(a + (c - a) * t for a, c in zip(k0[1:], k1[1:]))
    return out


def world(rig, s):
    """World positions of every bone pivot, and of the head top, hands and feet ends."""
    rot, posw = {}, {}
    piv = {b["name"]: b["pivot"] for b in rig["bones"]}
    for b in rig["bones"]:
        n, p = b["name"], b["parent"]
        local = s.get((n, "rot"), (0.0, 0.0, 0.0, 1.0))
        if p is None:
            rot[n], posw[n] = local, tuple(piv[n])
            continue
        off = tuple(piv[n][i] - piv[p][i] for i in range(3))
        d = q_rot(rot[p], off)
        posw[n] = s[(n, "pos")] if (n, "pos") in s else tuple(posw[p][i] + d[i] for i in range(3))
        rot[n] = q_mul(rot[p], local)
    ends = {"head": (0, 8, 0), "hand.L": (0, -3, 0), "hand.R": (0, -3, 0), "foot.L": (0, -2, 2), "foot.R": (0, -2, 2)}
    tips = {b: tuple(posw[b][i] + q_rot(rot[b], e)[i] for i in range(3)) for b, e in ends.items()}
    return posw, tips


# --- preview: a tiny PNG writer (no dependency)

def png(path, w, h, px):
    raw = b"".join(b"\x00" + bytes(px[y * w * 3:(y + 1) * w * 3]) for y in range(h))

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def line(px, w, h, a, b, col):
    n = int(max(abs(b[0] - a[0]), abs(b[1] - a[1]))) + 1
    for i in range(n + 1):
        x = int(round(a[0] + (b[0] - a[0]) * i / n))
        y = int(round(a[1] + (b[1] - a[1]) * i / n))
        for dx in (0, 1):
            for dy in (0, 1):
                if 0 <= x + dx < w and 0 <= y + dy < h:
                    o = ((y + dy) * w + x + dx) * 3
                    px[o:o + 3] = col


def preview(doc, rig, path, cells=8):
    cw, ch, sc = 120, 190, 4
    w, h = cw * cells, ch * 2
    px = bytearray(b"\x14\x16\x1c" * (w * h))
    parents = {b["name"]: b["parent"] for b in rig["bones"]}
    left = (90, 170, 255)
    right = (255, 120, 90)
    mid = (230, 230, 230)
    for c in range(cells):
        f = round(doc["length"] * c / (cells - 1))
        posw, tips = world(rig, sample(doc, f))
        for row, (ax, sign) in enumerate(((0, 1), (2, 1))):   # front view (seen from +Z: the avatar's left on screen right), side view from its right
            ox, oy = c * cw + cw // 2, row * ch + ch - 10

            def P(v):
                return (ox + sign * v[ax] * sc, oy - v[1] * sc)
            segs = [(posw[n], posw[p], n) for n, p in parents.items() if p and p != "root"]
            segs += [(tips[b], posw[b], b) for b in tips]
            for a, b, n in segs:
                col = left if n.endswith(L) else right if n.endswith(R) else mid
                line(px, w, h, P(a), P(b), col)
    png(path, w, h, px)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("-o", "--out", required=True)
    ap.add_argument("--preview")
    a = ap.parse_args()
    with open(RIG, encoding="utf-8") as f:
        rig = json.load(f)
    os.makedirs(a.out, exist_ok=True)
    if a.preview:
        os.makedirs(a.preview, exist_ok=True)
    for name, (length, loop, keys) in EMOTES.items():
        doc = build(name, length, loop, keys, rig)
        with open(os.path.join(a.out, name + ".anim.json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(doc, f, separators=(",", ":"))
            f.write("\n")
        if a.preview:
            preview(doc, rig, os.path.join(a.preview, name + ".png"))
        print("%s: %d frames, %d bones" % (name, length, len(doc["bones"])))


if __name__ == "__main__":
    main()
