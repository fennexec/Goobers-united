#!/usr/bin/env python3
"""The machine frame and the diesel generator: the parts it is built from, their items, its build plan and recipes (docs/MACHINE_KIT.md §5).

Everything is measured in the whole machine, as in the build plan: 48 x 32 x 32 pixels, facing north, x = 0 at the control
block's end. The parts are shapes of any form (kit_mesh.py) with pixel art on them.
"""
import json
import math
import os
import random
from concurrent.futures import ProcessPoolExecutor

from kit_mesh import EDGES, Mesh, SIDES
from nextech_style import (ASSETS, ROOT, AMBER, CYAN, CYAN_HI, FAULT, G0, G1, G2, G3, HAZARD, K1, K2, K3, K4, OK, SCREEN, SCREEN_LIT,
                           canvas, px, rect, write_textures)

DATA = ROOT / "nextech-mod/src/main/resources/data/nextech"
# each material from its shadow to its light
TONES = {
    "steel": [(74, 79, 88, 255), (92, 98, 108, 255), (106, 112, 122, 255), (120, 126, 136, 255), (142, 149, 160, 255)],
    "dark": [(28, 30, 34, 255), (38, 41, 46, 255), (47, 50, 56, 255), (57, 60, 67, 255), (76, 80, 89, 255)],
    "pale": [(116, 122, 132, 255), (140, 146, 156, 255), (158, 164, 174, 255), (174, 180, 189, 255), (204, 209, 216, 255)],
    "engine": [(128, 86, 22, 255), (172, 120, 32, 255), (200, 146, 42, 255), (214, 162, 54, 255), (238, 194, 92, 255)],
    "red": [(92, 24, 22, 255), (136, 38, 33, 255), (164, 50, 42, 255), (180, 62, 51, 255), (212, 98, 82, 255)],
    "copper": [(112, 56, 32, 255), (160, 86, 50, 255), (188, 106, 62, 255), (208, 126, 78, 255), (240, 170, 120, 255)],
    "brass": [(104, 80, 36, 255), (150, 118, 54, 255), (178, 144, 70, 255), (198, 166, 90, 255), (232, 208, 140, 255)],
    "rubber": [(18, 19, 21, 255), (25, 26, 29, 255), (31, 32, 36, 255), (37, 39, 43, 255), (52, 54, 60, 255)],
}


# ---- pictures ----

def cloud(seed, coarse=4):
    """Soft noise from 0 to 1 that goes on over the edges of the picture."""
    dice = random.Random(seed)
    n = 16 // coarse
    grid = [[dice.random() for _ in range(n)] for _ in range(n)]

    def at(x, y):
        i, j, u, v = x // coarse, y // coarse, (x % coarse) / coarse, (y % coarse) / coarse
        a, b = grid[j % n][i % n] * (1 - u) + grid[j % n][(i + 1) % n] * u, grid[(j + 1) % n][i % n] * (1 - u) + grid[(j + 1) % n][(i + 1) % n] * u
        return a * (1 - v) + b * v
    return [[0.7 * at(x, y) + 0.3 * dice.random() for x in range(16)] for y in range(16)]


def metal(name, scratches=3):
    """Cast or rolled metal: three near tones in soft patches, and a few scratches with a lit lower edge."""
    tones, noise = TONES[name], cloud("metal " + name)
    img = canvas(tones[2])
    for y in range(16):
        for x in range(16):
            v = noise[y][x]
            img.putpixel((x, y), tones[1] if v < 0.36 else tones[3] if v > 0.64 else tones[2])
    dice = random.Random("scratch " + name)
    for _ in range(scratches):
        x, y, long = dice.randrange(16), dice.randrange(16), dice.randrange(2, 5)
        for i in range(long):
            img.putpixel(((x + i) % 16, y), tones[0 if name in ("engine", "red") else 1])
            img.putpixel(((x + i) % 16, (y + 1) % 16), tones[4 if i == 0 else 3])
    return img


def edges():
    """One row for each material: its worn, bright edge."""
    img = canvas(G0)
    for name, row in EDGES.items():
        dice = random.Random("edge " + name)
        for x in range(16):
            img.putpixel((x, row), TONES[name][dice.choice((3, 4, 4, 4))])
    return img


def windings():
    img = canvas(TONES["copper"][2])
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), TONES["copper"][(0, 2, 4, 3)[(x + y // 6) % 4]])
    return img


def grille():
    """A radiator's fins: lit above, open below."""
    img = canvas(G0)
    for y in range(0, 16, 2):
        for x in range(16):
            img.putpixel((x, y), TONES["dark"][4 if (x + y // 2) % 4 else 3])
    for x in range(3, 16, 4):
        for y in range(16):
            img.putpixel((x, y), TONES["steel"][1 if y % 2 else 3])
    return img


def plate():
    """Tread plate: raised strokes, each with its light and shadow."""
    img = metal("dark", 0)
    t = TONES["dark"]
    for y in range(0, 16, 4):
        for x in range(0, 16, 4):
            if (x + y) // 4 % 2:
                px(img, [((x + 1) % 16, y + 1), ((x + 2) % 16, y + 1), ((x + 3) % 16, y + 1)], TONES["steel"][1])
                px(img, [((x + 1) % 16, y + 2), ((x + 2) % 16, y + 2), ((x + 3) % 16, y + 2)], t[0])
            else:
                px(img, [(x + 1, y), (x + 1, y + 1), (x + 1, y + 2)], TONES["steel"][0])
                px(img, [(x + 2, y), (x + 2, y + 1), (x + 2, y + 2)], t[0])
    return img


def vent():
    """The end of an electric machine: slots around a middle."""
    img = metal("dark", 0)
    t = TONES["dark"]
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r, a = math.hypot(dx, dy), math.atan2(dy, dx) / (2 * math.pi) * 12 % 1
            if 3.2 < r < 6.6:
                img.putpixel((x, y), G0 if a < 0.55 else t[4])
            elif r >= 7.2:
                img.putpixel((x, y), t[3])
    return img


def block_side():
    """The side of the engine: four cylinders, a rail with bolts, and two covers; light falls from the upper left."""
    img = metal("engine", 2)
    t = TONES["engine"]
    for i in range(4):
        x = i * 4
        rect(img, x, 2, x + 1, 7, t[4])
        rect(img, x + 3, 2, x + 4, 7, t[0])
        px(img, [(x + 1, 2), (x + 2, 2)], t[4])
    rect(img, 0, 0, 16, 1, t[3])
    rect(img, 0, 1, 16, 2, t[0])
    px(img, [(1, 0), (5, 0), (9, 0), (13, 0)], TONES["steel"][4])
    rect(img, 0, 7, 16, 8, t[0])
    for x in (1, 9):
        rect(img, x, 9, x + 6, 12, t[1])
        rect(img, x, 9, x + 6, 10, t[0])
        rect(img, x, 12, x + 6, 13, t[4])
        px(img, [(x, 10), (x + 5, 10)], TONES["steel"][4])
    return img


def panel():
    """The control panel's front: a gauge, a small screen, keys."""
    t = TONES["dark"]
    img = metal("dark", 0)
    rect(img, 0, 0, 16, 1, t[4])
    rect(img, 0, 7, 16, 8, t[0])
    rect(img, 1, 1, 8, 7, G0)
    rect(img, 1, 6, 8, 7, t[4])
    rect(img, 2, 2, 7, 6, SCREEN_LIT)
    px(img, [(2, 5), (3, 4), (4, 4), (5, 3), (6, 3)], CYAN)
    px(img, [(5, 5), (6, 5)], CYAN_HI)
    rect(img, 9, 1, 13, 5, TONES["pale"][3])
    px(img, [(9, 1), (12, 1), (9, 4), (12, 4)], t[1])
    px(img, [(10, 3), (11, 2)], FAULT)
    px(img, [(9, 6), (11, 6)], TONES["pale"][2])
    px(img, [(13, 6)], AMBER)
    rect(img, 0, 8, 16, 16, OK)
    rect(img, 8, 8, 16, 16, AMBER)
    return img


def hazard():
    img = canvas(HAZARD)
    noise = cloud("hazard")
    for y in range(16):
        for x in range(16):
            if (x + y) % 8 < 4:
                img.putpixel((x, y), TONES["dark"][1 if noise[y][x] < 0.6 else 2])
            elif noise[y][x] < 0.34:
                img.putpixel((x, y), (206, 170, 40, 255))
    return img


IMAGES = {"kit_" + name: (lambda name=name: metal(name)) for name in TONES} | {
    "kit_edges": edges, "kit_windings": windings, "kit_grille": grille, "kit_plate": plate, "kit_vent": vent, "kit_side": block_side, "kit_panel": panel, "kit_hazard": hazard}
TEXTURES = {name[4:]: f"nextech:block/{name}" for name in IMAGES} | {name + "_edge": "nextech:block/kit_edges" for name in EDGES} | {
    "windings_edge": "nextech:block/kit_edges", "lit": "nextech:block/kit_panel#glow"}


# ---- the parts ----

AXLE = (14, 16)  # y, z


def frame():
    m = Mesh()
    for z in (0.6, 28.4):  # two beams with a groove along them
        m.box([0, 0, z], [48, 1, z + 3], "steel").box([0, 2.2, z], [48, 3.2, z + 3], "steel")
        m.box([0.4, 1, z + 0.5], [47.6, 2.2, z + 2.5], "dark", 0, skip=("up", "down"))
    for x in (0, 45.4):  # the ends, with their stripes
        m.box([x, 0, 3.6], [x + 2.6, 3.2, 28.4], "steel", faces={"west" if x == 0 else "east": "hazard", "up": "hazard"}, skip=("north", "south"))
    for x in (0, 45.8):
        for z in (0.8, 29):
            m.box([x, 3.2, z], [x + 2.2, 29.8, z + 2.2], "steel", skip=("up", "down"))
            m.box([x - 0.2, 3.2, z - 0.2], [x + 2.4, 5.2, z + 2.4], "pale", skip=("down",))
            m.box([x - 0.2, 29.4, z - 0.2], [x + 2.4, 32, z + 2.4], "pale")
            out = "north" if z < 5 else "south"
            for y in (4.2, 30.7):
                m.bolt(2, SIDES[out][1], z - 0.2 if out == "north" else z + 2.4, (x + 1.1, y), texture="dark")
                m.bolt(0, -1 if x == 0 else 1, x - 0.2 if x == 0 else x + 2.4, (y, z + 1.1), texture="dark")
        m.box([x, 29.8, 3.2], [x + 2.2, 31.8, 28.8], "steel", skip=("north", "south"))
    for z in (0.8, 29):
        m.box([2.4, 29.8, z], [45.6, 31.8, z + 2.2], "steel", skip=("east", "west"))
    m.box([2.6, 0.4, 3.6], [45.4, 1.6, 28.4], "plate", 0, skip=("east", "west", "north", "south"))
    for x in (5.4, 13.4, 27.6, 38.8):  # what engine and generator stand on, on rubber feet
        m.box([x, 1.6, 7.6], [x + 2.6, 4, 24.4], "steel")
        for z in (9, 23):
            m.lathe(1, (x + 1.3, z), [(4, 1.1, "rubber"), (4.8, 1.1, "rubber"), (4.8, 0, None)], 10)
    return m


def alternator(heavy):
    m = Mesh()
    fins, n = ("dark", 18) if heavy else ("steel", 14)
    shell = "steel" if heavy else "dark"
    # the drum: copper windings behind fins, between two flanges, a domed end
    m.lathe(0, AXLE, [(2.6, 0, "vent"), (2.6, 5.4, shell + "_edge"), (3, 5.9, shell), (4.4, 7.4, shell), (5.2, 7.6, "dark"), (5.2, 8.7, fins + "_edge"), (5.5, 9, fins), (6.7, 9, fins + "_edge"),
                      (7, 8.7, fins), (7, 8, "windings"), (15, 8, fins), (15, 8.7, fins + "_edge"), (15.3, 9, fins), (16.5, 9, fins + "_edge"), (16.8, 8.7, "vent"), (16.8, 4.6, "dark"), (17.8, 4, "dark_edge"),
                      (18, 3.6, "dark"), (18, 0, None)], 20)
    fin = Mesh().box([6.9, AXLE[0] + 7.6, 15.55], [15.1, AXLE[0] + 9, 16.45], fins, 0.2, skip=("east", "west", "down"))
    for i in range(n):
        m.join(fin.turned(0, 360 * (i + 0.5) / n, (0, *AXLE)))
    for i in range(6):
        a = math.radians(60 * i + 30)
        m.bolt(0, -1, 5.2, (AXLE[0] + 8.15 * math.cos(a), AXLE[1] + 8.15 * math.sin(a)), 0.5)
    for z1, z2 in ((8.6, 11.4), (20.6, 23.4)):  # feet
        m.box([6.4, 4.8, z1], [15.6, 6, z2], "dark")
        for x in (7, 13):
            m.box([x, 5.8, z1 + 0.5], [x + 2, 9.2 if heavy else 8.6, z2 - 0.3], "dark", skip=("down",))
    # the terminal box, where the cable comes in
    m.box([4, 4.4, 3.4], [13, 10.6, 9.4], "dark", 0.45)
    m.box([4.8, 5.1, 3], [12.2, 9.9, 3.5], "steel", 0.25, skip=("south",))
    for x in (6.2, 8.5, 10.8):
        m.lathe(2, (x, 7), [(1.7, 0, "copper"), (1.7, 0.5, "copper_edge"), (1.9, 0.7, "copper"), (2.5, 0.7, "dark"), (2.5, 1, "dark"), (3, 1.1, None)], 10)
    for x in (5.3, 11.7):
        m.bolt(2, -1, 3, (x, 9.4), 0.4, 0.3, "dark")
    m.panel("lit", "north", 2.95, 8.1, 8.9, 8.9, 9.5, uv=(10, 10, 14, 14))
    m.pipe([(8.5, 9.6, 7.5), (8.5, 12, 7.2), (8.5, 13, 8.6)], 0.9, "rubber")
    # an eye to lift it by
    top = AXLE[0] + 8.8
    m.pipe([(11 + 1.5 * math.cos(t), top + 1.4 + 1.5 * math.sin(t), 16) for t in [math.radians(a) for a in range(-90, 271, 45)]], 0.45, "pale", 6, 1, ends=False)
    if heavy:
        for x in (8.6, 12.4):
            m.lathe(0, AXLE, [(x, 8.4, "hazard"), (x, 9.3, "hazard"), (x + 1, 9.3, "hazard"), (x + 1, 8.4, None)], 20)
    return m


def shaft():
    m = Mesh()
    m.group = "far"
    m.lathe(0, AXLE, [(17.6, 1.7, "pale"), (19.2, 1.7, "steel"), (19.2, 3.6, "steel"), (23, 3.6, "steel"), (23, 1.7, "pale"), (25.8, 1.7, None)], 8)
    m.group = "near"
    m.lathe(0, AXLE, [(17.6, 1.7, "pale"), (19.2, 1.7, "steel"), (19.2, 3.3, "steel_edge"), (19.5, 3.6, "steel"), (20.7, 3.6, "steel"), (20.7, 3, "rubber"), (21.5, 3, "steel"), (21.5, 3.6, "steel"), (22.7, 3.6, "steel_edge"),
                      (23, 3.3, "steel"), (23, 2.2, "pale"), (24, 1.7, "pale"), (25.8, 1.7, None)], 16)
    m.group = "near"
    for i in range(6):
        a = math.radians(60 * i)
        c = (AXLE[0] + 2.7 * math.cos(a), AXLE[1] + 2.7 * math.sin(a))
        m.bolt(0, -1, 19.2, c, 0.6, 0.5, "red" if i == 0 else "dark")
        m.bolt(0, 1, 23, c, 0.6, 0.5, "red" if i == 0 else "dark")
    return m


def engine(turbo):
    m = Mesh()
    m.bar(26.8, 41.2, [(4.8, 12.6), (4.8, 19.4), (5.4, 20.4), (8, 21), (8, 11), (5.4, 11.6)], "dark")  # the sump
    m.box([25.5, 7.6, 9.6], [42, 18, 22.4], "engine", 0.6, faces={"north": ("side", (0, 0, 16, 13)), "south": ("side", (0, 0, 16, 13))})
    m.box([25.2, 17.8, 10.2], [42.2, 18.5, 21.8], "dark", 0.2)
    m.box([26, 18.5, 10.8], [41.5, 21, 21.2], "steel", 0.4)
    cover, soft = "red" if turbo else "engine", [(21, 12.4), (22.6, 12.5), (23.7, 13.2), (24.3, 14.6), (24.3, 17.4), (23.7, 18.8), (22.6, 19.5), (21, 19.6)]
    m.bar(27, 40.6, soft, cover)
    for x in (28.4, 38):
        m.bolt(1, 1, 24.3, (x, 16), 0.7, 0.5)
    m.lathe(1, (33.6, 16), [(24.2, 1.5, "dark"), (24.7, 1.5, "dark_edge"), (25, 1.2, "dark"), (25, 0, None)], 12)  # where the oil goes in
    for x in (28, 31.4, 34.8, 38.2):  # injectors and their pipes, at the back
        m.lathe(1, (x, 20.4), [(20.8, 0.8, "pale"), (22, 0.8, "pale_edge"), (22.3, 0.5, "brass"), (23.2, 0.5, "brass"), (23.2, 0, None)], 8)
        m.pipe([(x, 23, 20.4), (x, 24, 20.8), (x + 0.4, 23, 22.6), (x + 0.4, 16.6, 23), (x + 0.4, 16.2, 22.2)], 0.28, "copper", 6, 2, ends=False)
    m.box([27, 15.6, 22.2], [40.4, 16.8, 23.2], "steel", 0.25)
    m.lathe(1, (29.6, 8), [(8.6, 0, "red" if not turbo else "pale"), (8.6, 1.3, "red_edge" if not turbo else "pale_edge"), (8.9, 1.6, "red" if not turbo else "pale"), (13, 1.6, "dark"), (13, 1.8, "dark"), (13.8, 1.8, "dark"), (13.8, 0, None)], 12)
    m.box([28.4, 11.8, 8.6], [30.8, 15, 9.8], "dark", 0.3)
    m.rod(0, 33.4, 39.4, (9.6, 8.2), 1.5, "steel", 12, 0.4)  # the starter
    m.rod(0, 34.4, 37.6, (11.4, 8.4), 0.8, "copper", 10)
    # the belt side: a pulley on the crankshaft, a smaller one above
    m.lathe(0, AXLE, [(41.8, 2.6, "dark"), (42.1, 2.9, "dark"), (42.4, 2.4, "rubber"), (43, 2.4, "dark"), (43.2, 2.9, "dark"), (43.4, 2.6, "dark"), (43.4, 0, None)], 16)
    # the radiator: a core in a frame, the tanks above and below
    m.box([44.9, 5, 7.4], [46.5, 24.6, 24.6], "grille", 0)
    for z in (6.4, 23.8):
        m.box([44.4, 3.8, z], [47, 25.4, z + 1.8], "dark", 0.35)
    m.bar(44.2, 47.2, [(25, 6.2), (26.6, 6.2), (27.4, 7), (27.4, 25), (26.6, 25.8), (25, 25.8)], cover)
    m.box([44.2, 3.4, 6.2], [47.2, 5.4, 25.8], cover, 0.4)
    for z in (10.4, 14.8, 19.2):
        m.box([46.5, 5.2, z], [46.9, 25, z + 0.7], "steel", 0.12, skip=("up", "down", "west"))
    m.lathe(1, (45.7, 16), [(27.3, 1.3, "pale"), (27.8, 1.3, "pale_edge"), (28.1, 1, "pale"), (28.1, 0, None)], 12)
    m.lathe(0, AXLE, [(44.95, 9.2, "dark"), (44.2, 9.2, "dark_edge"), (44, 8.9, "dark"), (44.95, 8.5, None)], 20, sharp=5)  # the ring around the fan
    m.pipe([(41, 20, 13), (43.2, 20.4, 12.6), (43.4, 24, 12), (45, 25.6, 12)], 0.95, "rubber")
    m.pipe([(41.6, 9, 20.4), (43, 8.6, 21), (43.6, 6.6, 22), (45, 6, 22.2)], 0.95, "rubber")
    if turbo:
        c = (20.4, 6.6)
        m.lathe(0, c, [(30.4, 0, "dark"), (30.4, 1.3, "copper"), (30.8, 2.4, "copper"), (32.4, 2.9, "copper"), (33.4, 2.2, "copper"), (33.6, 1.4, "dark"), (34.6, 1.4, "pale"), (34.8, 2.6, "pale"), (35.8, 3.3, "pale"),
                        (37.2, 2.8, "pale"), (37.6, 1.9, "pale_edge"), (38.6, 1.9, "pale_edge"), (38.8, 1.6, "vent"), (38.2, 0, None)], 14)
        m.pipe([(36, 23, 6.4), (36, 25.6, 6.8), (36, 26.2, 10), (36, 25.6, 13.4), (36, 23.8, 14)], [1.2, 1.2, 1.1, 1.1, 1.1], "pale", 10)
        m.lathe(2, (36, 26), [(9, 1.2, "dark"), (9, 1.45, "dark"), (9.8, 1.45, "dark"), (9.8, 1.2, None)], 12)
    return m


def fan():
    m = Mesh()
    m.group = "far"
    m.rod(0, 42.9, 44.6, AXLE, 1.6, "dark", 6, 0)
    for i in range(7):
        m.blade(43.7, AXLE, 1.5, 8.2, 4.6, 52, 24, 360 * i / 7, "pale", 0, 1)
    m.group = "near"
    m.lathe(0, AXLE, [(42.9, 1.7, "dark"), (44.2, 1.7, "dark_edge"), (44.5, 1.4, "steel"), (44.9, 0.6, "pale"), (44.9, 0, None)], 14)
    for i in range(7):
        m.blade(43.7, AXLE, 1.5, 8.2, 4.6, 52, 24, 360 * i / 7, "pale", 0.28, 3)
    return m


def fuel_line():
    m = Mesh()
    c = (8, 26)
    m.lathe(0, c, [(19.6, 0, "red"), (19.8, 1.2, "red"), (20.4, 2.4, "red"), (21.4, 3.1, "red"), (22, 3.2, "red"), (37, 3.2, "red"), (37.6, 3.1, "red"), (38.6, 2.4, "red"), (39.2, 1.2, "red"), (39.4, 0, None)], 14, sharp=60)
    for x in (23, 34.6):
        m.lathe(0, c, [(x, 3.1, "dark"), (x, 3.45, "dark"), (x + 1.4, 3.45, "dark"), (x + 1.4, 3.1, None)], 14)
        m.box([x - 0.2, 1.6, 24], [x + 1.6, 5.4, 28], "dark", skip=("down",))
        m.bolt(1, 1, 11.4, (x + 0.7, 26), 0.6, 0.6)
    m.lathe(1, (31.5, 26), [(10.8, 1, "steel"), (12, 1, "steel"), (12, 1.5, "brass"), (13, 1.5, "brass_edge"), (13.3, 1.2, "brass"), (13.3, 0, None)], 12)
    m.lathe(1, (26.6, 25.4), [(12.4, 0, "pale"), (12.4, 1.1, "pale_edge"), (12.7, 1.4, "pale"), (15.2, 1.4, "dark"), (15.2, 1.7, "dark"), (16, 1.7, "dark"), (16, 0, None)], 12)
    m.pipe([(28.6, 10.8, 25.4), (28.6, 13.8, 25.4), (27.6, 13.8, 25.4)], 0.42, "copper", 8)
    m.pipe([(26.6, 15.6, 25.4), (26.6, 17.6, 25.4), (27.6, 17.6, 24), (27.6, 16.4, 23)], 0.42, "copper", 8)
    return m


def exhaust():
    m = Mesh()
    for x in (28, 31.4, 34.8, 38.2):  # one pipe from each cylinder into the collector
        m.box([x - 1.1, 18.9, 10.2], [x + 1.1, 20.7, 10.9], "steel", 0.2)
        m.pipe([(x, 19.8, 10.6), (x, 19.8, 8.8), (x + 0.4, 17.2, 8.2)], 0.75, "dark", 8, ends=False)
    m.rod(0, 26.8, 40.4, (16.8, 8.2), 1.15, "dark", 12, 0.4)
    m.pipe([(39.6, 16.8, 8.2), (41.9, 16.8, 8.2), (41.9, 22, 8.2), (41.9, 27.6, 8.2), (39.6, 27.6, 8.2)], 0.95, "copper", 10, ends=False)
    m.lathe(0, (27.6, 8.3), [(25.8, 0, "dark"), (25.8, 1.1, "steel"), (27, 2.6, "steel_edge"), (27.3, 2.8, "steel"), (38.6, 2.8, "steel_edge"), (38.9, 2.6, "steel"), (40, 1.1, "dark"), (40, 0, None)], 14)
    for x in (29.4, 35.4):
        m.lathe(0, (27.6, 8.3), [(x, 2.8, "dark"), (x, 3.05, "dark"), (x + 1, 3.05, "dark"), (x + 1, 2.8, None)], 14)
    m.lathe(1, (28.7, 8.3), [(30, 1.5, "dark"), (30.6, 1.5, "dark"), (30.6, 1.05, "dark"), (35.4, 1.05, "pale"), (35.4, 1.3, "pale"), (36.4, 1.35, "pale_edge"), (36.4, 1, "rubber"), (33.6, 0.9, "rubber"), (33.6, 0, None)], 12)
    return m


def control_panel():
    m = Mesh()
    for x in (5.6, 13):
        m.pipe([(x, 21, 9.6), (x, 23, 7.4), (x, 25, 7)], 0.6, "steel", 8)
    m.box([2.6, 23.8, 4.8], [16, 30, 9.6], "dark", 0.5)
    m.box([2.2, 23.4, 4.2], [16.4, 24.3, 5], "steel", 0.25).box([2.2, 29.5, 4.2], [16.4, 30.4, 5], "steel", 0.25)
    m.box([2.2, 24.2, 4.2], [3, 29.6, 5], "steel", 0.25, skip=("up", "down")).box([15.6, 24.2, 4.2], [16.4, 29.6, 5], "steel", 0.25, skip=("up", "down"))
    m.panel("panel", "north", 4.75, 3, 24.3, 15.6, 29.5, uv=(0, 0, 16, 8))
    m.panel("lit", "north", 4.7, 10.1, 25.6, 14, 28.2, uv=(2, 2, 7, 6))
    m.lathe(2, (6.7, 27.6), [(4.2, 1.6, "brass"), (4.75, 1.7, None)], 14).lathe(2, (6.7, 27.6), [(4.75, 1.3, "brass"), (4.2, 1.45, "brass_edge"), (4.2, 1.6, None)], 14, sharp=5)  # the gauge's ring
    m.lathe(2, (4.4, 25.4), [(3.5, 0, "red"), (3.5, 0.6, "red_edge"), (3.7, 0.85, "red"), (4.1, 0.85, "red"), (4.1, 0.5, "pale"), (4.75, 0.5, None)], 12)
    m.panel("lit", "north", 4.68, 3.9, 28.4, 4.9, 29.1, uv=(2, 10, 6, 14))
    return m


def panel(vented):
    """A panel on the north side of one block, sixteen times: the group p<n> is for the sides where the machine goes on
    (1 west, 2 east, 4 below, 8 above). There it reaches the next block; elsewhere it ends at the frame's beam."""
    all_, light = Mesh(), []
    for mask in range(16):
        m = Mesh()
        m.group = f"p{mask}"
        x1, x2, y1, y2 = [(0.05 if low else 15.95) if mask & bit else (2 if low else 14) for bit, low in ((1, True), (2, False), (4, True), (8, False))]
        m.box([x1, y1, 0.55], [x2, y2, 1.05], "steel" if vented else "pale", 0.2)
        if vented:
            rows = 5
            a, b = x1 + 1.8, x2 - 1.8
            m.panel("dark", "north", 0.53, a, y1 + 1.8, b, y2 - 1.8)
            step = (y2 - y1 - 3.6) / rows
            for i in range(rows):  # slanted slats: open below
                y = y1 + 1.8 + step * i
                m.bar(a, b, [(y + step * 0.35, 0.12), (y + step * 0.5, 0.1), (y + step, 0.5), (y + step * 0.8, 0.56)], "steel", sharp=10)
        else:
            m.box([x1 + 1.7, y1 + 1.7, 0.3], [x2 - 1.7, y2 - 1.7, 0.6], "pale", 0.25, skip=("south",))
            for y in (0.36, 0.5, 0.64):  # three pressed grooves
                y = y1 + (y2 - y1) * y
                m.box([x1 + 3.6, y - 0.35, 0.18], [x2 - 3.6, y + 0.35, 0.32], "steel", 0.12, skip=("south",))
        for x in (x1 + 0.9, x2 - 0.9):
            for y in (y1 + 0.9, y2 - 0.9):
                m.bolt(2, -1, 0.55, (x, y), 0.5, 0.25, "dark")
        if vented:
            m.shadows(far=4, depth=0.8)
        light += m.light if vented else [1.0] * sum(len(f[2]) for f in m.faces)
        all_.join(m)
    all_.light = light
    return all_


def wrench():
    """In the hand: its middle at 8, 8, 8, the jaw ahead (north)."""
    m = Mesh()
    m.box([7.3, 7.6, 3.5], [8.7, 8.4, 13], "pale", 0.3)
    m.box([7.65, 8.35, 5.5], [8.35, 8.5, 11.5], "steel", 0.05, skip=("down",))
    m.lathe(1, (8, 13.2), [(7.4, 0, "pale"), (7.4, 1.5, "pale_edge"), (7.6, 1.7, "pale"), (8.4, 1.7, "pale_edge"), (8.6, 1.5, "pale"), (8.6, 0, None)], 12)
    m.box([6.2, 7.4, 1.6], [9.8, 8.6, 3.8], "pale", 0.4)
    for x in (6, 8.9):
        m.box([x, 7.4, -0.8], [x + 1.1, 8.6, 2.2], "pale", 0.35)
    return m


def screwdriver():
    m = Mesh()
    m.lathe(2, (8, 8), [(8.4, 0, "red"), (8.4, 0.9, "red"), (9, 1.25, "red"), (13.4, 1.25, "red"), (14.4, 1, "dark"), (14.6, 0, None)], 10)
    m.rod(2, 1.6, 8.6, (8, 8), 0.4, "pale", 8, 0.1)
    m.box([7.3, 7.8, 0.4], [8.7, 8.2, 1.9], "pale", 0.1)
    return m


def machine_frame():
    """One block of Machine Frame. Its groups say where they are seen (KitModels.frame)."""
    sides, wide = {"down": (1, 0), "up": (1, 1), "north": (2, 0), "south": (2, 1), "west": (0, 0), "east": (0, 1)}, 2.2
    end = {v: k for k, v in sides.items()}

    def span(axes):
        frm, to = [wide] * 3, [16 - wide] * 3
        for axis, high in axes:
            frm[axis], to[axis] = (16 - wide, 16) if high else (0, wide)
        return frm, to
    m = Mesh()
    m.group = "floor"
    m.box([0, 0.4, 0], [16, 1.4, 16], "plate", 0, skip=("east", "west", "north", "south"))
    names = list(sides)
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            if sides[a][0] == sides[b][0]:
                continue
            along = 3 - sides[a][0] - sides[b][0]
            ends = (end[along, 0], end[along, 1])
            m.group = f"edge_{a}_{b}"
            m.box(*span((sides[a], sides[b])), "steel", skip=ends)
            for c in ends:
                m.group = f"joint_{c}_{a}_{b}"
                m.box(*span((sides[a], sides[b], sides[c])), "steel", skip=ends)
    for a in ("down", "up"):
        for b in ("north", "south"):
            for c in ("west", "east"):
                m.group = f"corner_{a}_{b}_{c}"
                frm, to = span((sides[a], sides[b], sides[c]))
                m.box(frm, to, "pale", 0.45)
                for side in (a, b, c):
                    axis, high = sides[side]
                    m.bolt(axis, 1 if high else -1, 15.99 if high else 0.01, tuple((frm[o] + to[o]) / 2 for o in range(3) if o != axis), 0.6, 0.25, "dark")
    return m


def matrix(rx, ry):
    a, b = math.radians(rx), math.radians(ry)
    x = [[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]]
    y = [[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]]
    return [[sum(x[i][k] * y[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def display(mesh):
    """Shows a part of any size and place in the middle of the slot or hand."""
    places = [p for f in mesh.faces for p in f[2]]
    low, high = [float(min(p[i] for p in places)) for i in range(3)], [float(max(p[i] for p in places)) for i in range(3)]
    middle = [(a + b) / 2 - 8 for a, b in zip(low, high)]
    out = {}
    longest = max(h - l for l, h in zip(low, high))
    for name, turn, room, lift in (("gui", (30, 225), 11.5, 0), ("ground", (0, 0), 6, 3), ("fixed", (0, 180), 10, 0), ("thirdperson_righthand", (75, 45), 6, 2.5),
                                   ("firstperson_righthand", (0, 135), 4.5, 1), ("firstperson_lefthand", (0, 315), 4.5, 1)):
        s = min(1.2, room / longest)
        m = matrix(*turn)
        moved = [-sum(m[i][j] * middle[j] * s for j in range(3)) for i in range(3)]
        moved[1] += lift
        out[name] = {"rotation": [turn[0], turn[1], 0], "translation": [round(v, 2) for v in moved], "scale": [round(s, 3)] * 3}
    return out


def write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(content, indent=2) + "\n")


# it lies on the block's north side: brought to the middle
PANEL_DISPLAY = {
    "gui": {"rotation": [20, 205, 0], "translation": [3.5, 0, 0], "scale": [1.05] * 3},
    "ground": {"rotation": [90, 0, 0], "translation": [0, 5, 0], "scale": [0.5] * 3},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 7], "scale": [1] * 3},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 5, 2], "scale": [0.45] * 3},
    "firstperson_righthand": {"rotation": [0, 200, 0], "translation": [-2, 4.5, -5], "scale": [0.45] * 3},
    "firstperson_lefthand": {"rotation": [0, 160, 0], "translation": [-2, 4.5, -5], "scale": [0.45] * 3}}


def shadowed(mesh, around):
    return mesh.shadows(around)


def main():
    write_textures({name: draw() for name, draw in IMAGES.items()})
    base = frame()
    shapes = {"diesel_generator_frame": base, "diesel_engine": engine(False), "turbo_diesel_engine": engine(True), "diesel_engine_fan": fan(),
              "electrical_generator": alternator(False), "heavy_electrical_generator": alternator(True), "drive_shaft": shaft(), "fuel_line": fuel_line(),
              "exhaust_pipe": exhaust(), "control_panel": control_panel()}
    faces = {}
    # what turns is not in the shadow of what stands still
    alone = ("diesel_generator_frame", "diesel_engine_fan", "drive_shaft")
    with ProcessPoolExecutor(max(1, min(6, (os.cpu_count() or 2) // 2))) as pool:
        shapes = dict(zip(shapes, pool.map(shadowed, shapes.values(), [[] if name in alone else [base] for name in shapes])))
    for name, mesh in shapes.items():
        mesh.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_diesel.py")
        faces[name] = len(mesh.faces)
    one = machine_frame()
    one.write(ASSETS / "models/machine_part/machine_frame.obj", TEXTURES, "Written by design/blockbench/generate_diesel.py")

    def model(name):
        return {"model": f"nextech:machine_part/{name}"}

    def item(name, look, **more):
        write(ASSETS / f"models/item/{name}.json", {**look, "textures": {"particle": "nextech:block/kit_steel"}})
        write(ASSETS / f"items/{name}.json", {"model": {"type": "minecraft:special", "base": f"nextech:item/{name}", "model": {"type": "nextech:machine_part", **model(name), **more}}})
    for name, mesh in shapes.items():
        if name not in ("diesel_engine_fan", "diesel_generator_frame"):
            item(name, {"display": display(mesh)})
    item("machine_frame", {"parent": "minecraft:block/block"}, without="joint")
    for name, vented in (("machine_panel", False), ("vented_panel", True)):
        both = panel(vented)
        both.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_diesel.py")
        faces[name] = len(both.faces)
        item(name, {"display": PANEL_DISPLAY}, only="p0")
    for name, mesh in (("wrench", wrench()), ("screwdriver", screwdriver())):
        mesh.shadows().write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_diesel.py")
    for block in ("diesel_generator", "machine_space", "machine_frame"):
        kind = "nextech:machine_frame" if block == "machine_frame" else "nextech:machine_kit"
        write(ASSETS / f"blockstates/{block}.json", {"variants": {"": {"fabric:type": kind, "particle": "nextech:block/kit_steel"}}})
    write(ASSETS / "items/diesel_bucket.json", {"model": {"type": "minecraft:model", "model": "nextech:item/fluid_bucket", "tints": [
        {"type": "minecraft:constant", "value": 0xFFFFFF}, {"type": "minecraft:constant", "value": 0xD9A92B}]}})  # as in DieselContent

    axis = [14, 16]
    fan_part = dict(model("diesel_engine_fan"), axis="x", pivot=[43.7] + axis, turns=2.6)

    def part(item, stats=None, **more):
        return {"item": f"nextech:{item}", **more, **({"stats": stats} if stats else {})}

    def step(name, parts, way, sound, fasten="bolts"):
        return {"id": name, "parts": parts, "from": way, "sound": "minecraft:" + sound, "fasten": fasten}
    write(DATA / "nextech/build_plan/diesel_generator.json", {
        "text": "Burns diesel into up to 1,024 FE/t, or 2,048 FE/t with the better parts.",
        "frame": [model("diesel_generator_frame")],
        "steps": [
            step("engine", [part("diesel_engine", {"output": 1024}, models=[model("diesel_engine")], moving=[fan_part]),
                            part("turbo_diesel_engine", {"output": 2048}, models=[model("turbo_diesel_engine")], moving=[fan_part])], [0, 14, 0], "block.anvil.land"),
            step("generator", [part("electrical_generator", {"output": 1024}, models=[model("electrical_generator")]),
                               part("heavy_electrical_generator", {"output": 2048}, models=[model("heavy_electrical_generator")])], [0, 14, 0], "block.anvil.land"),
            step("shaft", [part("drive_shaft", moving=[dict(model("drive_shaft"), axis="x", pivot=[21.5] + axis, turns=1.7)])], [0, 0, -14], "block.smithing_table.use"),
            step("fuel_line", [part("fuel_line", models=[model("fuel_line")])], [0, 0, 12], "block.copper.place", "pipes"),
            step("exhaust", [part("exhaust_pipe", models=[model("exhaust_pipe")],
                                  effects=[{"particle": {"type": "minecraft:smoke"}, "at": [28.7, 37.4, 8.3], "speed": [0, 0.05, 0], "every": 2},
                                           {"particle": {"type": "minecraft:large_smoke"}, "at": [28.7, 37.4, 8.3], "speed": [0, 0.03, 0], "every": 13}])], [0, 12, 0], "block.metal.place", "pipes"),
            step("panel", [part("control_panel", models=[model("control_panel")])], [0, 0, -12], "block.smithing_table.use", "wires"),
        ],
        "running": {"sound": "minecraft:block.piston.contract", "every": 4, "volume": 0.12, "pitch": 0.6},
        "notes": [{"text": "Fill in diesel with a bucket or a pipe, at any of its blocks. A Melter makes it from coal.", "cell": [1, 0, 1]},
                  {"text": "Better parts can go in at any time: use them on the machine, and the old ones come back."}]})

    def recipe(result, pattern, count=1, **key):
        names = {"I": "minecraft:iron_ingot", "B": "minecraft:iron_block", "P": "nextech:metal_pipe", "R": "minecraft:redstone", "D": "minecraft:diamond"} | key
        used = {c for row in pattern for c in row if c != " "}
        write(DATA / f"recipe/{result}.json", {"type": "minecraft:crafting_shaped", "category": "redstone", "pattern": pattern,
                                                "key": {c: names[c] for c in sorted(used)}, "result": {"id": f"nextech:{result}", "count": count}})
    recipe("machine_frame", ["NIN", "I I", "NIN"], 2, N="minecraft:iron_nugget")
    recipe("machine_panel", ["II", "NN"], 4, N="minecraft:iron_nugget")
    recipe("vented_panel", ["PP", "AA"], 2, P="nextech:machine_panel", A="minecraft:iron_bars")
    recipe("diesel_engine", ["IOI", "OBO", "IPI"], O="minecraft:piston")
    recipe("turbo_diesel_engine", ["GPG", "DED", "GPG"], G="minecraft:gold_ingot", E="nextech:diesel_engine")
    recipe("electrical_generator", ["ICI", "CBC", "ICI"], C="nextech:copper_cable")
    recipe("heavy_electrical_generator", ["CDC", "CEC", "CDC"], C="nextech:reinforced_cable", E="nextech:electrical_generator")
    recipe("drive_shaft", [" I ", "NIN", " I "], N="minecraft:iron_nugget")
    recipe("fuel_line", ["TPP"], T="nextech:tank")
    recipe("exhaust_pipe", ["P", "A", "P"], A="minecraft:iron_bars")
    recipe("control_panel", ["GGG", "RCR", "III"], G="minecraft:glass_pane", C="minecraft:comparator")
    for name, coal, amount in (("diesel_from_coal", "minecraft:coal", 150), ("diesel_from_coal_block", "minecraft:coal_block", 1350)):
        write(DATA / f"recipe/melting/{name}.json", {"type": "nextech:melting", "ingredient": coal, "result": {"id": "nextech:diesel", "amount": amount}, "energy": amount * 80})
    write(DATA / "tags/fluid/diesel_fuel.json", {"values": ["nextech:diesel", {"id": "#c:diesel", "required": False}]})
    print("faces:", ", ".join(f"{name} {n}" for name, n in faces.items()), "machine_frame", len(one.faces))


if __name__ == "__main__":
    main()
