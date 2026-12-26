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
from kit_plan import ANVIL, COPPER, Plan, TABLE
from nextech_style import (ASSETS, ROOT, AMBER, CYAN, CYAN_HI, FAULT, G0, G1, G2, G3, HAZARD, K1, K2, K3, K4, OK, SCREEN, SCREEN_LIT,
                           canvas, px, rect, write_textures)

DATA = ROOT / "nextech-mod/src/main/resources/data/nextech"
RESOURCES = ROOT / "nextech-mod/src/main/resources"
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


def circuit():
    img = canvas((36, 92, 58, 255))
    for x, y, w, h in ((1, 2, 5, 1), (5, 2, 1, 4), (9, 3, 6, 1), (2, 6, 1, 6), (2, 11, 5, 1), (11, 5, 1, 7), (8, 13, 6, 1), (13, 8, 2, 1), (6, 14, 1, 2)):
        rect(img, x, y, x + w, y + h, (208, 170, 84, 255))
    for x, y in ((1, 2), (14, 3), (2, 6), (6, 11), (11, 11), (13, 13)):
        px(img, [(x, y)], (236, 210, 130, 255))
    return img


def cell():
    img = canvas((26, 44, 92, 255))
    for i in range(16):
        for j in range(16):
            if (i + j) % 7 == 0:
                px(img, [(i, j)], (38, 62, 122, 255))
    for i in (0, 5, 10, 15):
        rect(img, i, 0, i + 1, 16, (142, 156, 178, 255))
        rect(img, 0, i, 16, i + 1, (142, 156, 178, 255))
    return img


IMAGES = {"kit_" + name: (lambda name=name: metal(name)) for name in TONES} | {
    "kit_edges": edges, "kit_windings": windings, "kit_grille": grille, "kit_plate": plate, "kit_vent": vent, "kit_side": block_side, "kit_panel": panel, "kit_hazard": hazard, "kit_circuit": circuit, "kit_cell": cell}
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
            m.lathe(1, (x + 1.3, z), [(4, 1.1, "rubber"), (4.8, 1.1, "rubber"), (4.8, 0, None)])
    return m


CYLINDERS = (28, 31.4, 34.8, 38.2)
CASE = (5.2, 9)


def drum(m, fins, *places):
    """Cooling fins around the drum, at some places along it."""
    for quarter in range(4):
        fin = Mesh()
        for i in places:
            fin.box([6.9, AXLE[0] + 7.6, AXLE[1] + i - 0.5], [15.1, AXLE[0] + 9, AXLE[1] + i + 0.5], fins, 0.2, skip=("east", "west", "down"))
        m.join(fin.turned(0, 90 * quarter, (0, *AXLE)))


def engine_block():
    m = Mesh()
    m.box([26.8, 5, 11], [41.2, 7.6, 21], "dark", skip=("up",))  # the sump
    m.box([25.5, 7.6, 9.6], [42, 18, 22.4], "engine", 0.6, faces={"north": ("side", (0, 0, 16, 13)), "south": ("side", (0, 0, 16, 13))})
    for x in (27.9, 38.9):  # its feet on the rails
        for z in (7.8, 21):
            m.box([x, 4, z], [x + 2, 5.2, z + 3.2], "dark", 0.15, skip=("down",))
    # a pulley on the crankshaft
    m.lathe(0, AXLE, [(41.8, 2.6, "dark"), (42.1, 2.9, "dark"), (42.4, 2.4, "rubber"), (43, 2.4, "dark"), (43.2, 2.9, "dark"), (43.4, 2.6, "dark"), (43.4, 0, None)])
    for x in CYLINDERS:  # open cylinders
        m.panel("rubber", "up", 18.03, x - 1.3, 14.7, x + 1.3, 17.3)
    return m


def pistons():
    m = Mesh()
    for x in CYLINDERS:
        m.lathe(1, (x, 16), [(18, 0, "pale"), (18, 1.2, "pale"), (18.7, 1.2, "dark"), (18.7, 1.1, "dark"), (19, 1.1, "pale"), (19, 1.2, "pale"), (20, 1.2, "pale"), (20, 0, None)])
    return m


def cylinder_head():
    m = Mesh()
    m.box([25.2, 17.8, 10.2], [42.2, 18.5, 21.8], "dark", 0.2)
    m.box([26, 18.5, 10.8], [41.5, 21, 21.2], "steel", 0.4)
    return m


def injectors():
    m = Mesh()
    m.box([27, 15.6, 22.2], [40.4, 16.8, 23.2], "steel", 0.25)
    for x in CYLINDERS:
        m.lathe(1, (x, 20.4), [(20.8, 0.8, "pale"), (22, 0.8, "pale_edge"), (22.3, 0.5, "brass"), (23.2, 0.5, "brass"), (23.2, 0, None)])
    return m


def valve_cover(turbo):
    m = Mesh()
    cover = "red" if turbo else "engine"
    m.box([27, 21, 12], [40.6, 23, 19.4], cover, skip=("down",)).box([27.6, 23, 13.5], [40, 24.3, 18], cover, skip=("down",))
    m.lathe(1, (33.6, 16), [(24.2, 1.5, "dark"), (24.7, 1.5, "dark_edge"), (25, 1.2, "dark"), (25, 0, None)])  # where the oil goes in
    if turbo:
        c = (20.4, 6.6)
        m.lathe(0, c, [(30.4, 0, "dark"), (30.4, 1.3, "copper"), (30.8, 2.4, "copper"), (32.4, 2.9, "copper"), (33.4, 2.2, "copper"), (33.6, 1.4, "dark"), (34.6, 1.4, "pale"), (34.8, 2.6, "pale"), (35.8, 3.3, "pale"),
                        (37.2, 2.8, "pale"), (37.6, 1.9, "pale_edge"), (38.6, 1.9, "pale_edge"), (38.8, 1.6, "vent"), (38.2, 0, None)])
        m.pipe([(36, 23, 6.4), (36, 26, 6.4), (36, 26, 15), (36, 24, 15)], 1.1, "pale")
        m.lathe(2, (36, 26), [(9, 1.2, "dark"), (9, 1.45, "dark"), (9.8, 1.45, "dark"), (9.8, 1.2, None)])
    return m


def starter():
    m = Mesh()
    m.lathe(1, (29.6, 8), [(8.6, 0, "red"), (8.6, 1.3, "red_edge"), (8.9, 1.6, "red"), (13, 1.6, "dark"), (13, 1.8, "dark"), (13.8, 1.8, "dark"), (13.8, 0, None)])
    m.box([28.4, 11.8, 8.6], [30.8, 15, 9.8], "dark", 0.3)
    m.rod(0, 33.4, 39.4, (9.6, 8.2), 1.5, "steel", 0.4)
    m.rod(0, 34.4, 37.6, (11.4, 8.4), 0.8, "copper")
    return m


def radiator():
    m = Mesh()
    m.box([44.9, 5, 7.4], [46.5, 24.6, 24.6], "grille", 0)
    for z in (6.4, 23.8):
        m.box([44.4, 3.8, z], [47, 25.4, z + 1.8], "dark", 0.35)
    m.box([44.2, 25, 6.2], [47.2, 27.4, 25.8], "engine", 0.4)
    m.box([44.2, 3.4, 6.2], [47.2, 5.4, 25.8], "engine", 0.4)
    for z in (10.4, 14.8, 19.2):
        m.box([46.5, 5.2, z], [46.9, 25, z + 0.7], "steel", 0.12, skip=("up", "down", "west"))
    m.lathe(1, (45.7, 16), [(27.3, 1.3, "pale"), (27.8, 1.3, "pale_edge"), (28.1, 1, "pale"), (28.1, 0, None)])
    m.lathe(0, AXLE, [(44.95, 9.2, "dark"), (44.2, 9.2, "dark_edge"), (44, 8.9, "dark"), (44.95, 8.5, None)])  # the ring around the fan
    return m


def fan():
    m = Mesh()
    m.group = "far"
    m.rod(0, 42.9, 44.6, AXLE, 1.6, "dark", 0)
    for i in range(7):
        m.blade(43.7, AXLE, 1.5, 8.2, 4.6, 52, 24, 360 * i / 7, "pale", 0, 1)
    m.group = "near"
    m.lathe(0, AXLE, [(42.9, 1.7, "dark"), (44.2, 1.7, "dark_edge"), (44.5, 1.4, "steel"), (44.9, 0.6, "pale"), (44.9, 0, None)])
    for i in range(7):
        m.blade(43.7, AXLE, 1.5, 8.2, 4.6, 52, 24, 360 * i / 7, "pale", 0.28, 3)
    return m


def housing():
    """The end of the drum in which the axle turns, and its feet."""
    m = Mesh()
    m.lathe(0, AXLE, [(2.6, 0, "vent"), (2.6, 5.4, "dark_edge"), (3, 5.9, "dark"), (4.4, 7.4, "dark"), (5.2, 7.6, "dark"), (5.2, 8.7, "steel_edge"), (5.5, 9, "steel"), (6.7, 9, "steel_edge"), (7, 8.7, "steel"), (7, 0, None)])
    for z1, z2 in ((8.6, 11.4), (20.6, 23.4)):
        m.box([6.4, 4.8, z1], [15.6, 6, z2], "dark")
        for x in (7, 13):
            m.box([x, 5.8, z1 + 0.5], [x + 2, 8.6, z2 - 0.3], "dark", skip=("down",))
    return m


def windings_drum(heavy):
    m = Mesh()
    m.lathe(0, AXLE, [(7, 0, "windings"), (7, 8, "windings"), (15, 8, "windings"), (15, 0, None)])
    if heavy:
        for x in (8.6, 12.4):
            m.lathe(0, AXLE, [(x, 8, "hazard"), (x, 9.3, "hazard"), (x + 1, 9.3, "hazard"), (x + 1, 8, None)])
    return m


def end_cover():
    m = Mesh()
    m.lathe(0, AXLE, [(15, 0, "steel"), (15, 8.7, "steel_edge"), (15.3, 9, "steel"), (16.5, 9, "steel_edge"), (16.8, 8.7, "vent"), (16.8, 4.6, "dark"), (17.8, 4, "dark_edge"), (18, 3.6, "dark"), (18, 0, None)])
    drum(m, "steel", -2, 0, 2)
    top = AXLE[0] + 8.8  # an eye to lift it by
    m.pipe([(9.5, top - 0.5, 16), (9.5, top + 2.4, 16), (12.5, top + 2.4, 16), (12.5, top - 0.5, 16)], 0.5, "pale")
    return m


def terminal_box():
    """Where the cable comes in."""
    m = Mesh()
    m.box([4, 4.4, 3.4], [13, 10.6, 9.4], "dark", 0.45)
    m.box([4.8, 5.1, 3], [12.2, 9.9, 3.5], "steel", 0.25, skip=("south",))
    for x in (6.2, 8.5, 10.8):
        m.lathe(2, (x, 7), [(1.7, 0, "copper"), (1.7, 0.5, "copper_edge"), (1.9, 0.7, "copper"), (2.5, 0.7, "dark"), (2.5, 1, "dark"), (3, 1.1, None)])
    m.panel("lit", "north", 2.95, 8.1, 8.9, 8.9, 9.5, uv=(10, 10, 14, 14))
    return m


def shaft():
    m = Mesh()
    m.group = "far"
    m.lathe(0, AXLE, [(17.6, 1.7, "pale"), (19.2, 1.7, "steel"), (19.2, 3.6, "steel"), (23, 3.6, "steel"), (23, 1.7, "pale"), (25.8, 1.7, None)])
    m.group = "near"
    m.lathe(0, AXLE, [(17.6, 1.7, "pale"), (19.2, 1.7, "steel"), (19.2, 3.3, "steel_edge"), (19.5, 3.6, "steel"), (20.7, 3.6, "steel"), (20.7, 3, "rubber"), (21.5, 3, "steel"), (21.5, 3.6, "steel"), (22.7, 3.6, "steel_edge"),
                      (23, 3.3, "steel"), (23, 1.7, "pale"), (25.8, 1.7, None)])
    for i, (y, z) in enumerate(((2.6, 0), (0, 2.6), (-2.6, 0), (0, -2.6))):
        for sign, x in ((-1, 19.2), (1, 23)):
            m.bolt(0, sign, x, (AXLE[0] + y, AXLE[1] + z), 0.6, 0.5, "red" if i == 0 else "dark")
    return m


def fuel_tank():
    m = Mesh()
    m.box([20, 5, 23], [39, 11, 29], "red", 0.4)
    m.box([19.4, 6, 24], [20, 10, 28], "red", 0.2, skip=("east",)).box([39, 6, 24], [39.6, 10, 28], "red", 0.2, skip=("west",))
    for x in (23, 34.6):
        m.box([x, 4.7, 22.7], [x + 1.4, 11.3, 29.3], "dark", 0.15)
        m.box([x - 0.2, 1.6, 24], [x + 1.6, 4.7, 28], "dark", skip=("down", "up"))
    m.lathe(1, (31.5, 26), [(10.8, 1, "steel"), (12, 1, "steel"), (12, 1.5, "brass"), (13, 1.5, "brass_edge"), (13.3, 1.2, "brass"), (13.3, 0, None)])
    return m


def fuel_filter():
    m = Mesh()
    m.box([25.8, 11, 24.6], [27.4, 12.5, 26.2], "dark", 0.1)
    m.lathe(1, (26.6, 25.4), [(12.4, 0, "pale"), (12.4, 1.1, "pale_edge"), (12.7, 1.4, "pale"), (15.2, 1.4, "dark"), (15.2, 1.7, "dark"), (16, 1.7, "dark"), (16, 0, None)])
    return m


def manifold():
    m = Mesh()
    m.box([26.6, 18.9, 10.1], [40.9, 20.7, 10.9], "steel", 0.2)
    for x in CYLINDERS:  # one pipe from each cylinder into the collector
        m.pipe([(x, 19.8, 10.6), (x, 19.8, 8.2), (x, 17.6, 8.2)], 0.8, "dark")
    m.rod(0, 26.8, 40.4, (16.8, 8.2), 1.15, "dark", 0.4)
    return m


def muffler():
    m = Mesh()
    m.pipe([(39.6, 16.8, 8.2), (41.9, 16.8, 8.2), (41.9, 22, 8.2), (41.9, 27.6, 8.2), (39.6, 27.6, 8.2)], 1, "copper")
    m.lathe(0, (27.6, 8.3), [(25.8, 0, "dark"), (25.8, 1.1, "steel"), (27, 2.6, "steel_edge"), (27.3, 2.8, "steel"), (38.6, 2.8, "steel_edge"), (38.9, 2.6, "steel"), (40, 1.1, "dark"), (40, 0, None)])
    for x in (29.4, 35.4):
        m.lathe(0, (27.6, 8.3), [(x, 2.8, "dark"), (x, 3.05, "dark"), (x + 1, 3.05, "dark"), (x + 1, 2.8, None)])
    m.lathe(1, (28.7, 8.3), [(30, 1.5, "dark"), (30.6, 1.5, "dark"), (30.6, 1.05, "dark"), (35.4, 1.05, "pale"), (35.4, 1.3, "pale"), (36.4, 1.35, "pale_edge"), (36.4, 1, "rubber"), (33.6, 0.9, "rubber"), (33.6, 0, None)])
    return m


def control_panel():
    m = Mesh()
    for x in (5.6, 13):
        m.box([x - 0.6, 17, 8], [x + 0.6, 23.8, 9.2], "steel", 0.2, skip=("up", "down"))
    m.box([2.6, 23.8, 4.8], [16, 30, 9.6], "dark", 0.5)
    m.box([2.2, 23.4, 4.2], [16.4, 24.3, 5], "steel", 0.25).box([2.2, 29.5, 4.2], [16.4, 30.4, 5], "steel", 0.25)
    m.box([2.2, 24.2, 4.2], [3, 29.6, 5], "steel", 0.25, skip=("up", "down")).box([15.6, 24.2, 4.2], [16.4, 29.6, 5], "steel", 0.25, skip=("up", "down"))
    m.panel("panel", "north", 4.75, 3, 24.3, 15.6, 29.5, uv=(0, 0, 16, 8))
    m.panel("lit", "north", 4.7, 10.1, 25.6, 14, 28.2, uv=(2, 2, 7, 6))
    m.lathe(2, (6.7, 27.6), [(4.2, 1.6, "brass"), (4.75, 1.7, None)]).lathe(2, (6.7, 27.6), [(4.75, 1.3, "brass"), (4.2, 1.45, "brass_edge"), (4.2, 1.6, None)])  # the gauge's ring
    m.lathe(2, (4.4, 25.4), [(3.5, 0, "red"), (3.5, 0.6, "red_edge"), (3.7, 0.85, "red"), (4.1, 0.85, "red"), (4.1, 0.5, "pale"), (4.75, 0.5, None)])
    m.panel("lit", "north", 4.68, 3.9, 28.4, 4.9, 29.1, uv=(2, 10, 6, 14))
    return m


def generator_plan():
    """The diesel generator, piece by piece."""
    p = Plan("nextech", "diesel_generator")
    axis = [14, 16]
    p.piece("block", "Engine Block", {"plate": 6, "bolts": 4}, engine_block(),
            p.bolts("up", (28.9, 5.2, 8.6), (39.9, 5.2, 8.6), (28.9, 5.2, 23.4), (39.9, 5.2, 23.4)), sound=ANVIL)
    p.piece("pistons", "Pistons", {"piston": 4}, pistons(), p.hammer("up", *[(x, 20, 16) for x in CYLINDERS]), way=(0, 8, 0))
    p.piece("head", "Cylinder Head", {"plate": 3, "bolts": 4}, cylinder_head(), p.bolts("up", *[(x, 21, z) for z in (11.7, 20.2) for x in (27, 40.5)]))
    p.step("cover", [p.part("Valve Cover", {"plate": 2, "bolts": 2}, [p.model("cover", valve_cover(False))], stats={"output": 1024}),
                     p.part("Turbocharger", {"turbo": 1, "bolts": 2}, [p.model("turbo", valve_cover(True))], stats={"output": 2048}, id="turbo")],
           p.bolts("up", (28.8, 24.3, 15.8), (38.6, 24.3, 17)), sound=TABLE)
    p.piece("injectors", "Injectors", {"copper": 1, "rod": 1}, injectors(),
            p.hoses("up", 0.4, "copper", *[[(x, 16.6, 22.8), (x, 24, 22.8), (x, 24, 20.4), (x, 23, 20.4)] for x in CYLINDERS]), way=(0, 8, 8), sound=COPPER)
    p.piece("starter", "Starter", {"coil": 1, "plate": 1, "wire": 2}, starter(),
            p.wires("north", [(30, 14.4, 8.6), (30, 15.4, 8.6), (35, 15.4, 8.6), (35, 12, 8.6)], [(30.6, 12.6, 8.6), (30.6, 13.2, 8.6), (37, 13.2, 8.6), (37, 12, 8.6)]), way=(0, 0, -12), sound=TABLE)
    p.step("fan", p.part("Fan", {"plate": 2, "rod": 1}, moving=[dict(p.model("fan", fan(), True), axis="x", pivot=[43.7] + axis, turns=2.6)]), p.bolts("east", (44.9, 16.4, 16), (44.9, 11.6, 16)), way=(8, 0, 0))
    p.piece("radiator", "Radiator", {"plate": 4, "copper": 3}, radiator(), p.weld("east", ((47.25, 25, 7), (47.25, 25, 25)), ((47.25, 5.4, 7), (47.25, 5.4, 25))), way=(10, 0, 0))
    p.step("coolant", p.part("Coolant Hoses", {"hose": 2}), p.hoses("north", 0.9, "rubber", [(41.4, 20, 11.8), (42.6, 20, 11.8), (42.6, 26.2, 11.8), (44.4, 26.2, 11.8)],
                                                                    [(41.8, 9, 11), (43.6, 9, 11), (43.6, 4.6, 11), (44.4, 4.6, 11)]), sound=TABLE)
    p.piece("housing", "Generator Housing", {"plate": 5, "bolts": 4}, housing(), p.bolts("north", (8.4, 5.4, 8.6), (13.6, 5.4, 8.6))[:1] + (
        p.bolts("north", (8.4, 5.4, 8.6), (13.6, 5.4, 8.6))[1] + p.bolts("south", (8.4, 5.4, 23.4), (13.6, 5.4, 23.4))[1],), sound=ANVIL)
    p.step("coils", [p.part("Copper Coils", {"coil": 4}, [p.model("coils", windings_drum(False))], stats={"output": 1024}),
                     p.part("Heavy Coils", {"heavy_coil": 1, "coil": 2}, [p.model("heavy_coils", windings_drum(True))], stats={"output": 2048}, id="heavy")],
           ("hammer", p.hammer("up", (9, 22, 16), (13, 22, 16))[1] + p.hammer("north", (11, 14, 8))[1]), sound=COPPER)
    p.piece("end_cover", "End Cover", {"plate": 4, "bolts": 4}, end_cover(), ("bolts", p.bolts("up", (15.9, 23, 14), (15.9, 23, 18))[1] + p.bolts("north", (15.9, 12, 7), (15.9, 16, 7))[1]), way=(8, 0, 0))
    p.piece("terminals", "Terminal Box", {"plate": 2, "copper": 1, "wire": 3}, terminal_box(), p.wires("up", *[[(x, 13.4, 8.6), (x, 13.4, 5), (x, 10.4, 5)] for x in (6.2, 8.5, 10.8)]), way=(0, 0, -12), sound=TABLE)
    p.step("shaft", p.part("Drive Shaft", {"rod": 3, "plate": 2}, moving=[dict(p.model("shaft", shaft(), True), axis="x", pivot=[21.5] + axis, turns=1.7)]),
           p.bolts("north", (20, 14, 12.4), (22.2, 14, 12.4)), way=(0, 0, -14))
    p.piece("fuel_tank", "Fuel Tank", {"plate": 4, "bolts": 2}, fuel_tank(), p.weld("south", ((24.6, 10.9, 29.05), (34.4, 10.9, 29.05)), ((24.6, 5.1, 29.05), (34.4, 5.1, 29.05))), way=(0, 0, 12))
    p.piece("fuel_line", "Fuel Filter", {"hose": 1, "copper": 1, "pipe": 1}, fuel_filter(),
            p.hoses("south", 0.5, "copper", [(29.2, 10.8, 25.4), (29.2, 14, 25.4), (27.8, 14, 25.4)], [(26.6, 15.8, 25.4), (26.6, 17.6, 25.4), (26.6, 17.6, 23)]), way=(0, 0, 10), sound=COPPER)
    p.piece("manifold", "Exhaust Manifold", {"pipe": 2, "bolts": 3}, manifold(), p.bolts("north", *[(x, 19.8, 10.1) for x in (29.7, 33.1, 36.5)]), way=(0, 0, -12))
    p.piece("muffler", "Muffler", {"plate": 2, "pipe": 2}, muffler(), p.weld("north", ((30.8, 30.2, 5.4), (35.2, 30.2, 5.4)), ((30.8, 25, 5.4), (35.2, 25, 5.4))),
            effects=[{"particle": {"type": "minecraft:smoke"}, "at": [28.7, 37.4, 8.3], "speed": [0, 0.05, 0], "every": 2},
                     {"particle": {"type": "minecraft:large_smoke"}, "at": [28.7, 37.4, 8.3], "speed": [0, 0.03, 0], "every": 13}])
    p.piece("panel", "Control Panel", {"board": 1, "plate": 2, "glass": 1, "wire": 3}, control_panel(),
            p.wires("north", *[[(x, 19, 8.4), (x, 19, 6.6), (x, 23.6, 6.6)] for x in (7, 9.3, 11.6)], texture="rubber"), way=(0, 0, -12), sound=TABLE)
    return p


# ---- materials, in the hand: around 8, 8, 8 ----

def materials():
    out = {}
    for name, texture in (("iron_plate", "pale"), ("copper_plate", "copper")):
        m = Mesh().box([2, 7.4, 2], [14, 8.6, 14], texture, 0.25)
        for x in (3.4, 12.6):
            for z in (3.4, 12.6):
                m.box([x - 0.6, 8.6, z - 0.6], [x + 0.6, 8.75, z + 0.6], "dark", 0, skip=("down",))
        out[name] = m
    out["iron_rod"] = Mesh().rod(0, 1, 15, (8, 8), 1, "pale", 0.2).rod(0, 1, 2.4, (8, 8), 1.2, "steel", 0.1).rod(0, 13.6, 15, (8, 8), 1.2, "steel", 0.1)
    m = Mesh()
    for x, y, z in ((5, 5, 6), (10.5, 5, 7.5), (7, 5, 11)):
        m.lathe(1, (x, z), [(y, 0, "steel"), (y, 1, "steel"), (y + 4, 1, "pale"), (y + 4, 2, "pale"), (y + 5.6, 2, "pale_edge"), (y + 5.6, 0, None)])
    out["bolts"] = m
    m = Mesh()
    for i in range(3):
        a = 3 + 1.1 * i
        m.pipe([(a, 6 + 1.5 * i, a), (16 - a, 6 + 1.5 * i, a), (16 - a, 6 + 1.5 * i, 16 - a), (a, 6 + 1.5 * i, 16 - a), (a, 6 + 1.5 * i, a)], 0.55, "copper")
    out["copper_wire"] = m
    out["wire_coil"] = Mesh().lathe(0, (8, 8), [(2, 0, "dark"), (2, 5, "dark"), (3.4, 5, "dark"), (3.4, 4.2, "windings"), (12.6, 4.2, "windings"), (12.6, 5, "dark"), (14, 5, "dark"), (14, 0, None)]).rod(0, 0.5, 15.5, (8, 8), 1.2, "pale", 0.1)
    out["engine_piston"] = Mesh().lathe(1, (8, 8), [(8, 0, "pale"), (8, 4, "pale"), (10, 4, "dark"), (10, 3.7, "dark"), (10.7, 3.7, "pale"), (10.7, 4, "pale"), (13.4, 4, "pale_edge"), (13.4, 0, None)]).box(
        [6.9, 1, 7.3], [9.1, 8, 8.7], "steel", 0.15).rod(2, 6.4, 9.6, (8, 1.8), 1.8, "steel", 0.2)
    out["rubber_hose"] = Mesh().pipe([(3, 4, 5), (3, 12, 5), (8, 12, 5), (8, 4, 5), (13, 4, 5), (13, 12, 5)], 1.3, "rubber").box([1.4, 2.6, 3.4], [4.6, 4.4, 6.6], "pale", 0.15).box([11.4, 11.6, 3.4], [14.6, 13.4, 6.6], "pale", 0.15)
    m = Mesh().box([1.5, 7.4, 2.5], [14.5, 8.2, 13.5], "side", 0, faces={"up": "circuit"}, edge="dark_edge")
    m.box([5.5, 8.2, 5.5], [10, 9.4, 9.5], "dark", 0.15, skip=("down",))
    for x, z, t in ((3, 4, "copper"), (12, 4, "red"), (12, 10.5, "brass"), (3.4, 10.6, "pale")):
        m.box([x - 0.8, 8.2, z - 0.8], [x + 0.8, 9.6, z + 0.8], t, 0.1, skip=("down",))
    out["circuit_board"] = m
    out["solar_cell"] = Mesh().box([1.5, 7.4, 1.5], [14.5, 8.2, 14.5], "pale", 0.1, faces={"up": "cell"}, edge="pale_edge")
    m = Mesh().lathe(0, (8, 8), [(2, 0, "copper"), (2, 4, "copper"), (6, 5.2, "copper"), (7, 5.2, "dark"), (7, 2, "dark"), (9, 2, "dark"), (9, 5.2, "pale"), (13, 4.4, "pale"), (14, 2.6, "vent"), (14, 0, None)])
    out["turbocharger"] = m.box([3.4, 10, 6.6], [6, 14.4, 9.4], "copper", 0.2).box([9.6, 10, 6.8], [12, 14.4, 9.2], "pale", 0.2)
    m = Mesh().lathe(0, (8, 8), [(2, 0, "dark"), (2, 6, "dark"), (3.6, 6, "dark"), (3.6, 5, "windings"), (12.4, 5, "windings"), (12.4, 6, "dark"), (14, 6, "dark"), (14, 0, None)]).rod(0, 0.5, 15.5, (8, 8), 1.4, "pale", 0.1)
    for x in (5, 9.6):
        m.lathe(0, (8, 8), [(x, 5, "hazard"), (x, 5.8, "hazard"), (x + 1.4, 5.8, "hazard"), (x + 1.4, 5, None)])
    out["heavy_coil"] = m
    return out


def small_things():
    """What the work on a piece is drawn with: bolts, rings, hoses, seams (SpotRenderer)."""
    out = {}
    for side, (axis, sign) in SIDES.items():
        bolt, ring = Mesh(), Mesh()
        bolt.box([-0.95, -0.95, -0.9], [0.95, 0.95, 0.1], "pale", 0, skip=("south",)).box([-0.45, -0.45, 0.1], [0.45, 0.45, 2.2], "steel", 0, skip=("north", "south"))
        for a, b in (([-3, 2.4, -0.2], [3, 3, 0.2]), ([-3, -3, -0.2], [3, -2.4, 0.2]), ([-3, -2.4, -0.2], [-2.4, 2.4, 0.2]), ([2.4, -2.4, -0.2], [3, 2.4, 0.2])):
            ring.box(a, b, "pale", 0)
        turn = {"north": None, "south": (1, 180), "east": (1, 90), "west": (1, 270), "up": (0, 90), "down": (0, 270)}[side]
        for name, mesh in (("bolt", bolt), ("ring", ring)):
            out[f"{name}_{side}"] = mesh if turn is None else mesh.turned(*turn, (0, 0, 0))
    for name, r, texture in (("hose", 0.9, "rubber"), ("wire", 0.4, "copper"), ("seam", 0.3, "pale")):
        out[name] = Mesh().box([-r, -r, 0], [r, r, 16], texture, 0)
    return out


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
    m.lathe(1, (8, 13.2), [(7.4, 0, "pale"), (7.4, 1.5, "pale_edge"), (7.6, 1.7, "pale"), (8.4, 1.7, "pale_edge"), (8.6, 1.5, "pale"), (8.6, 0, None)])
    m.box([6.2, 7.4, 1.6], [9.8, 8.6, 3.8], "pale", 0.4)
    for x in (6, 8.9):
        m.box([x, 7.4, -0.8], [x + 1.1, 8.6, 2.2], "pale", 0.35)
    return m


def hammer():
    m = Mesh()
    m.box([7.4, 7.4, 2], [8.6, 8.6, 14], "engine", 0.2)
    m.box([7.2, 7.2, 10], [8.8, 8.8, 14.2], "rubber", 0.2)
    m.box([6.6, 4.6, -0.4], [9.4, 11.4, 2.6], "steel", 0.3).box([6.4, 3.4, -0.6], [9.6, 5, 2.8], "pale", 0.3)
    return m


def torch():
    m = Mesh()
    m.box([7, 6.6, 7], [9, 9, 14], "red", 0.3)
    m.pipe([(8, 7.8, 7), (8, 7.8, 2.4)], 0.6, "brass")
    m.lathe(2, (8, 7.8), [(0.4, 0, "lit"), (0.4, 0.5, "copper"), (2.6, 1, "copper"), (2.6, 0, None)])
    m.pipe([(8, 7, 13), (8, 4, 13), (8, 4, 16)], 0.5, "rubber")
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
    plan = generator_plan()
    goods = materials()
    tools = {"wrench": wrench(), "hammer": hammer(), "torch": torch()}
    shapes = {"diesel_generator_frame": base, **plan.shapes, **goods, **tools, **small_things()}
    faces = {}
    # what turns is not in the shadow of what stands still
    lit = {"diesel_generator_frame", *plan.alone, *goods, *tools}
    dull = {n for n in shapes if "_seam_" in n or n.split("_")[0] in ("bolt", "ring", "hose", "wire", "seam") and n not in goods}
    with ProcessPoolExecutor(max(1, min(6, (os.cpu_count() or 2) // 2))) as pool:
        todo = [n for n in shapes if n not in dull]
        shapes |= dict(zip(todo, pool.map(shadowed, [shapes[n] for n in todo], [[] if n in lit else [base] for n in todo])))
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
    for name in goods:
        item(name, {"display": display(shapes[name])})
    item("machine_frame", {"parent": "minecraft:block/block"}, without="joint")
    for name, vented in (("machine_panel", False), ("vented_panel", True)):
        both = panel(vented)
        both.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_diesel.py")
        faces[name] = len(both.faces)
        item(name, {"display": PANEL_DISPLAY}, only="p0")
    for block in ("diesel_generator", "machine_space", "machine_frame"):
        kind = "nextech:machine_frame" if block == "machine_frame" else "nextech:machine_kit"
        write(ASSETS / f"blockstates/{block}.json", {"variants": {"": {"fabric:type": kind, "particle": "nextech:block/kit_steel"}}})
    write(ASSETS / "items/diesel_bucket.json", {"model": {"type": "minecraft:model", "model": "nextech:item/fluid_bucket", "tints": [
        {"type": "minecraft:constant", "value": 0xFFFFFF}, {"type": "minecraft:constant", "value": 0xD9A92B}]}})  # as in DieselContent

    write(DATA / "nextech/build_plan/diesel_generator.json", {
        "text": "Burns diesel into up to 1,024 FE/t, or 2,048 FE/t with the better parts.",
        "frame": [model("diesel_generator_frame")],
        "steps": plan.steps,
        "running": {"sound": "minecraft:block.piston.contract", "every": 4, "volume": 0.12, "pitch": 0.6},
        "notes": [{"text": "Fill in diesel with a bucket or a pipe, at any of its blocks. A Melter makes it from coal.", "cell": [1, 0, 1]},
                  {"text": "A Turbocharger and Heavy Coils can go in at any time: use them on the machine. What the old pieces were made of comes back."}]})

    def recipe(result, pattern, count=1, **key):
        names = {"I": "minecraft:iron_ingot", "N": "minecraft:iron_nugget", "B": "minecraft:iron_block", "P": "nextech:metal_pipe", "R": "minecraft:redstone", "D": "minecraft:diamond"} | key
        used = {c for row in pattern for c in row if c != " "}
        write(DATA / f"recipe/{result}.json", {"type": "minecraft:crafting_shaped", "category": "redstone", "pattern": pattern,
                                                "key": {c: names[c] for c in sorted(used)}, "result": {"id": f"nextech:{result}", "count": count}})
    recipe("machine_frame", ["NIN", "I I", "NIN"], 4, N="minecraft:iron_nugget")
    recipe("machine_panel", ["II", "NN"], 4, N="minecraft:iron_nugget")
    recipe("vented_panel", ["PP", "AA"], 2, P="nextech:machine_panel", A="minecraft:iron_bars")
    recipe("iron_plate", ["I", "I"], 2)
    recipe("copper_plate", ["C", "C"], 2, C="minecraft:copper_ingot")
    recipe("iron_rod", ["I", "I", "I"], 6)
    recipe("bolts", ["O", "N"], 8, O="nextech:iron_rod", N="minecraft:iron_nugget")
    recipe("copper_wire", ["C"], 4, C="#c:plates/copper")
    recipe("wire_coil", ["WWW", "WOW", "WWW"], O="#c:rods/iron", W="nextech:copper_wire")
    recipe("engine_piston", ["PPP", " O "], 2, P="#c:plates/iron", O="#c:rods/iron")
    recipe("rubber_hose", ["KKK", "LNL", "KKK"], 4, K="minecraft:dried_kelp", L="#c:slime_balls", N="minecraft:iron_nugget")
    recipe("circuit_board", ["WRW", "GPG"], 2, W="nextech:copper_wire", R="minecraft:redstone", G="minecraft:gold_nugget", P="#c:plates/copper")
    recipe("solar_cell", ["GGG", "LRL"], 8, G="minecraft:glass_pane", L="minecraft:lapis_lazuli", R="minecraft:redstone")
    recipe("turbocharger", ["GPG", "DOD", "GPG"], G="minecraft:gold_ingot", D="minecraft:diamond", O="nextech:engine_piston")
    recipe("heavy_coil", ["CDC", "WWW", "CDC"], C="nextech:reinforced_cable", D="minecraft:diamond", W="nextech:wire_coil")
    for tag, item_ in (("plates/iron", "iron_plate"), ("plates/copper", "copper_plate"), ("rods/iron", "iron_rod"), ("wires/copper", "copper_wire")):
        write(RESOURCES / f"data/c/tags/item/{tag}.json", {"values": [f"nextech:{item_}"]})
    print("the generator takes:", plan.totals())
    for name, coal, amount in (("diesel_from_coal", "minecraft:coal", 150), ("diesel_from_coal_block", "minecraft:coal_block", 1350)):
        write(DATA / f"recipe/melting/{name}.json", {"type": "nextech:melting", "ingredient": coal, "result": {"id": "nextech:diesel", "amount": amount}, "energy": amount * 80})
    write(DATA / "tags/fluid/diesel_fuel.json", {"values": ["nextech:diesel", {"id": "#c:diesel", "required": False}]})
    print("faces:", ", ".join(f"{name} {n}" for name, n in faces.items()), "machine_frame", len(one.faces))


if __name__ == "__main__":
    main()
