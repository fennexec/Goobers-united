"""What the model generators share: cubes with painted sides on one texture, written as Bedrock geometry that Blockbench opens, and a quick look at them.

Lengths are millimetres, x to the right, y up, the muzzle to -z. Rotations are degrees, z after y after x.
"""
import json, math, os, zlib
import numpy as np
from PIL import Image

ASSETS = "src/main/resources/assets/bellum"
FACES = ("north", "south", "east", "west", "up", "down")

def rgb(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) if isinstance(c, str) else c
def shade(c, by):
    return tuple(max(0, min(255, int(round(v * by)))) for v in rgb(c))
def mix(a, b, t):
    a, b = rgb(a), rgb(b)
    return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))
def noise(*at):
    h = 7
    for a in at:
        h = (h * 374761393 + int(math.floor(a)) * 668265263) & 0xffffffff
        h = ((h ^ h >> 13) * 1274126177) & 0xffffffff
    return ((h ^ h >> 16) & 1023) / 1023

def smooth(at, seed):
    """Noise in space from 0 to 1 without edges, for many places at once."""
    cell = np.floor(at).astype(np.int64); f = at - cell; f = f * f * (3 - 2 * f)
    total = np.zeros(at.shape[:-1])
    for k in range(8):
        o = np.array((k & 1, k >> 1 & 1, k >> 2 & 1)); c = cell + o
        h = (c[..., 0] * 374761393 + c[..., 1] * 668265263 + c[..., 2] * 2147483647 + seed * 1274126177) & 0xffffffff
        h = ((h ^ h >> 13) * 1274126177) & 0xffffffff
        total += ((h ^ h >> 16) & 1023) / 1023 * np.prod(np.where(o == 1, f, 1 - f), axis=-1)
    return total

class Side:
    """Where a texel is: u, v in mm on a piece of surface of size w, h; its name; how far the next sharp edge is, and which way it looks."""
    def __init__(self, u, v, w, h, name, part, px, edge, normal):
        self.u, self.v, self.w, self.h, self.name, self.part, self.px, self.edge, self.n = u, v, w, h, name, part, px, edge, normal

def metal(colour, rough=0.045, wear=0.35, sheen=0.30):
    """Steel: brushed along its length, rubbed bare at sharp edges, with the light it would mirror painted on where it is round."""
    def paint(s):
        seed = zlib.crc32(s.part.encode()) & 255
        i, j = s.u / s.px, s.v / s.px
        f = 1 + rough * (2 * noise(j, seed, 3) - 1) + rough * 0.8 * (2 * noise(i, j, seed) - 1)
        x, y, z = s.n
        glint = max(0.0, 0.62 * abs(x) + 0.74 * y + 0.1 * z)
        f *= 0.93 + sheen * glint ** 7 - 0.10 * max(0.0, -y)
        if s.edge < s.px * 0.9: f *= 1 + wear * (0.35 + 0.75 * noise(i / 3, j / 3, seed, 9))
        elif s.edge < s.px * 1.9 and noise(i / 2, j / 2, seed, 12) > 0.72: f *= 1 + wear * 0.35
        return shade(colour, f)
    return paint

def wood(colour, dark):
    def paint(s):
        a, b = (s.v, s.u) if s.h > s.w else (s.u, s.v)
        ring = math.sin((b + 2.2 * math.sin(a / 17) + 1.2 * math.sin(a / 7)) * 0.85)
        t = 0.5 + 0.5 * ring
        f = 1 + 0.10 * (noise(a / s.px / 4, b / s.px, 2) - 0.5)
        f *= 0.9 + 0.22 * max(0, abs(s.n[0])) ** 3
        return shade(mix(dark, colour, t * 0.8 + 0.2 * noise(a / s.px / 3, b / s.px, 8)), f)
    return paint

def flat(colour, rough=0.04):
    return lambda s: shade(colour, 1 + rough * (2 * noise(s.u / s.px, s.v / s.px, 4) - 1))

def turned(rot, pivot):
    """A function that turns points and one that turns directions."""
    if not rot: return (lambda p: np.array(p, float)), (lambda n: np.array(n, float))
    m, c = turn(rot), np.array(pivot, float)
    return (lambda p: m @ (np.array(p, float) - c) + c), (lambda n: m @ np.array(n, float))

def turn(rot):
    x, y, z = (math.radians(r) for r in rot)
    rx = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rz = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return rz @ ry @ rx

def arc(cx, cy, r, a0, a1, steps):
    """Points of an arc; degrees, 0 to the right and 90 up."""
    return [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / steps)), cy + r * math.sin(math.radians(a0 + (a1 - a0) * i / steps))) for i in range(steps + 1)]

def rounded(points, steps=3):
    """An outline whose corners (a, b, radius) are rounded."""
    out, n = [], len(points)
    for i, p in enumerate(points):
        r = p[2] if len(p) > 2 else 0
        here, before, after = np.array(p[:2], float), np.array(points[i - 1][:2], float), np.array(points[(i + 1) % n][:2], float)
        k = max(1, round(steps * DETAIL)) if DETAIL < 1 else steps
        if r <= 0: out.append(tuple(here)); continue
        u, v = before - here, after - here
        r = min(r, np.linalg.norm(u) * 0.49, np.linalg.norm(v) * 0.49)
        a, b = here + u / np.linalg.norm(u) * r, here + v / np.linalg.norm(v) * r
        for j in range(k + 1):
            t = j / k
            out.append(tuple((1 - t) ** 2 * a + 2 * t * (1 - t) * here + t * t * b))
    return out

def band(path, thick):
    """The outline of a strap along a path; thick may be a number for each point."""
    t = thick if isinstance(thick, (list, tuple)) else [thick] * len(path)
    left, right = [], []
    for i, p in enumerate(path):
        a, b = np.array(path[max(0, i - 1)], float), np.array(path[min(len(path) - 1, i + 1)], float)
        d = (b - a) / np.linalg.norm(b - a); n = np.array([-d[1], d[0]])
        left.append(tuple(np.array(p) + n * t[i] / 2)); right.append(tuple(np.array(p) - n * t[i] / 2))
    return left + right[::-1]

DETAIL = 1.0
# Left out where nobody can see them
SMALL = {'rib', 'front rib', 'rail', 'frame line', 'screw', 'medallion', 'pin', 'stop rib', 'safety rib', 'mag hole', 'mag groove', 'mag lip', 'dot', 'guide rod', 'extractor', 'primer', 'name', 'takedown', 'stop pin', 'mag release', 'follower', 'hammer seat', 'hammer spur', 'bore'}

def area(o): return sum(o[i - 1][0] * o[i][1] - o[i][0] * o[i - 1][1] for i in range(len(o))) / 2

def triangles(o):
    """Cuts a polygon that runs against the clock into triangles, ear by ear."""
    left, out = list(range(len(o))), []
    cross = lambda a, b, c: (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    guard = 0
    while len(left) > 3 and guard < 5000:
        best = None
        for k in range(len(left)):
            guard += 1
            i, j, l = left[k - 1], left[k], left[(k + 1) % len(left)]
            c = cross(o[i], o[j], o[l])
            if c <= 1e-9: continue
            if any(cross(o[i], o[j], o[m]) >= -1e-9 and cross(o[j], o[l], o[m]) >= -1e-9 and cross(o[l], o[i], o[m]) >= -1e-9 for m in left if m not in (i, j, l)
                   and o[m] not in (o[i], o[j], o[l])): continue
            worst = min(math.dist(o[i], o[l]), 1e9)
            if best is None or worst < best[0]: best = (worst, k, (i, j, l))
        if best is None: break
        out.append(best[2]); left.pop(best[1])
    if len(left) == 3: out.append(tuple(left))
    return out

class Patch:
    """A piece of surface with a rectangle of its own on the texture."""
    def __init__(self, part, name, w, h, paint, creases, normals):
        self.part, self.name, self.w, self.h, self.paint, self.creases, self.normals = part, name, max(w, 0.01), max(h, 0.01), paint, creases, normals
        self.faces = []  # four corners each: (place, normal, (u, v) in mm)

class Model:
    def __init__(self, name, size, density):
        self.name, self.size, self.density = name, size, density
        self.bones, self.order = {}, []
        self.bone("root", None, (0, 0, 0))
    def bone(self, name, parent="root", pivot=(0, 0, 0)):
        self.bones[name] = {"parent": parent, "pivot": list(pivot), "patches": []}
        self.order.append(name)
        self.now = name
        return self
    def add(self, patch):
        if patch.faces and not (DETAIL < 0.3 and patch.part in SMALL): self.bones[self.now]["patches"].append(patch)
    def patches(self):
        return [p for n in self.order for p in self.bones[n]["patches"]]

    # ---------------------------------------------------------------- shapes
    AXES = {"x": (lambda a, b, c: (c, b, a), 1), "z": (lambda a, b, c: (a, b, c), -1), "y": (lambda a, b, c: (a, c, b), 1)}

    def extrude(self, name, axis, outline, c0, c1, paint, bevel=0.0, bevels=None, rot=None, pivot=(0, 0, 0), smooth=50, caps=(True, True), cap=None, rings=None, steps=2):
        """Draws an outline along an axis. The outline is (z, y) for x, (x, y) for z and (x, z) for y; its ends are rounded by bevel.
        rings: [(c, scale a, scale b, shift a, shift b)] between the ends for what gets thicker or bends."""
        place, _ = self.AXES[axis]
        move, turn_ = turned(rot, pivot)
        o = [tuple(p) for i, p in enumerate(outline) if math.dist(p, outline[i - 1]) > 1e-6]
        if area(o) < 0: o = o[::-1]
        n = len(o)
        if c0 > c1: c0, c1 = c1, c0
        normals = []
        for i in range(n):
            a, b = o[i], o[(i + 1) % n]; l = math.dist(a, b)
            normals.append(((b[1] - a[1]) / l, -(b[0] - a[0]) / l))
        at, creases = [0.0], []
        for i in range(n): at.append(at[-1] + math.dist(o[i], o[(i + 1) % n]))
        ends = []  # the normal at both ends of each edge
        limit = math.cos(math.radians(smooth))
        def mean(p, q):
            m = (p[0] + q[0], p[1] + q[1]); l = math.hypot(*m); return (m[0] / l, m[1] / l)
        miter = []
        for i in range(n):
            before, here = normals[i - 1], normals[i]
            dot = before[0] * here[0] + before[1] * here[1]
            k = 1 / max(0.35, 1 + dot)
            miter.append((-(before[0] + here[0]) * k, -(before[1] + here[1]) * k))
            if dot < limit: creases.append(at[i])
        for i in range(n):
            before, here, after = normals[i - 1], normals[i], normals[(i + 1) % n]
            ends.append((mean(before, here) if before[0] * here[0] + before[1] * here[1] >= limit else here, mean(after, here) if after[0] * here[0] + after[1] * here[1] >= limit else here))
        b0, b1 = bevels or (bevel, bevel)
        if DETAIL < 0.3: b0 = b1 = 0
        if DETAIL < 0.5: steps = 1
        path = []  # (c, inset, out along c, scales and shifts)
        still = (1, 1, 0, 0)
        first, last = (rings[0][1:] if rings else still), (rings[-1][1:] if rings else still)
        if b0 > 0: path += [(c0 + b0 * (1 - math.sin(math.radians(90 * (1 - k / steps)))), b0 * (1 - math.cos(math.radians(90 * (1 - k / steps)))), -math.sin(math.radians(90 * (1 - k / steps))), first) for k in range(steps)]
        path.append((c0 + b0, 0, 0, first))
        for r in (rings or []): path.append((r[0], 0, 0, r[1:]))
        path.append((c1 - b1, 0, 0, last))
        if b1 > 0: path += [(c1 - b1 * (1 - math.sin(math.radians(90 * k / steps))), b1 * (1 - math.cos(math.radians(90 * k / steps))), math.sin(math.radians(90 * k / steps)), last) for k in range(1, steps + 1)]
        def point(i, ring):
            c, inset, _, (sa, sb, da, db) = ring
            return place((o[i][0] + miter[i][0] * inset) * sa + da, (o[i][1] + miter[i][1] * inset) * sb + db, c)
        total = c1 - c0
        side = Patch(name, "side", total, at[-1], paint, creases, None)
        side.rims = (b0 > 0, b1 > 0)  # where no bevel is, something else goes on
        mirrored = axis != "z"  # these axes change the hand
        for k in range(len(path) - 1):
            r0, r1 = path[k], path[k + 1]
            if abs(r0[0] - r1[0]) < 1e-9 and abs(r0[1] - r1[1]) < 1e-9: continue
            for i in range(n):
                j = (i + 1) % n
                def corner(q, ring, edge):
                    m, s = ends[i][edge], ring[2]; c = math.sqrt(max(0, 1 - s * s))
                    return (move(point(q, ring)), turn_(place(m[0] * c, m[1] * c, s)), (ring[0] - c0, at[i] if edge == 0 else at[i + 1]))
                quad = [corner(i, r0, 0), corner(j, r0, 1), corner(j, r1, 1), corner(i, r1, 0)]
                side.faces.append(quad[::-1] if mirrored else quad)
        self.add(side)
        lo, hi = (min(p[0] for p in o), min(p[1] for p in o)), (max(p[0] for p in o), max(p[1] for p in o))
        cut = triangles(o)
        for which, ring, up in ((0, path[0], -1), (1, path[-1], 1)):
            if not caps[which]: continue
            title = {("x", -1): "west", ("x", 1): "east", ("z", -1): "north", ("z", 1): "south", ("y", -1): "down", ("y", 1): "up"}[axis, up]
            patch = Patch(name, title, hi[0] - lo[0], hi[1] - lo[1], cap or paint, None, turn_(place(0, 0, up)))
            patch.outline = [(self.flat(title, p, lo, hi)) for p in o]
            normal = turn_(place(0, 0, up))
            for t in cut:
                pts = [(move(point(i, ring)), normal, self.flat(title, (o[i][0] + miter[i][0] * ring[1], o[i][1] + miter[i][1] * ring[1]), lo, hi)) for i in t]
                if (up < 0) != mirrored: pts = pts[::-1]
                patch.faces.append(pts + [pts[2]])
            self.add(patch)

    @staticmethod
    def flat(title, p, lo, hi):
        """Where a point of an end lies on its picture, as one sees it from outside."""
        a = hi[0] - p[0] if title in ("east", "north") else p[0] - lo[0]
        return (a, p[1] - lo[1] if title in ("up", "down") else hi[1] - p[1])

    def both(self, name, outline, x0, x1, paint, **more):
        """A plate on the right side and its mirror image on the left."""
        self.extrude(name, "x", outline, x0, x1, paint, **{**more, "bevels": (0, more.get("bevel", 0)), "caps": (False, True)})
        self.extrude(name, "x", outline, -x1, -x0, paint, **{**more, "bevels": (more.get("bevel", 0), 0), "caps": (True, False)})

    def block(self, name, a, b, paint, r=1.0, **more):
        """A box with round edges, along its longest side."""
        lo, hi = [min(a[i], b[i]) for i in range(3)], [max(a[i], b[i]) for i in range(3)]
        long = max(range(3), key=lambda i: hi[i] - lo[i])
        axis, (i, j) = [("x", (2, 1)), ("y", (0, 2)), ("z", (0, 1))][long]
        r = min(r, (hi[i] - lo[i]) * 0.45, (hi[j] - lo[j]) * 0.45)
        o = rounded([(lo[i], lo[j], r), (hi[i], lo[j], r), (hi[i], hi[j], r), (lo[i], hi[j], r)], 2)
        self.extrude(name, axis, o, lo[long], hi[long], paint, bevel=min(r, (hi[long] - lo[long]) * 0.4), **more)

    def lathe(self, name, axis, centre, profile, paint, sides=12, rot=None, pivot=(0, 0, 0), smooth=40):
        """Turns a profile of (along, radius) around an axis."""
        if DETAIL < 1: sides = max(6, int(sides * DETAIL))
        place = {"z": lambda a, b, c: (centre[0] + a, centre[1] + b, c), "x": lambda a, b, c: (c, centre[1] + b, centre[0] + a), "y": lambda a, b, c: (centre[0] + a, c, centre[1] + b)}[axis]
        way = {"z": lambda a, b, c: (a, b, c), "x": lambda a, b, c: (c, b, a), "y": lambda a, b, c: (a, c, b)}[axis]
        move, turn_ = turned(rot, pivot)
        around = 2 * math.pi * max(r for _, r in profile)
        at = [0.0]
        for i in range(1, len(profile)): at.append(at[-1] + math.dist(profile[i], profile[i - 1]))
        slopes = []
        for i in range(1, len(profile)):
            (c0, r0), (c1, r1) = profile[i - 1], profile[i]; l = max(1e-9, math.dist(profile[i], profile[i - 1]))
            slopes.append((-(r1 - r0) / l, (c1 - c0) / l))  # along, outwards
        def normal(seg, end):
            here = slopes[seg]; o = seg + (1 if end else -1)
            if 0 <= o < len(slopes) and here[0] * slopes[o][0] + here[1] * slopes[o][1] > math.cos(math.radians(smooth)):
                m = (here[0] + slopes[o][0], here[1] + slopes[o][1]); l = math.hypot(*m); return (m[0] / l, m[1] / l)
            return here
        patch = Patch(name, "round", at[-1], around, paint, [], None)
        for seg in range(len(slopes)):
            n0, n1 = normal(seg, False), normal(seg, True)
            for k in range(sides):
                a0, a1 = 2 * math.pi * k / sides, 2 * math.pi * (k + 1) / sides
                def corner(a, end):
                    c, r = profile[seg + end]; m = n1 if end else n0
                    return (move(place(r * math.cos(a), r * math.sin(a), c)), turn_(way(m[1] * math.cos(a), m[1] * math.sin(a), m[0])), (at[seg + end], around * a / (2 * math.pi)))
                quad = [corner(a0, 0), corner(a1, 0), corner(a1, 1), corner(a0, 1)]
                patch.faces.append(quad if axis == "z" else quad[::-1])
        self.add(patch)

    # ---------------------------------------------------------------- texture
    def paint(self):
        """Puts all patches on the texture, the high ones first. Patches that look alike share a place."""
        img = Image.new("RGBA", (self.size, self.size))
        jobs = {}
        for p in self.patches():
            p.turned = p.name in ("side", "round") and p.h > p.w * 1.0
            w, h = (p.h, p.w) if p.turned else (p.w, p.h)
            pw, ph = min(self.size, max(1, round(w * self.density))), max(1, round(h * self.density))
            jobs.setdefault((p.part, p.name, pw, ph), []).append(p)
        x = y = row = 0
        for (part, name, pw, ph), users in sorted(jobs.items(), key=lambda j: (-j[0][3], -j[0][2], j[0])):
            if x + pw > self.size: x, y, row = 0, y + row, 0
            if y + ph > self.size: raise SystemExit(f"{self.name}: texture full")
            row = max(row, ph)
            p = users[0]
            lookup = p.name in ("side", "round")
            for j in range(ph):
                for i in range(pw):
                    a, b = (i + 0.5) / pw, (j + 0.5) / ph
                    if p.turned: a, b = b, a
                    u, v = a * p.w, b * p.h
                    px = 1 / self.density
                    if lookup:
                        edge = min([abs(v - c) for c in p.creases] + [p.h - v if p.creases and p.creases[0] == 0 else 99] + ([u] if p.name == "side" and p.rims[0] else []) + ([p.w - u] if p.name == "side" and p.rims[1] else []) + [99])
                        normal = self.normal(p, u, v)
                    else:
                        edge = min(self.off(p.outline[k - 1], p.outline[k], (u, v)) for k in range(len(p.outline)))
                        normal = p.normals
                    c = p.paint(Side(u, v, p.w, p.h, p.name, p.part, px, edge, normal))
                    img.putpixel((x + i, y + j), tuple(int(k) for k in c[:3]) + (255,))
            for q in users: q.at = (x, y, pw, ph)
            x += pw
        self.image, self.used = img, y + row
        return self

    @staticmethod
    def off(a, b, p):
        dx, dy = b[0] - a[0], b[1] - a[1]; l = dx * dx + dy * dy
        t = 0 if l == 0 else max(0, min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / l))
        return math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy)

    @staticmethod
    def normal(p, u, v):
        if not hasattr(p, "index"):
            p.index = [(min(c[2][0] for c in f), max(c[2][0] for c in f), min(c[2][1] for c in f), max(c[2][1] for c in f), sum(c[1] for c in f) / 4) for f in p.faces]
        for u0, u1, v0, v1, n in p.index:
            if u0 - 1e-6 <= u <= u1 + 1e-6 and v0 - 1e-6 <= v <= v1 + 1e-6: return n / max(1e-9, np.linalg.norm(n))
        return np.array((0, 0, 0))

    def uv(self, p, mm):
        x, y, w, h = p.at
        a, b = min(1, max(0, mm[0] / p.w)), min(1, max(0, mm[1] / p.h))
        if p.turned: a, b = b, a
        inset = 0.06
        return (x + inset + a * (w - 2 * inset), y + inset + b * (h - 2 * inset))

    def places(self):
        """Where on the model each texel lies, in mm; not a number where nothing is."""
        out = np.full((self.size, self.size, 3), np.nan)
        for p in self.patches():
            for f in p.faces:
                at = np.array([self.uv(p, c[2]) for c in f]); pts = np.array([c[0] for c in f])
                for a, b, c in ((0, 1, 2), (0, 2, 3)):
                    d = (at[b][1] - at[c][1]) * (at[a][0] - at[c][0]) + (at[c][0] - at[b][0]) * (at[a][1] - at[c][1])
                    if abs(d) < 1e-9: continue
                    t = at[[a, b, c]]
                    x0, y0 = np.maximum(0, np.floor(t.min(0)).astype(int)); x1, y1 = np.minimum(self.size - 1, np.floor(t.max(0)).astype(int))
                    gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
                    wa = ((at[b][1] - at[c][1]) * (gx - at[c][0]) + (at[c][0] - at[b][0]) * (gy - at[c][1])) / d
                    wb = ((at[c][1] - at[a][1]) * (gx - at[c][0]) + (at[a][0] - at[c][0]) * (gy - at[c][1])) / d
                    wc = 1 - wa - wb
                    inside = (wa > -0.6) & (wb > -0.6) & (wc > -0.6)
                    spot = out[y0:y1 + 1, x0:x1 + 1]
                    spot[inside] = (wa[..., None] * pts[a] + wb[..., None] * pts[b] + wc[..., None] * pts[c])[inside]
        return out

    def grimy(self, name, soot, levels):
        """Saves the texture once more for each level of dirt, from 0 to 1: dust that lies in patches, and soot, thickest around the places (x, y, z, reach) where gas comes out."""
        at = self.places()
        known = ~np.isnan(at[..., 0])
        at = np.where(known[..., None], at, 0)
        dust = 0.6 * smooth(at / 17, 1) + 0.4 * smooth(at / 6, 2)
        fine = smooth(at / 2.2, 3)
        black = np.zeros(dust.shape)
        for x, y, z, reach in soot:
            black = np.maximum(black, np.clip(1.15 - np.linalg.norm(at - (x, y, z), axis=-1) / reach, 0, 1))
        clean = np.asarray(self.image).astype(float)
        for i, level in enumerate(levels, 1):
            lies = np.clip((dust * 1.5 + 0.25 * fine - 1.35 + level) * 1.7, 0, 1) * (0.35 + 0.45 * level)
            burnt = np.clip((black * 1.3 + 0.5 * fine - 0.75 + 0.45 * level) * 1.6, 0, 1) * (black > 0) * (0.45 + 0.45 * level)
            c = clean[..., :3]
            c = c + (np.array((112, 94, 70)) * (0.75 + 0.45 * fine[..., None]) - c) * lies[..., None]
            c = c + (np.array((27, 24, 22)) * (0.8 + 0.5 * fine[..., None]) - c) * burnt[..., None]
            out = np.dstack([np.where(known[..., None], c, clean[..., :3]), clean[..., 3]])
            Image.fromarray(np.clip(out, 0, 255).astype("uint8"), "RGBA").save(f"{ASSETS}/textures/gun/{name}_dirt{i}.png", optimize=True)
        return self

    # ---------------------------------------------------------------- files
    def write(self, texture=True, name=None):
        name = name or self.name
        bones, count = [], 0
        for n in self.order:
            b = self.bones[n]
            r = lambda v, d=3: [round(float(k), d) + 0 for k in v]
            out = {"name": n, "pivot": r((-b["pivot"][0], b["pivot"][1], b["pivot"][2]))}
            if b["parent"]: out["parent"] = b["parent"]
            if b["patches"]:
                lists, polys = ({}, {}, {}), []
                index = lambda k, v: lists[k].setdefault(tuple(v), len(lists[k]))
                for p in b["patches"]:
                    for f in p.faces:
                        polys.append([[index(0, r((-c[0][0], c[0][1], c[0][2]), 2)), index(1, r((-c[1][0], c[1][1], c[1][2]), 2)), index(2, r([k / self.size for k in self.uv(p, c[2])], 5))] for c in f])
                count += len(polys)
                out["poly_mesh"] = {"normalized_uvs": True, "positions": list(lists[0]), "normals": list(lists[1]), "uvs": list(lists[2]), "polys": polys}
            bones.append(out)
        os.makedirs(f"{ASSETS}/geo", exist_ok=True)
        os.makedirs(f"{ASSETS}/textures/gun", exist_ok=True)
        geo = {"format_version": "1.12.0", "minecraft:geometry": [{"description": {"identifier": f"geometry.{name}", "texture_width": self.size, "texture_height": self.size,
               "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 0, 0]}, "bones": bones}]}
        with open(f"{ASSETS}/geo/{name}.geo.json", "w") as out:
            json.dump(geo, out, separators=(",", ":"))
        if texture: self.image.save(f"{ASSETS}/textures/gun/{name}.png", optimize=True)
        print(f"{name}: {count} faces, texture {self.used}/{self.size}")

    def quads(self, pose=None, hidden=()):
        """All faces in the model's space; pose moves and turns bones: {bone: (position, rotation)}."""
        pose = pose or {}
        def place(name):
            m = np.eye(4)
            while name:
                b = self.bones[name]
                p, rot = pose.get(name, ((0, 0, 0), (0, 0, 0)))
                l = np.eye(4); l[:3, :3] = turn(rot)
                piv = np.array(b["pivot"], float)
                l[:3, 3] = piv + np.array(p, float) - l[:3, :3] @ piv
                m = l @ m
                name = b["parent"]
            return m
        for n in self.order:
            if n in hidden: continue
            m = place(n)
            for p in self.bones[n]["patches"]:
                for f in p.faces:
                    yield np.array([m[:3, :3] @ c[0] + m[:3, 3] for c in f]), np.array([m[:3, :3] @ c[1] for c in f]), [self.uv(p, c[2]) for c in f]

def look(models, view, width, height, scale, centre=(0, 0, 0), back=(0, 0, 0, 0), over=2, light=(-0.35, 0.85, 0.4)):
    """Draws faces as Minecraft would: models is a list of (texture image, quads); view a rotation in degrees, scale pixels per mm."""
    W, H, S = width * over, height * over, scale * over
    r = turn((view[0], 0, 0)) @ turn((0, view[1], 0))
    colour = np.zeros((H, W, 4)); colour[:] = back
    depth = np.full((H, W), -1e9)
    l = np.array(light, float); l /= np.linalg.norm(l)
    for image, quads in models:
        tex = np.asarray(image.convert("RGBA")).astype(float)
        th, tw = tex.shape[:2]
        for pts, normals, uv in quads:
            p = (pts - np.array(centre)) @ r.T
            f = 0.55 + 0.5 * np.maximum(0, (normals @ r.T) @ l)
            sx, sy = W / 2 + p[:, 0] * S, H / 2 - p[:, 1] * S
            for a, b, c in ((0, 1, 2), (0, 2, 3)):
                d = (sy[b] - sy[c]) * (sx[a] - sx[c]) + (sx[c] - sx[b]) * (sy[a] - sy[c])
                if d >= -1e-9: continue  # seen from behind, or nothing
                x0, x1 = int(max(0, min(sx[[a, b, c]]))), int(min(W - 1, max(sx[[a, b, c]]) + 1))
                y0, y1 = int(max(0, min(sy[[a, b, c]]))), int(min(H - 1, max(sy[[a, b, c]]) + 1))
                if x1 < x0 or y1 < y0: continue
                gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
                wa = ((sy[b] - sy[c]) * (gx - sx[c]) + (sx[c] - sx[b]) * (gy - sy[c])) / d
                wb = ((sy[c] - sy[a]) * (gx - sx[c]) + (sx[a] - sx[c]) * (gy - sy[c])) / d
                wc = 1 - wa - wb
                z = wa * p[a, 2] + wb * p[b, 2] + wc * p[c, 2]
                inside = (wa >= -1e-6) & (wb >= -1e-6) & (wc >= -1e-6) & (z > depth[y0:y1 + 1, x0:x1 + 1])
                if not inside.any(): continue
                tu = np.clip((wa * uv[a][0] + wb * uv[b][0] + wc * uv[c][0]).astype(int), 0, tw - 1)
                tv = np.clip((wa * uv[a][1] + wb * uv[b][1] + wc * uv[c][1]).astype(int), 0, th - 1)
                t = tex[tv, tu]
                lit = (wa * f[a] + wb * f[b] + wc * f[c])[..., None]
                t = np.dstack([np.clip(t[..., :3] * lit, 0, 255), t[..., 3]])
                depth[y0:y1 + 1, x0:x1 + 1][inside] = z[inside]
                colour[y0:y1 + 1, x0:x1 + 1][inside] = t[inside]
    img = Image.fromarray(colour.astype("uint8"), "RGBA")
    return img.resize((width, height), Image.BOX) if over > 1 else img
