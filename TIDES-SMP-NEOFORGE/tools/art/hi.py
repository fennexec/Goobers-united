"""32x32 pixel-art library for Tides textures.

Shapes are pixel sets (masks). `shade` lights a mask from the top left in five tones, the way vanilla
items are shaded; `outline` adds a soft rim in a darker shade of whatever it touches. Everything else is
hand-placed detail on top.
"""
import math
from PIL import Image

N = 32


def rgb(c):
    if isinstance(c, tuple):
        return c
    c = c.lstrip('#')
    return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4))


def mix(a, b, t):
    a, b = rgb(a), rgb(b)
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def dark(c, k):
    return tuple(int(v * k) for v in rgb(c))


# Five tones each, light to dark.
R = {
    'gold': ['#fff3a8', '#f6cc45', '#d39c22', '#986c16', '#5c3e0c'],
    'steel': ['#f6f8fa', '#c8ced6', '#929aa8', '#606878', '#383e4c'],
    'iron': ['#d8dce2', '#a6acb6', '#767e8c', '#4e5462', '#2e323e'],
    'blue': ['#d6e8f8', '#9ec2e4', '#6c96c4', '#466c98', '#2a4468'],
    'teal': ['#b8f4e6', '#6cd8c2', '#3aae9c', '#247c72', '#134a46'],
    'jade': ['#c8f8d8', '#7ee0a8', '#44b878', '#2a8452', '#174e32'],
    'purple': ['#ecd6fa', '#c69ae8', '#9a6acc', '#6c449e', '#40266a'],
    'amethyst': ['#e4c8ff', '#b48cf2', '#8058cc', '#543896', '#2e1c62'],
    'red': ['#ffb49a', '#e8644a', '#b83a2a', '#7c2018', '#48100e'],
    'ruby': ['#f06070', '#c82e48', '#921834', '#5e0c24', '#36061a'],
    'green': ['#d4f4a0', '#96d462', '#5ea83c', '#3a782a', '#204a1a'],
    'leaf': ['#c8f08a', '#8fd05a', '#5aa83a', '#3a7a2a', '#235018'],
    'violet': ['#e2c6ff', '#b48ae8', '#8460c8', '#583c98', '#322064'],
    'bone': ['#fbfaf2', '#e2dcc8', '#bcb49a', '#8a826a', '#56503e'],
    'pale': ['#e4fff8', '#a8eedc', '#6ccab6', '#3e9484', '#22584e'],
    'soul': ['#e8ffff', '#9af6f6', '#46d6e0', '#1e98ac', '#0e5466'],
    'wood': ['#d4a46a', '#a87842', '#7c5228', '#563618', '#34200c'],
    'leather': ['#c89060', '#9c6a3c', '#744826', '#4e2e16', '#2e1a0a'],
    'stone': ['#d0d2d8', '#a2a6b0', '#767a86', '#50545e', '#30333c'],
    'glass': ['#ffffff', '#e4f2fa', '#b8d4e4', '#86a8bc', '#587a8e'],
    'ember': ['#fff6c0', '#ffd060', '#ff9a2a', '#d85a14', '#8a2a08'],
    'ash': ['#f2f2ee', '#cfcfca', '#a8a8a2', '#7c7c76', '#52524e'],
    'emerald': ['#d4f8a0', '#9edc6a', '#5fb840', '#3a8a2e', '#1f5a22'],
    'pink': ['#ffd6ec', '#ff9ad0', '#e064a8', '#a83c7c', '#6a2050'],
    'cyan': ['#e0ffff', '#9af0ff', '#4ccbe8', '#2490b0', '#105870'],
    'night': ['#7a7490', '#565070', '#3c3654', '#28243a', '#181524'],
}


def inside_poly(px, py, pts):
    c = False
    j = len(pts) - 1
    for i in range(len(pts)):
        xi, yi = pts[i]
        xj, yj = pts[j]
        if (yi > py) != (yj > py) and px < (xj - xi) * (py - yi) / (yj - yi) + xi:
            c = not c
        j = i
    return c


def M(f):
    """Mask from a predicate on pixel centres."""
    return {(x, y) for y in range(N) for x in range(N) if f(x + 0.5, y + 0.5)}


def disc(cx, cy, r):
    return M(lambda x, y: math.hypot(x - cx, y - cy) <= r)


def ellipse(cx, cy, rx, ry):
    return M(lambda x, y: ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1)


def ring(cx, cy, r0, r1):
    return M(lambda x, y: r0 <= math.hypot(x - cx, y - cy) <= r1)


def rect(x0, y0, x1, y1):
    """Inclusive pixel rectangle."""
    return {(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)}


def poly(pts):
    return M(lambda x, y: inside_poly(x, y, pts))


def thick(x0, y0, x1, y1, w):
    """A stroke of width w between two points."""
    def f(x, y):
        dx, dy = x1 - x0, y1 - y0
        L = dx * dx + dy * dy
        t = max(0, min(1, ((x - x0) * dx + (y - y0) * dy) / L)) if L else 0
        return math.hypot(x - (x0 + t * dx), y - (y0 + t * dy)) <= w / 2
    return M(f)


def taper(x0, y0, x1, y1, w0, w1):
    def f(x, y):
        dx, dy = x1 - x0, y1 - y0
        L = dx * dx + dy * dy
        t = max(0, min(1, ((x - x0) * dx + (y - y0) * dy) / L))
        return math.hypot(x - (x0 + t * dx), y - (y0 + t * dy)) <= (w0 + (w1 - w0) * t) / 2
    return M(f)


def curve(p0, p1, p2, w0, w1, steps=60):
    """A tapered stroke along a quadratic Bezier curve (horns, fangs, claws)."""
    pts = []
    for i in range(steps + 1):
        t = i / steps
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]
        pts.append((x, y, (w0 + (w1 - w0) * t) / 2))
    return M(lambda x, y: any(math.hypot(x - px, y - py) <= r for px, py, r in pts))


def heart_mask(cx, cy, s):
    """A heart about 2.4*s wide; cy is the height of the middle of its lobes."""
    r = s * 0.62
    o = s * 0.56
    return M(lambda x, y: math.hypot(x - (cx - o), y - cy) <= r or math.hypot(x - (cx + o), y - cy) <= r
             or (y >= cy and inside_poly(x, y, [(cx - o - r * 0.98, cy + r * 0.2), (cx + o + r * 0.98, cy + r * 0.2), (cx, cy + s * 1.75)])))


class Art:
    def __init__(self):
        self.p = {}

    def put(self, x, y, c):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < N and 0 <= y < N:
            self.p[(x, y)] = rgb(c)

    def fill(self, mask, c):
        for (x, y) in mask:
            self.put(x, y, c)
        return self

    def px(self, pts, c):
        for (x, y) in pts:
            self.put(x, y, c)

    def line(self, x0, y0, x1, y1, c):
        n = int(max(abs(x1 - x0), abs(y1 - y0))) * 2 + 1
        for i in range(n + 1):
            self.put(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, c)

    def shade(self, mask, ramp, radius=4, light=(-0.55, -0.65, 0.52), lift=0.0):
        """Rounded top-left lighting in the ramp's tones. Small radius = flat with bevelled edges."""
        ramp = R[ramp] if isinstance(ramp, str) else ramp
        ms = set(mask)
        h = {}
        for (x, y) in ms:
            d = radius
            for i in range(-radius, radius + 1):
                for j in range(-radius, radius + 1):
                    if (x + i, y + j) not in ms:
                        d = min(d, math.hypot(i, j) - 0.5)
            h[(x, y)] = max(0, min(radius, d)) / radius
        for (x, y) in ms:
            hx = h.get((x + 1, y), 0) - h.get((x - 1, y), 0)
            hy = h.get((x, y + 1), 0) - h.get((x, y - 1), 0)
            nx, ny, nz = -hx * 1.5, -hy * 1.5, 1.0
            ln = math.sqrt(nx * nx + ny * ny + nz * nz)
            v = (nx * light[0] + ny * light[1] + nz * light[2]) / ln
            v = max(0, min(0.999, (v + 0.12 + lift) / 1.05))
            self.p[(x, y)] = rgb(ramp[len(ramp) - 1 - int(v * len(ramp))])
        return self

    def outline(self, k=0.36, only=None):
        add = {}
        for (x, y), c in self.p.items():
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                q = (x + dx, y + dy)
                if q not in self.p and 0 <= q[0] < N and 0 <= q[1] < N:
                    d = dark(c, k)
                    if q not in add or sum(d) < sum(add[q]):
                        add[q] = d
        self.p.update(add)
        return self

    def glow(self, pts, c, k=0.5):
        """Tint the empty or filled pixels around pts towards c: a soft halo."""
        for (x, y) in pts:
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    q = (x + dx, y + dy)
                    if q in self.p and q not in pts:
                        self.p[q] = mix(self.p[q], c, k)

    def sparkle(self, x, y, c='#ffffff', size=1):
        self.put(x, y, c)
        for s in range(1, size + 1):
            k = 0.75 if s == 1 else 0.45
            for dx, dy in ((s, 0), (-s, 0), (0, s), (0, -s)):
                self.put(x + dx, y + dy, mix(c, (0, 0, 0), 1 - k) if False else dark(c, k))

    def image(self):
        im = Image.new('RGBA', (N, N), (0, 0, 0, 0))
        for (x, y), c in self.p.items():
            im.putpixel((x, y), tuple(c) + (255,))
        return im


def sheet(images, path, cell=128, cols=8, bg=(139, 139, 139)):
    rows = (len(images) + cols - 1) // cols
    s = Image.new('RGBA', (cols * (cell + 8), rows * (cell + 8)), bg + (255,))
    for i, im in enumerate(images):
        b = im.resize((cell, cell), Image.NEAREST)
        s.paste(b, ((i % cols) * (cell + 8) + 4, (i // cols) * (cell + 8) + 4), b)
    s.save(path)


# ---------------------------------------------------------------- reusable objects

def sword(a, blade='steel', guard='gold', grip='leather', tip=(28, 3), hilt=(9, 22), width=4.2, edge=None, gem=None):
    """A diagonal sword like the vanilla ones: tip top right, hilt bottom left."""
    tx, ty = tip
    hx, hy = hilt
    b = taper(hx, hy, tx, ty, width, 1.2)
    a.shade(b, blade, radius=2)
    # a bright ridge along the blade
    a.line(hx + 1, hy - 1, tx - 1, ty + 1, R[blade if isinstance(blade, str) else 'steel'][0])
    if edge:
        for i in range(2, 14, 2):
            t = i / 16
            a.put(hx + (tx - hx) * t + 2, hy + (ty - hy) * t + 1, edge)
    # guard across the blade
    gx, gy = hx - 1, hy + 1
    g = thick(gx - 4, gy - 4, gx + 4, gy + 4, 3)
    a.shade(g, guard, radius=2)
    if gem:
        a.px([(gx, gy), (gx + 1, gy), (gx, gy + 1)], gem)
    # grip and pommel
    gr = thick(gx - 1, gy + 1, gx - 5, gy + 5, 2.6)
    a.shade(gr, grip, radius=1)
    for i in range(0, 4, 2):
        a.put(gx - 2 - i, gy + 2 + i, R[grip][3])
    a.shade(disc(gx - 6.5, gy + 6.5, 2.0), guard, radius=2)


def bottle(a, liquid, glass='glass', cork='wood', level=0.62, wisp=None):
    """A round potion flask."""
    body = disc(16, 21, 9)
    neck = rect(13, 8, 18, 13)
    lip = rect(12, 7, 19, 8)
    shape = body | neck | lip
    a.shade(shape, glass, radius=3, lift=0.3)
    inner = disc(16, 21, 7.5)
    top = 21 + 7.5 - 15 * level
    liq = {(x, y) for (x, y) in inner if y >= top}
    a.shade(liq, liquid, radius=5)
    surf = {(x, y) for (x, y) in liq if (x, y - 1) not in liq}
    a.px(surf, R[liquid][0])
    # glass highlights
    a.px([(10, 17), (10, 18), (11, 16), (10, 19), (11, 15)], '#ffffff')
    a.px([(14, 9), (14, 10), (14, 11)], '#ffffff')
    # bubbles
    a.px([(18, 24), (20, 21), (14, 26)], R[liquid][0])
    # cork
    a.shade(rect(13, 3, 18, 6), cork, radius=2)
    a.px([(14, 4), (16, 5)], R[cork][3])
    if wisp:
        for (x, y) in wisp:
            a.put(x, y, R[liquid][0])


def gem(a, pts, centre, ramp, edges=True):
    """A faceted stone: each facet a triangle from an edge to the centre, lit by its angle."""
    ramp = R[ramp] if isinstance(ramp, str) else ramp
    cx, cy = centre
    n = len(pts)
    for i in range(n):
        p, q = pts[i], pts[(i + 1) % n]
        mx, my = (p[0] + q[0]) / 2 - cx, (p[1] + q[1]) / 2 - cy
        ang = math.atan2(my, mx)
        v = (-math.cos(ang) * 0.6 - math.sin(ang) * 0.8 + 1) / 2   # top left is light
        tone = ramp[min(4, max(0, 4 - int(v * 5)))]
        a.fill(poly([p, q, centre]), tone)
    if edges:
        for i in range(n):
            p = pts[i]
            a.line(p[0], p[1], cx, cy, mix(a.p.get((int(cx), int(cy)), rgb(ramp[1])), (255, 255, 255), 0.25))


def flame(a, cx, base, h, w, ramp='ember', seed=0):
    """A pixel flame: a teardrop with a flickering top, lighter in the middle."""
    def f(x, y):
        t = (base - y) / h
        if t < 0 or t > 1:
            return False
        half = w * (math.sin(math.pi * min(1, t * 1.25 + 0.05)) ** 0.8) * (1 - t * 0.55)
        wob = math.sin(y * 1.3 + seed) * 0.9 * t
        return abs(x - cx - wob) <= half
    outer = M(f)
    ramp = R[ramp] if isinstance(ramp, str) else ramp
    a.fill(outer, ramp[3])
    mid = M(lambda x, y: f(cx + (x - cx) * 1.6, base - (base - y) * 1.25))
    a.fill(mid, ramp[2])
    core = M(lambda x, y: f(cx + (x - cx) * 2.6, base - (base - y) * 1.7))
    a.fill(core, ramp[1])
    hot = M(lambda x, y: f(cx + (x - cx) * 4.5, base - (base - y) * 2.6))
    a.fill(hot, ramp[0])
    return outer


def skull(a, cx=16, cy=14, ramp='bone', eyes='#1a1820', glow=None):
    head = disc(cx, cy, 9) | rect(cx - 6, cy + 4, cx + 5, cy + 10)
    a.shade(head, ramp, radius=4)
    for ex in (cx - 4, cx + 3):
        e = disc(ex + 0.5, cy + 1.5, 2.4)
        a.fill(e, eyes)
        if glow:
            a.px([(ex, cy + 1), (ex + 1, cy + 1)], glow)
    a.fill(poly([(cx - 1, cy + 6), (cx + 1, cy + 6), (cx, cy + 4)]), eyes)
    for x in range(cx - 5, cx + 5, 2):
        a.put(x, cy + 9, eyes)
    a.line(cx - 6, cy + 8, cx + 5, cy + 8, dark(R[ramp][2] if isinstance(ramp, str) else ramp[2], 0.8))
