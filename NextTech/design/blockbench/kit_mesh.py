"""Shapes for the parts of machines: boxes with bevelled edges, turned and bent things, blades, with soft shadows.

A Mesh is a list of faces measured in pixels (16 to a block). It is written as a Wavefront file (docs/MACHINE_KIT.md §4), which Shape.java
reads: a corner has a place, a place on its texture, a direction (so round things are lit as round) and a colour (its shadow).
The textures stay pixel art of 16 pixels to a block: only the outlines are smooth.

Needs numpy, for the shadows.
"""
import math

import numpy as np

SIDES = {"north": (2, -1), "south": (2, 1), "west": (0, -1), "east": (0, 1), "down": (1, -1), "up": (1, 1)}
BEVEL = 0.35
# the rows of kit_edges.png: the worn edges of each material
EDGES = {"steel": 0, "dark": 1, "pale": 2, "engine": 3, "red": 4, "copper": 5, "brass": 6, "rubber": 7}
LARGEST = 8.0   # a face is cut into pieces no longer than this, so that shadows have corners to fall on


def norm(v):
    v = np.asarray(v, float)
    n = np.linalg.norm(v)
    return v / n if n > 1e-9 else np.array([0.0, 1.0, 0.0])


class Mesh:
    def __init__(self):
        self.faces = []  # (group, texture, 3 or 4 places, their places on the texture in pixels, their directions)
        self.group = "part"

    def add(self, texture, places, uvs, ways):
        """A face; its corners are put in the order in which it is seen from where its directions point."""
        places, ways = [np.asarray(p, float) for p in places], [norm(w) for w in ways]
        way = np.cross(places[1] - places[0], places[2] - places[0])
        if len(places) == 4:
            way = way + np.cross(places[2] - places[0], places[3] - places[0])
        if np.linalg.norm(way) < 1e-9:
            return
        if np.dot(way, sum(ways)) < 0:
            places, uvs, ways = places[::-1], list(uvs)[::-1], ways[::-1]
        self.faces.append((self.group, texture, places, [tuple(uv) for uv in uvs], ways))

    def flat(self, texture, places, uvs, way=None):
        if way is None:
            way = np.cross(np.subtract(places[1], places[0]), np.subtract(places[2], places[0]))
        self.add(texture, places, uvs, [way] * len(places))

    def join(self, other):
        self.faces += other.faces
        return self

    def moved(self, by):
        out = Mesh()
        out.faces = [(g, t, [p + np.asarray(by, float) for p in ps], uv, ws) for g, t, ps, uv, ws in self.faces]
        return out

    def turned(self, axis, degrees, about):
        """Turned about an axis (0, 1 or 2) through a place."""
        a, b = [i for i in range(3) if i != axis]
        c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
        m = np.eye(3)
        m[a, a], m[a, b], m[b, a], m[b, b] = c, -s, s, c
        about, out = np.asarray(about, float), Mesh()
        out.faces = [(g, t, [m @ (p - about) + about for p in ps], uv, [m @ w for w in ws]) for g, t, ps, uv, ws in self.faces]
        return out

    # ---- shapes ----

    def panel(self, texture, side, at, a1, b1, a2, b2, uv=None):
        """A flat piece on a plane; a and b are the plane's axes in the order x, y, z. uv: x1, y1, x2, y2 of the texture as seen; None: cut from it."""
        axis, sign = SIDES[side]
        others = [i for i in range(3) if i != axis]
        na, nb = max(1, math.ceil((a2 - a1) / LARGEST - 1e-6)), max(1, math.ceil((b2 - b1) / LARGEST - 1e-6))
        across, up = (0, 1) if axis == 2 else (1, 0) if axis == 0 else (0, 1)  # which of a, b runs along the texture's x
        flip = side in ("north", "east")  # seen from there, the axis runs to the left
        span, start = [a2 - a1, b2 - b1], [a1, b1]

        def tex(a, b):
            d = [a - a1, b - b1]
            x, y = d[across], d[up]
            x = span[across] - x if flip else x
            y = y if side == "up" else span[up] - y
            if uv:
                return uv[0] + x / span[across] * (uv[2] - uv[0]), uv[1] + y / span[up] * (uv[3] - uv[1])
            return x, y

        way = [0, 0, 0]
        way[axis] = sign
        for i in range(na):
            for j in range(nb):
                corners = [(a1 + span[0] * u / na, b1 + span[1] * v / nb) for u, v in ((i, j), (i + 1, j), (i + 1, j + 1), (i, j + 1))]
                places = []
                for a, b in corners:
                    p = [0, 0, 0]
                    p[axis], p[others[0]], p[others[1]] = at, a, b
                    places.append(p)
                self.flat(texture, places, inside([tex(a, b) for a, b in corners]), way)

    def box(self, frm, to, texture, bevel=BEVEL, faces=None, skip=(), edge=None):
        """A box with bevelled edges. faces: side -> texture or (texture, uv); edge: the texture of the bevels, by default the lighter one of the box."""
        frm, to, faces = np.asarray(frm, float), np.asarray(to, float), faces or {}
        bevel = min(bevel, *((to - frm) / 2.5))
        edge = edge or texture + "_edge"
        ends = {axis: {sign: next(s for s, v in SIDES.items() if v == (axis, sign)) for sign in (-1, 1)} for axis in range(3)}
        low = [frm[i] + (0 if ends[i][-1] in skip else bevel) for i in range(3)]  # an end that is left out runs on into something else
        high = [to[i] - (0 if ends[i][1] in skip else bevel) for i in range(3)]
        for side, (axis, sign) in SIDES.items():
            if side in skip:
                continue
            spec = faces.get(side, texture)
            tex, uv = spec if isinstance(spec, tuple) else (spec, None)
            o = [i for i in range(3) if i != axis]
            self.panel(tex, side, to[axis] if sign > 0 else frm[axis], low[o[0]], low[o[1]], high[o[0]], high[o[1]], uv)
        if bevel < 0.05:
            return self
        for axis in range(3):  # the twelve edges
            a, b = [i for i in range(3) if i != axis]
            for sa in (-1, 1):
                for sb in (-1, 1):
                    if ends[a][sa] in skip or ends[b][sb] in skip:
                        continue
                    ps = []
                    for along, first in ((0, True), (1, True), (1, False), (0, False)):
                        p = np.zeros(3)
                        p[axis] = high[axis] if along else low[axis]
                        p[a] = (to[a] if sa > 0 else frm[a]) - (0 if first else sa * bevel)
                        p[b] = (to[b] if sb > 0 else frm[b]) - (sb * bevel if first else 0)
                        ps.append(p)
                    way = np.zeros(3)
                    way[a], way[b] = sa, sb
                    long = min(16, to[axis] - frm[axis] - 2 * bevel)
                    self.flat(edge, ps, [(0, 0), (long, 0), (long, 1), (0, 1)], way)
        for sx in (-1, 1):  # the eight corners
            for sy in (-1, 1):
                for sz in (-1, 1):
                    s = (sx, sy, sz)
                    if any(ends[i][s[i]] in skip for i in range(3)):
                        continue
                    tip = np.array([to[i] if s[i] > 0 else frm[i] for i in range(3)])
                    ps = [tip - np.array([0 if i == k else s[i] * bevel for i in range(3)]) for k in range(3)]
                    self.flat(edge, ps, [(0, 0), (1, 0), (0, 1)], s)
        return self

    def lathe(self, axis, centre, profile, sides=16, sharp=40, turn=0.5):
        """Turned about an axis. profile: (along, radius, texture of the piece from here to the next); centre: the two other coordinates.
        Pieces that meet at less than `sharp` degrees run smoothly into each other."""
        o = [i for i in range(3) if i != axis]
        slopes = [math.atan2(r1 - r2, x2 - x1) for (x1, r1, _), (x2, r2, _) in zip(profile, profile[1:])]  # of the direction outward

        def bend(i, j):
            return slopes[i] if j < 0 or j >= len(slopes) or abs(slopes[i] - slopes[j]) > math.radians(sharp) else (slopes[i] + slopes[j]) / 2

        def place(x, r, angle):
            p = np.zeros(3)
            p[axis], p[o[0]], p[o[1]] = x, centre[0] + r * math.cos(angle), centre[1] + r * math.sin(angle)
            return p

        def way(slope, angle):
            w = np.zeros(3)
            w[axis], w[o[0]], w[o[1]] = math.sin(slope), math.cos(slope) * math.cos(angle), math.cos(slope) * math.sin(angle)
            return w
        for i, ((x1, r1, tex), (x2, r2, _)) in enumerate(zip(profile, profile[1:])):
            if tex is None or math.hypot(x2 - x1, r2 - r1) < 1e-6:
                continue
            low, high = min(slopes[i], slopes[i]), slopes[i]
            before, after = bend(i, i - 1), bend(i, i + 1)
            disc = abs(abs(high) - math.pi / 2) < 0.2  # an end: its texture lies flat on it
            pieces = 1 if disc else max(1, math.ceil(abs(x2 - x1) / 8))
            for k in range(pieces):
                t1, t2 = k / pieces, (k + 1) / pieces
                xa, xb, ra, rb = x1 + (x2 - x1) * t1, x1 + (x2 - x1) * t2, r1 + (r2 - r1) * t1, r1 + (r2 - r1) * t2
                sa, sb = before if k == 0 else slopes[i], after if k == pieces - 1 else slopes[i]
                step = 2 * math.pi / sides
                if disc and min(ra, rb) < 1e-6 and sides % 2 == 0:  # to its middle: two sides in one face
                    r, x, w = max(ra, rb), xa if ra > rb else xb, way(sa, 0) * abs(np.eye(3)[axis])
                    s = min(1, 7.9 / r)
                    for n in range(0, sides, 2):
                        q = [(n + d + turn) * step for d in range(3)]
                        self.add(tex, [place(x, 0, 0)] + [place(x, r, a) for a in q], [(8, 8)] + [(8 + r * s * math.cos(a), 8 + r * s * math.sin(a)) for a in q], [w] * 4)
                    continue
                for n in range(sides):
                    a, b = (n + turn) * step, (n + 1 + turn) * step
                    ps = [place(xa, ra, a), place(xb, rb, a), place(xb, rb, b), place(xa, ra, b)]
                    ws = [way(sa, a), way(sb, a), way(sb, b), way(sa, b)]
                    if disc:
                        big = max(r1, r2, 1e-6)
                        s = min(1, 7.9 / big)
                        uv = [(8 + r * s * math.cos(q), 8 + r * s * math.sin(q)) for r, q in ((ra, a), (rb, a), (rb, b), (ra, b))]
                    else:
                        wide = max(ra, rb) * step
                        v = n * wide
                        uv = inside([(xa - x1, v), (xb - x1, v), (xb - x1, v + wide), (xa - x1, v + wide)])
                    if ra < 1e-6:
                        ps, ws, uv = ps[1:], ws[1:], uv[1:]
                    elif rb < 1e-6:
                        ps, ws, uv = [ps[0], ps[1], ps[3]], [ws[0], ws[1], ws[3]], [uv[0], uv[1], uv[3]]
                    self.add(tex, ps, uv, ws)
        return self

    def rod(self, axis, a, b, centre, r, texture, sides=12, bevel=0.3, ends=None):
        """A cylinder with bevelled ends."""
        e = texture + "_edge"
        bevel = min(bevel, r / 2, (b - a) / 3)
        return self.lathe(axis, centre, [(a, 0, ends or texture), (a, r - bevel, e), (a + bevel, r, texture), (b - bevel, r, e), (b, r - bevel, ends or texture), (b, 0, None)], sides)

    def bolt(self, axis, sign, at, centre, r=0.55, high=0.45, texture="pale"):
        """A hexagonal head on a plane."""
        a, b = (at, at + high) if sign > 0 else (at - high, at)
        e = texture + "_edge"
        p = [(a, r, texture), (b, r, e), (b, 0, None)] if sign > 0 else [(a, 0, e), (a, r, texture), (b, r, None)]
        return self.lathe(axis, centre, p, 6, sharp=5)

    def pipe(self, points, r, texture, sides=8, smooth=3, ends=True):
        """A round pipe through some places, its bends rounded; r: one radius or one for each place."""
        pts = [np.asarray(p, float) for p in points]
        radii = list(r) if isinstance(r, (list, tuple)) else [r] * len(pts)
        path, rs = [pts[0]], [radii[0]]
        for i in range(1, len(pts) - 1):  # each corner becomes an arc
            a, b, c = pts[i - 1], pts[i], pts[i + 1]
            cut = min(np.linalg.norm(b - a) / 2, np.linalg.norm(c - b) / 2, radii[i] * 2.4)
            p, q = b + norm(a - b) * cut, b + norm(c - b) * cut
            for k in range(smooth + 1):
                t = k / smooth
                path.append((1 - t) ** 2 * p + 2 * t * (1 - t) * b + t * t * q)
                rs.append(radii[i])
        path.append(pts[-1])
        rs.append(radii[-1])
        ways = [norm(path[min(i + 1, len(path) - 1)] - path[max(i - 1, 0)]) for i in range(len(path))]
        side = norm(np.cross(ways[0], [0.31, 0.9, 0.17]))
        rings, along = [], [0.0]
        for i, (p, w) in enumerate(zip(path, ways)):
            side = norm(side - w * np.dot(side, w))  # carried along without twisting
            up = np.cross(w, side)
            rings.append([(p + rs[i] * (math.cos(t) * side + math.sin(t) * up), math.cos(t) * side + math.sin(t) * up) for t in (2 * math.pi * n / sides for n in range(sides + 1))])
            if i:
                along.append(along[-1] + float(np.linalg.norm(p - path[i - 1])))
        for i in range(len(path) - 1):
            pieces = max(1, math.ceil((along[i + 1] - along[i]) / 8))
            for k in range(pieces):
                t1, t2 = k / pieces, (k + 1) / pieces
                for n in range(sides):
                    wide = 2 * math.pi * max(rs) / sides
                    q = [rings[i][n], rings[i + 1][n], rings[i + 1][n + 1], rings[i][n + 1]]
                    mix = [(q[0], q[1], t1), (q[0], q[1], t2), (q[3], q[2], t2), (q[3], q[2], t1)]
                    x1, x2 = along[i] + (along[i + 1] - along[i]) * t1, along[i] + (along[i + 1] - along[i]) * t2
                    self.add(texture, [a[0] * (1 - t) + b[0] * t for a, b, t in mix], inside([(x1, n * wide), (x2, n * wide), (x2, (n + 1) * wide), (x1, (n + 1) * wide)]),
                             [a[1] * (1 - t) + b[1] * t for a, b, t in mix])
        if ends:
            for ring, w in ((rings[0], -ways[0]), (rings[-1], ways[-1])):
                middle = sum(p for p, _ in ring[:-1]) / sides
                for n in range(sides):
                    self.flat(texture, [middle, ring[n][0], ring[n + 1][0]], [(2, 2), (3, 2), (2, 3)], w)
        return self

    def bar(self, x1, x2, outline, texture, sharp=40, ends=None):
        """An outline of places (y, z), in order around it, drawn out along x; its gentle corners are rounded."""
        n = len(outline)
        ways = []
        middle = np.mean(np.asarray(outline, float), axis=0)
        for i in range(n):
            (y1, z1), (y2, z2) = outline[i], outline[(i + 1) % n]
            w = norm([0, z2 - z1, y1 - y2])
            ways.append(w if np.dot(w[1:], np.array([(y1 + y2) / 2, (z1 + z2) / 2]) - middle) > 0 else -w)

        def soft(i, j):
            return norm(ways[i] + ways[j]) if np.dot(ways[i], ways[j]) > math.cos(math.radians(sharp)) else ways[i]
        pieces = max(1, math.ceil((x2 - x1) / LARGEST))
        run = 0.0
        for i in range(n):
            (y1, z1), (y2, z2) = outline[i], outline[(i + 1) % n]
            a, b = soft(i, i - 1), soft(i, (i + 1) % n)
            wide = math.hypot(y2 - y1, z2 - z1)
            for k in range(pieces):
                xa, xb = x1 + (x2 - x1) * k / pieces, x1 + (x2 - x1) * (k + 1) / pieces
                self.add(texture, [(xa, y1, z1), (xb, y1, z1), (xb, y2, z2), (xa, y2, z2)], inside([(xa - x1, run), (xb - x1, run), (xb - x1, run + wide), (xa - x1, run + wide)]), [a, a, b, b])
            run += wide
        for x, s in ((x1, -1), (x2, 1)):
            for i in range(n):
                (y1, z1), (y2, z2) = outline[i], outline[(i + 1) % n]
                uv = [((q[1] - middle[1]) * 0.9 + 8, 8 - (q[0] - middle[0]) * 0.9) for q in (middle, outline[i], outline[(i + 1) % n])]
                self.flat(ends or texture, [(x, *middle), (x, y1, z1), (x, y2, z2)], [tuple(np.clip(q, 0, 16)) for q in uv], [s, 0, 0])
        return self

    def blade(self, x, centre, r1, r2, wide, tilt1, tilt2, angle, texture, thick=0.3, steps=4):
        """A fan's blade about the x axis: wider and flatter outwards, twisted, rounded at its tip. tilt: degrees against the fan's plane."""
        def ring(t):
            r = r1 + (r2 - r1) * t
            chord = wide * (0.62 + 0.38 * t) * (1 if t < 0.99 else 0.72)
            tilt = math.radians(tilt1 + (tilt2 - tilt1) * t)
            out = []
            for k, (c, h) in enumerate(((-0.5, 0), (-0.15, 1), (0.25, 0.8), (0.5, 0), (0.25, -0.2), (-0.15, -0.2))):  # a thin wing
                c, h = c * chord, h * thick
                px, q = c * math.sin(tilt) + h * math.cos(tilt), c * math.cos(tilt) - h * math.sin(tilt)
                turn = math.radians(angle) + q / max(r, 2)
                out.append(np.array([x + px, centre[0] + r * math.cos(turn), centre[1] + r * math.sin(turn)]))
            return out
        if steps == 1:  # seen from far away: a plain piece with two sides
            a, b = ring(0), ring(0.98)
            way = np.cross(b[0] - a[0], a[3] - a[0])
            for w in (way, -way):
                self.flat(texture, [a[0], b[0], b[3], a[3]], [(0, 0), (6, 0), (6, 4), (0, 4)], w)
            return self
        rings = [ring(t) for t in [i / steps for i in range(steps)] + [0.94, 1]]
        for i in range(len(rings) - 1):
            a, b = rings[i], rings[i + 1]
            middle = (sum(a) + sum(b)) / 12
            for k in range(6):
                ps = [a[k], b[k], b[(k + 1) % 6], a[(k + 1) % 6]]
                way = np.cross(ps[1] - ps[0], ps[3] - ps[0])
                if np.dot(way, sum(ps) / 4 - middle) < 0:
                    way = -way
                self.flat(texture, ps, inside([(i * 2, k), (i * 2 + 2, k), (i * 2 + 2, k + 1), (i * 2, k + 1)]), way)
        tip = rings[-1]
        for k in range(1, 5):
            self.flat(texture, [tip[0], tip[k], tip[k + 1]], [(0, 0), (1, 0), (1, 1)], sum(tip) / 6 - np.array([x, *centre]))
        return self

    # ---- shadows and the file ----

    def shadows(self, around=(), rays=40, far=9.0, depth=0.62):
        """How open each corner is to the light around it, 1 to 1 - depth."""
        solid = [f for m in (self, *around) for f in m.faces]
        tris = np.array([[f[2][0], f[2][i], f[2][i + 1]] for f in solid for i in range(1, len(f[2]) - 1)])
        a, e1, e2 = tris[:, 0], tris[:, 1] - tris[:, 0], tris[:, 2] - tris[:, 0]
        golden = math.pi * (3 - math.sqrt(5))
        base = np.array([[math.sqrt((i + 0.5) / rays) * math.cos(i * golden), math.sqrt((i + 0.5) / rays) * math.sin(i * golden), math.sqrt(1 - (i + 0.5) / rays)] for i in range(rays)])
        keys, order = {}, []
        for _, _, ps, _, ws in self.faces:
            middle = sum(ps) / len(ps)
            for p, w in zip(ps, ws):
                q = p + (middle - p) * 0.06 + w * 0.05  # a little inwards: a corner that touches something is not all dark
                key = (*np.round(q, 2), *np.round(w, 2))
                order.append(keys.setdefault(key, len(keys)))
        places = np.array([k[:3] for k in keys])
        ways = np.array([norm(k[3:]) for k in keys])
        open_ = np.zeros(len(places))
        for i, (p, w) in enumerate(zip(places, ways)):
            t = norm(np.cross(w, [0, 1, 0] if abs(w[1]) < 0.9 else [1, 0, 0]))
            d = base @ np.array([t, np.cross(w, t), w])
            near = np.linalg.norm(tris.mean(axis=1) - p, axis=1) < far + 6
            A, E1, E2 = a[near], e1[near], e2[near]
            h = np.cross(d[:, None], E2[None])
            det = np.einsum("tj,rtj->rt", E1, h)
            with np.errstate(divide="ignore", invalid="ignore"):
                f = 1 / det
                s = p - A
                u = f * np.einsum("tj,rtj->rt", s, h)
                q = np.cross(s, E1)
                v = f * (d @ q.T)
                dist = f * np.einsum("tj,tj->t", E2, q)
                hit = (np.abs(det) > 1e-9) & (u >= 0) & (v >= 0) & (u + v <= 1) & (dist > 1e-3) & (dist < far)
            dist = np.where(hit, dist, far)
            open_[i] = np.mean((dist.min(axis=1) if len(A) else np.full(rays, far)) / far)
        light = 1 - depth * (1 - np.clip(open_ * 1.12, 0, 1)) ** 1.1
        self.light = [round(float(light[i]), 2) for i in order]
        return self

    def write(self, path, textures, comment):
        """Writes the file. textures: a short name -> the texture's id, with #glow for what is bright in the dark."""
        places, uvs, ways, lines = {}, {}, {}, []
        light = iter(getattr(self, "light", []) or [1.0] * sum(len(f[2]) for f in self.faces))
        shaded = [(g, t, ps, uv, ws, [next(light) for _ in ps]) for g, t, ps, uv, ws in self.faces]
        now = (None, None)
        for group, tex, ps, uv, ws, ls in sorted(shaded, key=lambda f: (f[0], f[1])):
            if group != now[0]:
                lines.append(f"g {group}")
            if tex != now[1] or group != now[0]:
                lines.append(f"usemtl {textures[tex]}")
            now = (group, tex)
            glows = textures[tex].endswith("#glow")
            corners = []
            for p, t, w, l in zip(ps, uv, ws, ls):
                l = 1.0 if glows else l
                a = places.setdefault((*(num(v / 16) for v in p), *(num(l, 2),) * 3), len(places) + 1)
                if tex.endswith("_edge"):  # one row of the picture of all edges
                    t = abs((t[0] + t[1]) % 32 - 16), EDGES[tex[:-5]] + 0.5
                b = uvs.setdefault((num(min(16, max(0, t[0])) / 16), num(1 - min(16, max(0, t[1])) / 16)), len(uvs) + 1)
                c = ways.setdefault(tuple(num(v, 3) for v in w), len(ways) + 1)
                corners.append(f"{a}/{b}/{c}")
            lines.append("f " + " ".join(corners))
        head = [f"# {comment}"] + ["v " + " ".join(v) for v in places] + ["vt " + " ".join(v) for v in uvs] + ["vn " + " ".join(v) for v in ways]
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("\n".join(head + lines) + "\n")


def num(v, digits=5):
    text = f"{round(float(v), digits):.{digits}f}".rstrip("0").rstrip(".")
    return "0" if text in ("-0", "") else text


def inside(uv):
    """Moves places on a texture by whole textures until they lie in it; what is still outside is cut off."""
    out = []
    for axis in (0, 1):
        vs = [p[axis] for p in uv]
        low = min(vs)
        base = math.floor(low / 16) * 16
        if max(vs) - base > 16.001:  # it would cross the edge
            base = low
        out.append([min(16.0, v - base) for v in vs])
    return list(zip(*out))
