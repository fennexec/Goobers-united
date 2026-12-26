#!/usr/bin/env python3
"""Sculpts the organs and bones that are seen in a carcass: writes assets/malady/organs/*.json.  Run in the malady folder: python3 tools/organs.py [picture.png]
Each is a grid of small cubes. x goes to the body's left, y towards the head, z towards the belly (for brain and skull: to the face). All from -1 to 1 here."""
import json, os, sys
import numpy as np

OUT = "src/main/resources/assets/malady/organs"
SIGNS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789+-*/=<>[]{}()!?%&$#@"
MODELS = {}

class Clay:
    """Shapes are put on each other; the later colour wins. Air is -1."""
    def __init__(self, nx, ny, nz, seed):
        ax = lambda n: (np.arange(n) + .5) / n * 2 - 1
        self.x, self.y, self.z = np.meshgrid(ax(nx), ax(ny), ax(nz), indexing="ij")
        self.what = np.full((nx, ny, nz), -1)
        self.colours = []
        self.noise = np.random.default_rng(seed)

    def put(self, where, colour):
        if colour not in self.colours:
            self.colours.append(colour)
        self.what[where] = self.colours.index(colour)

    def cut(self, where):
        self.what[where] = -1

    def paint(self, where, colour):
        self.put(where & (self.what >= 0), colour)

    def ball(self, x, y, z, rx, ry=None, rz=None):
        ry, rz = ry or rx, rz or rx
        return ((self.x - x) / rx) ** 2 + ((self.y - y) / ry) ** 2 + ((self.z - z) / rz) ** 2

    def tube(self, points, radius, stretch=(1, 1, 1)):
        """Distance to a line through points as part of the radius, and how far along it is; radius: one, or one for each point."""
        points = np.array(points, float)
        radius = np.broadcast_to(np.array(radius, float), (len(points),))
        best, along = np.full(self.x.shape, 9.), np.zeros(self.x.shape)
        s = np.array(stretch)
        for i in range(len(points) - 1):
            a, d = points[i], points[i + 1] - points[i]
            dd = max(1e-9, float(((d * s) ** 2).sum()))
            t = np.clip(sum((p - a[k]) * d[k] * s[k] ** 2 for k, p in enumerate((self.x, self.y, self.z))) / dd, 0, 1)
            far = np.sqrt(sum(((p - a[k] - t * d[k]) * s[k]) ** 2 for k, p in enumerate((self.x, self.y, self.z)))) / (radius[i] + t * (radius[i + 1] - radius[i]))
            nearer = far < best
            best, along = np.where(nearer, far, best), np.where(nearer, i + t, along)
        return best, along

    def surface(self):
        solid = np.pad(self.what >= 0, 1)
        inner = solid.copy()
        for axis in range(3):
            for d in (1, -1):
                inner &= np.roll(solid, d, axis)
        return (solid & ~inner)[1:-1, 1:-1, 1:-1]

    def save(self, name, rough=.05, depth=.55):
        """Darker in hollows, and a bit uneven, in a few steps so that there are not too many colours."""
        solid = np.pad((self.what >= 0).astype(float), 3)
        near = np.zeros(solid.shape)
        for a in range(-2, 3):
            for b in range(-2, 3):
                for c in range(-2, 3):
                    near += np.roll(solid, (a, b, c), (0, 1, 2))
        near = near[3:-3, 3:-3, 3:-3] / 125
        shade = 1.1 - depth * np.clip(near - .42, -.2, .6) + self.noise.normal(0, rough, near.shape)
        shade = np.clip(np.round(shade * 14) / 14, .5, 1.15)
        palette, rows = {}, []
        nx, ny, nz = self.what.shape
        keep = self.surface()
        for y in range(ny):
            layer = []
            for z in range(nz):
                row = ""
                for x in range(nx):
                    if self.what[x, y, z] < 0:
                        row += "."
                    elif not keep[x, y, z]: # inside, never seen
                        row += "_"
                    else:
                        c = self.colours[self.what[x, y, z]]
                        rgb = "#" + "".join("%02x" % int(min(255, int(c[i:i + 2], 16) * shade[x, y, z])) for i in (1, 3, 5))
                        if rgb not in palette:
                            if len(palette) < len(SIGNS):
                                palette[rgb] = SIGNS[len(palette)]
                            else:
                                v = lambda s: np.array([int(s[i:i + 2], 16) for i in (1, 3, 5)])
                                rgb = min(palette, key=lambda p: abs(v(p) - v(rgb)).sum())
                        row += palette[rgb]
                layer.append(row)
            rows.append(layer)
        os.makedirs(OUT, exist_ok=True)
        with open(f"{OUT}/{name}.json", "w") as f:
            f.write('{\n\t"size": [%d, %d, %d],\n\t"palette": %s,\n\t"layers": [\n' % (nx, ny, nz, json.dumps({s: c for c, s in palette.items()})))
            f.write(",\n".join("\t\t" + json.dumps(layer) for layer in rows) + "\n\t]\n}\n")
        MODELS[name] = ({s: c for c, s in palette.items()}, rows)

def brain():
    c = Clay(36, 26, 40, 1)
    x, y, z = c.x, c.y, c.z
    half = np.minimum(c.ball(-.47, .2, .06, .53, .8, .94), c.ball(.47, .2, .06, .53, .8, .94))
    big = (half < 1) & (y > -.45)
    a = np.abs(x)
    c.put(big, "#eab0a6")
    # furrows wind over it: lines at the same distance from each other, bent by slow waves
    bent = z * 1.15 + .3 * np.sin(4.6 * y + 1.2) + .26 * np.sin(5.2 * a + 2.2 * y) + .12 * np.sin(9 * y - 4 * a)
    furrow = np.abs((bent * 3.1) % 1 - .5) < .27
    bridge = np.sin(8.5 * y + 5 * a + 3 * np.floor(bent * 3.1)) > .93
    c.cut(big & furrow & ~bridge & (half > .87))
    c.paint(big & furrow & ~bridge, "#93484c")
    c.cut((a < .06) & (y > -.05) & big)
    c.paint((a < .12) & (y > -.05) & (half < .9), "#93484c")
    small = np.minimum(c.ball(-.36, -.52, -.62, .44, .38, .35), c.ball(.36, -.52, -.62, .44, .38, .35)) < 1
    c.put(small, "#d08f84")
    c.paint(small & (np.arange(26)[None, :, None] % 3 == 0), "#8c4a48")
    c.put(c.tube([(0, -.2, -.15), (0, -.6, -.25), (0, -1.1, -.42)], [.26, .22, .15])[0] < 1, "#ecd2b4")
    c.save("brain", .02, .5)

def lung():
    """The left one; the right one is its mirror."""
    c = Clay(16, 26, 16, 2)
    x, y, z = c.x, c.y, c.z
    wide = np.sqrt(np.clip(1 - ((y + .35) / 1.36) ** 2, 0, 1)) # a dome, hollow below
    body = (((x + .75) / (1.7 * wide + .01)) ** 2 + (z / (.98 * wide + .01)) ** 2 < 1) & (x > -.78) & (y > -.98 + .42 * np.exp(-((x + .3) ** 2 + z ** 2) * 2.5))
    body &= ~(c.ball(-.95, -.35, .55, .5, .55, .55) < 1) # room for the heart
    c.put(body, "#e58f8b")
    spots = np.sin(8 * x + 5 * np.sin(4 * z)) * np.sin(7 * y + 3 * x) * np.cos(8 * z - 2 * y)
    c.paint(spots > .5, "#f2aca4")
    c.paint(spots < -.5, "#cd7072")
    for cleft in (y - .1 + .62 * z - .1 * x, y + .5 - .25 * z): # between the lobes
        line = np.abs(cleft) < .065
        c.paint(line, "#8e3c44")
        c.cut(line & c.surface())
    pipe, along = c.tube([(-1, .5, -.1), (-.8, .22, -.1), (-.45, .08, -.05)], .17)
    c.put(pipe < 1, "#e9dcc0")
    c.paint((pipe < 1) & (np.floor(along * 6).astype(int) % 2 == 0), "#c9b48f")
    c.put(c.tube([(-1, .1, .1), (-.65, -.05, .05)], .12)[0] < 1, "#5a6fae")
    c.put(c.tube([(-1, -.12, -.08), (-.65, -.22, -.05)], .12)[0] < 1, "#c4343a")
    c.save("lung")

def heart():
    c = Clay(20, 24, 18, 3)
    x, y, z = c.x, c.y, c.z
    red = "#a3242a"
    c.put(c.tube([(-.12, .1, 0), (.12, -.35, .14), (.34, -.82, .26)], [.72, .58, .2], (1, 1, .95))[0] < 1, red)
    c.put(c.ball(-.58, .3, .02, .36, .34, .5) < 1, "#8b2030")
    c.put(c.ball(.5, .34, -.12, .36, .3, .46) < 1, "#8f1f2c")
    groove, _ = c.tube([(.08, .34, .75), (.2, -.2, .72), (.4, -.8, .5)], .17)
    skin = c.surface()
    c.paint(skin & (groove < 1.25), "#dcae58")
    c.paint(skin & (groove < .5), "#e0322e")
    for way in ([(.18, -.1, .75), (-.2, -.3, .7), (-.4, -.5, .4)], [(.25, -.25, .7), (.6, -.4, .4), (.65, -.5, .1)], [(-.6, .05, .55), (-.1, .16, .8), (.45, .1, .6)]):
        c.paint(skin & (c.tube(way, .1)[0] < 1), "#d8493c")
    c.put(c.tube([(.02, .3, .05), (-.05, .72, .1), (.16, .88, -.05), (.4, .72, -.3), (.42, .4, -.55)], .2)[0] < 1, "#d23a34")
    for px in (-.02, .18, .36):
        c.put(c.tube([(px, .8, -.02), (px, 1.1, -.02)], .09)[0] < 1, "#dd4a3e")
    c.put(c.tube([(.12, .2, .45), (.2, .52, .38), (.5, .6, .1), (.85, .62, -.05)], .17)[0] < 1, "#4a66ac")
    c.put(c.tube([(-.52, .3, -.05), (-.5, 1.1, -.05)], .17)[0] < 1, "#3f5796")
    c.save("heart", .04)

def liver():
    c = Clay(26, 16, 18, 4)
    x, y, z = c.x, c.y, c.z
    high = .92 - .34 * (x + 1) # thick at the right, thin at the left
    top = .95 - .3 * (x + .3) ** 2 - .6 * z ** 2 - .5 * np.clip(np.abs(x) - .7, 0, 1)
    body = (y < top) & (y > top - 2 * high - .1) & ((np.abs(x) ** 2.6 + np.abs(z) ** 2.6) < .96) & (y > -.95 + .5 * (z + 1) * .4)
    c.put(body, "#7c2a22")
    c.paint(np.sin(9 * x + 3 * z) * np.sin(8 * z + 2 * y) > .55, "#8f352a")
    cleft = np.abs(x - .22 - .12 * z) < .055
    c.paint(cleft, "#4e1512")
    c.cut(cleft & c.surface() & (z > -.3))
    c.put(c.tube([(-.32, -.35, .35), (-.36, -.62, .68), (-.38, -.72, .92)], [.1, .17, .2], (1, .9, 1))[0] < 1, "#5f8a3a")
    c.put(c.tube([(-.32, -.35, .35), (-.05, -.6, .05), (0, -1, -.05)], .08)[0] < 1, "#7fa048")
    c.put(c.tube([(.05, -.3, -.1), (.12, -1, -.2)], .1)[0] < 1, "#4a5f9c")
    c.save("liver", .035)

def stomach():
    c = Clay(20, 20, 16, 5)
    way, along = c.tube([(-.1, 1.1, -.25), (.02, .62, -.2), (.42, .3, -.05), (.38, -.25, .05), (0, -.55, .1), (-.5, -.4, .1), (-.95, -.12, 0)], [.13, .16, .52, .5, .4, .26, .15], (1, 1, .85))
    c.put(way < 1, "#dd9b86")
    ridges = np.sin(9 * c.x + 4 * np.sin(3 * c.y)) + np.cos(7 * c.z + 3 * c.y)
    c.paint((ridges > 1.05) & (along > 1), "#c67c6c")
    c.paint(along < 1.1, "#c98274")
    c.paint(np.abs(along - 5.15) < .13, "#a9574c")
    c.paint(c.surface() & (c.tube([(.8, .3, .2), (.75, -.4, .3), (.2, -.9, .3), (-.4, -.7, .25)], .12)[0] < 1), "#b8323a")
    c.save("stomach")

def guts():
    c = Clay(38, 30, 22, 6)
    x, y, z = c.x, c.y, c.z
    # the thin one lies in the middle in coils
    c.put((np.abs(x) < .62) & (np.abs(y) < .6) & (np.abs(z) < .4), "#7a3a38")
    turns = []
    for deep, zz in enumerate((-.45, .5)):
        for row in range(4):
            xs = np.linspace(-.56, .56, 13)
            if row % 2:
                xs = xs[::-1]
            for i, xx in enumerate(xs):
                turns.append((xx, .5 - row * .34 + .1 * np.sin(xx * 7 + row * 2.4 + deep), zz + .12 * np.cos(xx * 5 + row)))
    thin, along = c.tube(turns, .175, (1, 1, .55))
    c.put(thin < 1, "#eeb0a0")
    seam = np.full(x.shape, 9.)
    for row in range(4):
        middle = .5 - row * .34 + .1 * np.sin(x * 7 + row * 2.4 + (z > 0))
        seam = np.minimum(seam, np.abs(y - middle) / .17)
    c.paint((thin < 1) & (seam > .66), "#a4524c")
    c.paint((thin < 1) & (seam < .3), "#f6c2b2")
    c.paint((thin < 1) & (np.sin(along * 2.6) > .9), "#d08878")
    c.paint(c.surface() & (thin < 1) & (np.abs(np.sin(3 * x + 2 * y) * .5 - y) < .045), "#b03a40")
    # and the thick one around it in pouches
    ring = [(-.8, -.78, .1), (-.82, -.2, .1), (-.8, .55, .12), (-.4, .8, .3), (.1, .74, .4), (.5, .82, .3), (.82, .6, .05), (.82, -.1, 0), (.78, -.62, .05), (.4, -.84, 0), (.05, -.8, -.1), (0, -1.1, -.2)]
    thick, along = c.tube(ring, .23, (1, 1, .7))
    waist = np.abs(np.sin(along * 4.7))
    pouch = .74 + .28 * np.sqrt(waist)
    c.put(thick < pouch, "#cf917a")
    c.paint((thick < pouch) & (waist < .35), "#8f5044")
    c.paint((thick < pouch) & (thick < .4) & c.surface(), "#e6c2a6")
    c.save("guts", .025, .6)

def kidney():
    """The left one, with its hollow to the middle."""
    c = Clay(12, 18, 11, 7)
    bean, _ = c.tube([(-.1, .52, 0), (.32, .2, 0), (.32, -.2, 0), (-.1, -.52, 0)], [.5, .56, .56, .5], (1, 1, .68))
    c.put(bean < 1, "#8c3230")
    c.cut(c.ball(-.7, 0, 0, .42, .34, .9) < 1)
    c.put(c.tube([(-1.1, .16, .1), (-.1, .1, 0)], .13)[0] < 1, "#c8343a")
    c.put(c.tube([(-1.1, -.06, -.15), (-.1, -.04, 0)], .13)[0] < 1, "#4a63a4")
    c.put(c.tube([(-.1, -.12, .1), (-.55, -.35, .1), (-.68, -1.1, .1)], .12)[0] < 1, "#e2c884")
    c.put(c.ball(-.12, .92, 0, .42, .2, .5) < 1, "#d8a94e")
    c.save("kidney", .04)

def artery():
    c = Clay(7, 30, 7, 8)
    way, along = c.tube([(.1 * np.sin(i), -1.05 + i * .21, .1 * np.cos(i * 1.3)) for i in range(11)], .62)
    c.put(way < 1, "#d42a2a")
    c.paint(np.floor(along * 1.5).astype(int) % 3 == 0, "#bb2024")
    c.put(c.tube([(0, .1, 0), (.95, -.35, .3)], .3)[0] < 1, "#c82628")
    c.put(c.tube([(0, -.45, 0), (-.95, -.8, -.2)], .28)[0] < 1, "#c82628")
    c.save("artery", .04)

BONE, OLD, DARK = "#eee4c8", "#d8c9a2", "#a8946c"

def spine():
    """One vertebra; as many as fit are put in a row."""
    c = Clay(16, 12, 16, 9)
    x, y, z = c.x, c.y, c.z
    disc = y < -.6
    c.put((x / .5) ** 2 + ((z - .42) / .5) ** 2 < np.where(np.abs(y - .15) > .45, 1, .72), BONE)
    c.put(disc & ((x / .47) ** 2 + ((z - .42) / .47) ** 2 < 1), "#9fb4bc")
    c.cut(disc & ((x / .47) ** 2 + ((z - .42) / .47) ** 2 >= 1))
    ring = (x / .42) ** 2 + ((z + .16) / .4) ** 2
    c.put((ring < 1) & (ring > .35) & (np.abs(y - .1) < .42) & (z < .1), OLD)
    c.put((ring <= .3), "#efd9a0") # the cord
    c.put(c.tube([(0, .1, -.45), (0, -.3, -.98)], [.2, .14])[0] < 1, BONE)
    for s in (-1, 1):
        c.put(c.tube([(s * .35, .12, -.1), (s * .95, .2, -.35)], [.2, .15])[0] < 1, OLD)
    c.save("spine", .03, .7)

def ribs():
    """One pair with its piece of the breastbone; several in a row make the chest."""
    c = Clay(36, 6, 28, 10)
    x, y, z = c.x, c.y, c.z
    hoop = (np.abs(x) / 1) ** 2.3 + (np.abs(z) / 1) ** 2.3
    angle = np.arctan2(np.abs(x), -z) / np.pi # 0 at the back, 1 at the front
    down = (np.arange(6)[None, :, None] + np.floor(angle * 9).astype(int)) % 6 # they slope, from one pair into the next
    wall = (hoop < 1) & (hoop > .8)
    c.put(wall & (down < 2) & (np.abs(x) > .06), BONE)
    c.paint(down == 0, OLD)
    c.paint((angle > .82), "#cfd6d2") # gristle
    c.put((np.abs(x) < .13) & (z > .84), BONE)
    c.paint((np.abs(x) < .13) & (z > .84) & (y < -.7), DARK)
    c.save("ribs", .03, .5)

def bone():
    c = Clay(12, 44, 12, 11)
    x, y, z = c.x, c.y, c.z
    thin = .44 + .5 * np.clip((np.abs(y) - .74) / .2, 0, 1) ** 1.5
    c.put(x ** 2 + z ** 2 < thin ** 2, BONE)
    for s in (-1, 1):
        for t in (-1, 1):
            c.put(c.ball(s * .45, t * .9, .1, .52, .13, .7) < 1, BONE)
        c.paint(c.ball(s * .45, s * .97, .1, .4, .05, .6) < 1, "#cfd6d2")
    c.paint(np.sin(9 * np.arctan2(x, z) + 2 * y) * np.cos(7 * y) > .8, OLD)
    c.save("bone", .03, .5)

def skull():
    c = Clay(22, 20, 22, 12)
    x, y, z = c.x, c.y, c.z
    dome = c.ball(0, .22, -.08, .92, .8, .92)
    c.put(dome < 1, BONE)
    c.put((np.abs(x) < .58) & (y < .1) & (y > -.52) & (z > -.1) & (z < .86), BONE) # face
    c.put(((np.abs(x) < .56) & (np.abs(x) > .34) | (z > .5) & (np.abs(x) < .56)) & (y < -.6) & (y > -.98) & (z > -.2) & (z < .82), OLD) # jaw
    c.put(((np.abs(x) < .56) & (np.abs(x) > .4)) & (y < 0) & (y > -.98) & (z > -.3) & (z < .05), OLD)
    c.cut(c.ball(0, .24, -.1, .76, .64, .76) < 1) # room for the brain
    for s in (-1, 1):
        c.cut(c.ball(s * .36, .02, .92, .25, .23, .46) < 1)
        c.cut((np.abs(x - s * .74) < .2) & (np.abs(y + .22) < .12) & (np.abs(z - .25) < .2))
        c.paint(c.ball(s * .36, .02, .86, .31, .29, .56) < 1, "#5e4c36")
        c.paint((c.ball(s * .36, .02, .9, .36, .34, .5) < 1) & (z > .74), OLD)
    c.cut((np.abs(x) < .1 + .1 * (-.12 - y)) & (y < -.1) & (y > -.36) & (z > .6))
    teeth = (y < -.42) & (y > -.72) & (z > .3) & (z < .8) & (np.abs(x) < .5)
    c.put(teeth & ((z > .6) | (np.abs(x) > .36)), "#fbf6e6")
    c.paint(teeth & (np.floor(x * 11).astype(int) % 2 == 0) & (np.abs(y + .57) < .07), DARK)
    c.paint((np.abs(np.sin(5 * z) * .06 - x) < .04) & (y > .4), DARK) # seams
    c.save("skull", .03, .5)

def skull_beast():
    c = Clay(20, 20, 28, 13)
    x, y, z = c.x, c.y, c.z
    c.put(c.ball(0, .3, -.45, .88, .66, .54) < 1, BONE)
    far = np.clip((z + .3) / 1.3, 0, 1)
    snout = (np.abs(x) < .66 - .3 * far) & (y < .72 - .62 * far) & (y > -.38) & (z > -.3) & (z < .97)
    c.put(snout & ~((np.abs(x) > .5 - .3 * far) & (y > .55 - .62 * far)), BONE)
    c.put((np.abs(x) < .56 - .3 * far) & (np.abs(x) > .3 - .28 * far) & (y < -.62) & (y > -.96 + .2 * far) & (z > -.5) & (z < .92), OLD) # jaw
    c.put((np.abs(x) < .58) & (np.abs(x) > .38) & (y < .1) & (y > -.96) & (z > -.62) & (z < -.3), OLD)
    c.cut(c.ball(0, .32, -.44, .7, .5, .42) < 1)
    for s in (-1, 1):
        c.cut(c.ball(s * .74, .3, .06, .36, .25, .22) < 1)
        c.paint(c.ball(s * .7, .3, .06, .46, .33, .3) < 1, "#5e4c36")
        c.cut(c.ball(s * .16, .02, .98, .13, .17, .24) < 1)
        c.put(c.tube([(s * .66, .02, .2), (s * .78, -.06, -.3), (s * .62, .08, -.6)], .1)[0] < 1, BONE) # cheek
    teeth = (y <= -.34) & (y > -.66) & (np.abs(x) < .54 - .3 * far) & (np.abs(x) > .34 - .3 * far) & (z > -.2) & (z < .9)
    c.put(teeth & ((z < .45) | (z > .74)), "#f8f0d8")
    c.paint(teeth & (np.floor(z * 14).astype(int) % 2 == 0), DARK)
    c.cut(teeth & (np.abs(y + .5) < .05))
    c.paint((np.abs(x) < .05) & (z > -.2) & (y > .1), DARK)
    c.save("skull_beast", .03, .5)

for make in (brain, lung, heart, liver, stomach, guts, kidney, artery, spine, ribs, bone, skull, skull_beast):
    make()

if len(sys.argv) > 1: # a look at them, without the game
    from PIL import Image, ImageDraw
    sheet = Image.new("RGB", (5 * 330, 3 * 330), "#3c4238")
    draw = ImageDraw.Draw(sheet)
    a, b = np.radians(28), np.radians(-22)
    turn = np.array([[1, 0, 0], [0, np.cos(b), np.sin(b)], [0, -np.sin(b), np.cos(b)]]) @ np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])
    for n, (name, (palette, rows)) in enumerate(MODELS.items()):
        rows = rows * {"ribs": 6, "spine": 4}.get(name, 1)
        size = np.array([len(rows[0][0]), len(rows), len(rows[0])])
        cubes = {(x, y, z): palette[s] for y, l in enumerate(rows) for z, r in enumerate(l) for x, s in enumerate(r) if s in palette}
        full = {(x, y, z) for y, l in enumerate(rows) for z, r in enumerate(l) for x, s in enumerate(r) if s != "."}
        faces, k = [], 270 / max(size)
        for p, colour in cubes.items():
            for d, shade in (((1, 0, 0), .72), ((-1, 0, 0), .72), ((0, 1, 0), 1), ((0, 0, 1), .88)):
                if tuple(np.add(p, d)) in full or (turn @ np.array(d))[2] <= 0:
                    continue
                axis = [i for i in range(3) if d[i]][0]
                o = [i for i in range(3) if i != axis]
                quad = []
                for u, v in ((0, 0), (1, 0), (1, 1), (0, 1)):
                    q = np.array(p, float); q[axis] += max(0, d[axis]); q[o[0]] += u; q[o[1]] += v
                    quad.append(turn @ (q - size / 2))
                faces.append((sum(q[2] for q in quad), [(n % 5 * 330 + 165 + q[0] * k, n // 5 * 330 + 165 - q[1] * k) for q in quad], tuple(int(int(colour[i:i + 2], 16) * shade) for i in (1, 3, 5))))
        for _, quad, colour in sorted(faces, key=lambda f: f[0]):
            draw.polygon(quad, fill=colour)
        draw.text((n % 5 * 330 + 8, n // 5 * 330 + 6), f"{name} {len(cubes)}", fill="white")
    sheet.save(sys.argv[1])
