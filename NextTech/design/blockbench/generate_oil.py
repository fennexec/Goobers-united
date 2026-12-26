#!/usr/bin/env python3
"""NexTech: Oil (nextech-oil): the pumpjack's and surveyor's parts, their items, build plans, recipes, and the look of a seep.

The pumpjack is measured in the whole machine: 80 x 64 x 16 pixels, facing north, x = 0 at the control block, the well at x = 72.
Its crank, connecting rods, beam and pump rod move together (docs/MACHINE_KIT.md §3); the numbers below keep them joined.
"""
import json
import math
import os
import random
from concurrent.futures import ProcessPoolExecutor

from PIL import Image

import generate_diesel as kit
from generate_app_icons import mask, tile
from generate_diesel import TEXTURES as KIT_TEXTURES, TONES, cloud, display, shadowed, write
from kit_mesh import Mesh
from nextech_style import AMBER, AMBER_HI, G0, ROOT, canvas

RES = ROOT / "nextech-oil/src/main/resources"
ASSETS, DATA, OIL = RES / "assets/nextech_oil", RES / "data/nextech_oil", (42, 29, 18, 255)

TEXTURES = KIT_TEXTURES | {"metal_pipe": "nextech:block/metal_pipe"}

CRANK, PIN = (22, 17), 6            # its axle (x, y), and how far from it the connecting rods are held
PIVOT, WELL = (44, 48), 72          # what the beam rocks on; where the rod hangs
TAIL, HEAD = PIVOT[0] - CRANK[0], WELL - PIVOT[0]
ROD = PIVOT[1] - CRANK[1]
SWING = math.degrees(math.asin(PIN / TAIL))


# ---- pictures ----

def seep(n):
    img, noise, dice = canvas(OIL), cloud(f"seep {n}"), random.Random(f"seep {n}")
    for y in range(16):
        for x in range(16):
            v = noise[y][x]
            img.putpixel((x, y), (14, 10, 8, 255) if v < 0.42 else (22, 16, 11, 255) if v < 0.6 else (31, 22, 15, 255))
    for _ in range(2):  # light on the thick surface
        x, y, long = dice.randrange(16), dice.randrange(16), dice.randrange(2, 5)
        for i in range(long):
            img.putpixel(((x + i) % 16, (y + i // 3) % 16), (44, 34, 26, 255) if i else (72, 60, 50, 255))
    return img


def seep_side():
    dirt, noise, dice = [(89, 61, 41, 255), (108, 76, 52, 255), (134, 96, 67, 255), (150, 108, 74, 255)], cloud("seep side", 2), random.Random("seep side")
    img = canvas(dirt[1])
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), dirt[min(3, int(noise[y][x] * 4))])
    for x in range(16):
        for y in range(2, 5 + dice.choice((0, 0, 1, 2, 4))):
            img.putpixel((x, y), (16, 11, 8, 255) if y < 6 else (30, 21, 15, 255))
    return img


def app_icon():  # a pumpjack over a drop
    return mask(tile(), [
        "......a...",
        ".aaaaaaa..",
        ".a..a..a..",
        ".a..a..h..",
        ".a.a.a.h..",
        "aa.a.a.h..",
        "gggggggggg",
        "...oo.....",
        "..oooo..o.",
        "...oo.....",
    ], {"a": AMBER, "h": AMBER_HI, "g": TONES["steel"][3], "o": TONES["dark"][4]})


# ---- shapes ----

def frame():
    m = Mesh()
    for z in (1.4, 11.8):
        m.box([0.4, 0.6, z], [66, 1.2, z + 2.8], "dark", 0.15).box([0.4, 1.2, z + 0.9], [66, 2.4, z + 1.9], "steel", 0, skip=("up", "down")).box([0.4, 2.4, z], [66, 3, z + 2.8], "steel", 0.15)
    for x in (0.4, 15, 30, 37, 50, 63.2):
        m.box([x, 0.6, 4.2], [x + 2.6, 2.8, 11.8], "steel", 0.2, skip=("north", "south"))
    m.box([3, 2.6, 4.2], [30, 3.1, 11.8], "plate", 0, skip=("north", "south", "down"))
    m.box([64.8, 0, 0.8], [79.2, 0.8, 15.2], "pale", 0.3)
    return m


def wellhead():
    m = Mesh()
    w = WELL
    m.box([w - 5.5, 0.8, 2.5], [w + 5.5, 2.4, 13.5], "dark")
    m.box([w - 3.5, 2.4, 4.5], [w + 3.5, 11.5, 11.5], "steel", skip=("up", "down"))
    m.box([w - 5, 11.5, 3], [w + 5, 13, 13], "steel")
    m.box([w - 3, 13, 5], [w + 3, 17, 11], "red", skip=("down",))
    m.box([w - 2, 17, 6], [w + 2, 20, 10], "brass", skip=("down",))
    m.box([w - 1, 20, 7], [w + 1, 21, 9], "dark", 0.2, skip=("down",))
    for x in (-1, 1):
        for z in (-1, 1):
            m.bolt(1, 1, 13, (w + 4 * x, 8 + 4 * z), 0.6, 0.5, "dark")
            m.bolt(1, 1, 2.4, (w + 4.5 * x, 8 + 4.5 * z), 0.5, 0.4, "pale")
    # a connection to each side, as wide as a pipe and with its picture, so that a pipe goes on from it
    pipe = Mesh()
    for face, uv in (("up", (11, 5, 15, 11)), ("down", (11, 5, 15, 11)), ("north", (11, 5, 15, 11)), ("south", (11, 5, 15, 11))):
        at = 11 if face in ("up", "south") else 5
        low, high = ((3.5, 5), (6.6, 11))
        pipe.panel("metal_pipe", face, at, *low, *high, uv=uv)
    pipe.box([6.5, 4, 4], [8, 12, 12], "steel", 0.3)
    pipe.panel("rubber", "east", 8.02, 6, 6, 10, 10)
    for turn in (0, 90, 270):
        m.join(pipe.turned(1, turn, (0, 0, 8)).moved((w, 0, 0)))
    # the valve at the front with its wheel
    m.box([w - 0.5, 12, 1.5], [w + 0.5, 14.4, 2.5], "pale", 0.1).box([w - 1, 11.9, 1], [w + 1, 12.6, 3], "dark", 0.1)
    m.pipe([(w, 14, 0.5), (w + 2, 14, 0.5), (w + 2, 14, 3.5), (w - 2, 14, 3.5), (w - 2, 14, 0.5), (w, 14, 0.5)], 0.5, "red")
    m.box([w - 1.5, 13.7, 1.6], [w + 1.5, 14.3, 2.4], "red", 0, skip=("east", "west"))
    m.box([w + 3, 14.2, 7.4], [w + 3.8, 15.4, 8.6], "brass", 0.1).box([w + 3.8, 13.4, 6.6], [w + 4.8, 16.2, 9.4], "pale", 0.2)  # a pressure gauge
    return m


def gearbox():
    m = Mesh()
    m.box([14.4, 3, 4.6], [30.6, 4.6, 11.4], "dark", 0.3)
    m.box([15.6, 4.6, 5.6], [29.4, 9, 10.4], "steel", 0.4)
    for x1, x2, y1, y2 in ((14, 30, 9, 20), (15.5, 28.5, 20, 22.5), (18, 26, 22.5, 24.5)):  # its round housing, in steps
        m.box([x1, y1, 5.4], [x2, y2, 10.6], "engine", skip=("down",))
    for y in (10, 18.6):
        m.box([13.7, y, 5.1], [30.3, y + 1, 10.9], "steel", 0.2)
    for z, s in ((5.4, -1), (10.6, 1)):
        a = [(4.95, 0, "steel"), (4.95, 3.2, "steel_edge"), (5.4, 3.4, None)] if s < 0 else [(10.6, 3.4, "steel"), (11.05, 3.2, "steel_edge"), (11.05, 0, None)]
        m.lathe(2, CRANK, a)
    m.lathe(1, (22, 8), [(24.4, 1.4, "dark"), (25, 1.4, "dark_edge"), (25.3, 1.1, "dark"), (25.3, 0, None)])
    m.lathe(2, (17.4, 13.4), [(4.8, 0, "pale"), (4.8, 1, "pale_edge"), (5.1, 1.2, "pale"), (5.5, 1.2, None)])
    # the belt runs in a guard from the motor up to it
    belt = Mesh().box([5.6, 6.2, 5.6], [18, 10.4, 8], "dark", 0.5).box([6.6, 7, 5.3], [17, 9.6, 5.7], "hazard", 0.12, skip=("south",), edge="dark_edge")
    m.join(belt.turned(2, 28, (6, 8.4, 0)))
    return m


def crank():
    m = Mesh()

    def arms(weights):
        for z1, z2 in ((3.5, 4.8), (11.2, 12.5)):
            m.box([12, 15.2, z1], [29.8, 18.8, z2], "steel", 0.3)
            if weights:
                m.box([10.5, 13.5, z1 - 0.4], [19, 20.5, z2 + 0.4], "red")
                m.box([12, 12, z1 - 0.4], [18, 13.5, z2 + 0.4], "red", skip=("up",)).box([12, 20.5, z1 - 0.4], [18, 22, z2 + 0.4], "red", skip=("down",))
        m.rod(2, 3.2, 12.8, CRANK, 1.5, "pale")
        for z1, z2 in ((1.7, 4.8), (11.2, 14.3)):
            m.rod(2, z1, z2, (CRANK[0] + PIN, CRANK[1]), 0.8, "pale")
    m.group = "far"
    arms(True)
    far, m.faces = m.faces, []
    m.group = "near"
    arms(True)
    for z, s in ((3.1, -1), (12.9, 1)):
        for x in (13, 16.6):
            for y in (14.4, 19.6):
                m.bolt(2, s, z, (x, y), 0.7, 0.35, "dark")
    m.faces = [f for f in m.faces] + [("far", *f[1:]) for f in far]
    return m


def motor(heavy):
    m = Mesh()
    fins, shell, c, r = ("copper", "steel", (6, 8.4), 4.4) if heavy else ("steel", "dark", (6, 8.4), 3.9)
    m.box([2, 3, 7.6], [10, 4.4, 14], "steel", 0.3)
    m.lathe(2, c, [(7.6, 0, shell), (7.6, r - 1.2, shell + "_edge"), (8, r - 0.8, shell), (8.6, r - 0.4, "windings" if heavy else shell), (13, r - 0.4, shell), (13.6, r - 0.8, "vent"), (14.8, r - 1.4, "vent"), (14.8, 0, None)])
    for quarter in range(4):
        fin = Mesh()
        for i in (-2, 0, 2):
            fin.box([c[0] + i - 0.5, c[1] + r - 0.6, 8.6], [c[0] + i + 0.5, c[1] + r + 0.2, 13], fins, 0.15, skip=("down",))
        m.join(fin.turned(2, 90 * quarter, (*c, 0)))
    m.box([3.4, 4, 8.6], [8.6, 6, 13], "dark", 0.2)
    m.box([3.6, c[1] + r - 0.2, 9.2], [8.4, c[1] + r + 2.6, 12.6], "dark", 0.35)  # terminals
    m.panel("lit", "north", 9.15, 4.6, c[1] + r + 0.8, 5.6, c[1] + r + 1.6, uv=(10, 10, 14, 14))
    m.pipe([(6, c[1] + r + 1, 12.4), (6, c[1] + r + 1, 15), (1.2, c[1] + r + 1, 15), (1.2, 3, 15)], 0.5, "rubber")
    if heavy:
        m.lathe(2, c, [(10.2, r - 0.4, "hazard"), (10.2, r + 0.3, "hazard"), (11.2, r + 0.3, "hazard"), (11.2, r - 0.4, None)])
    return m


def tower():
    m = Mesh()
    px, py = PIVOT
    top, foot = 44, 3
    legs = {}
    for sx, x in ((-1, px - 7.4), (1, px + 7.4)):
        for sz, z in ((-1, 2.8), (1, 13.2)):
            a, b = (x, foot, z), (px + sx * 1.6, top, 8 + sz * 3)
            legs[sx, sz] = (a, b)
            m.pipe([a, b], 0.95, "steel")
            m.box([x - 1.8, 3, z - 1.4], [x + 1.8, 3.7, z + 1.4], "dark", 0.2)
            m.bolt(1, 1, 3.7, (x + sx * 1.2, z), 0.5, 0.3, "pale")

    def at(leg, y):
        a, b = legs[leg]
        t = (y - a[1]) / (b[1] - a[1])
        return tuple(p + (q - p) * t for p, q in zip(a, b))
    for y in (16, 30):
        for a, b in (((-1, -1), (1, -1)), ((-1, 1), (1, 1)), ((-1, -1), (-1, 1)), ((1, -1), (1, 1))):
            m.pipe([at(a, y), at(b, y)], 0.55, "steel")
    for s in (-1, 1):  # crossed braces at front and back
        m.pipe([at((-1, s), 4.5), at((1, s), 16)], 0.4, "pale")
        m.pipe([at((1, s), 4.5), at((-1, s), 16)], 0.4, "pale")
    for y in range(6, 43, 3):  # the ladder, on the side of the well
        a, b = at((1, -1), y), at((1, 1), y)
        mid = (b[2] - a[2]) / 2
        half = min(2, mid)
        m.pipe([(a[0] + 0.6, y, 8 - half), (a[0] + 0.6, y, 8 + half)], 0.25, "pale")
    m.box([px - 3.4, 42.6, 4], [px + 3.4, 44.4, 12], "steel", 0.35)
    for z in (4.2, 10.2):
        m.box([px - 3, 44.4, z], [px + 3, 47, z + 1.6], "steel", 0.25, skip=("down",)).box([px - 2, 47, z], [px + 2, 50, z + 1.6], "steel", 0.25, skip=("down",))
    m.rod(2, 3.8, 12.2, PIVOT, 1.1, "brass")
    return m


def beam():
    m = Mesh()
    px, py = PIVOT
    x1, x2 = CRANK[0] - 1.6, WELL - 7.5
    front = WELL + 2.6
    # the horse head: its round front in steps
    head = [(x2 - 1, front, py - 4.5, py + 4.5), (x2 + 1, front - 0.7, py + 4.5, py + 7.5), (x2 + 1, front - 0.7, py - 7.5, py - 4.5),
            (x2 + 2.5, front - 1.6, py + 7.5, py + 9.5), (x2 + 2.5, front - 1.6, py - 9.5, py - 7.5)]
    for group in ("far", "near"):
        m.group = group
        near = group == "near"
        b = 0.25 if near else 0
        m.box([x1, py + 1.9, 6.2], [x2, py + 2.7, 9.8], "engine", b)
        m.box([x1, py - 2.7, 6.2], [x2, py - 1.9, 9.8], "engine", b)
        m.box([x1 + 0.2, py - 1.9, 7.4], [x2, py + 1.9, 8.6], "engine", 0, skip=("up", "down"))
        for a, c, y1, y2 in head:
            m.box([a, y1, 6], [c, y2, 10], "engine", b)
        m.rod(2, 1.6, 14.4, (CRANK[0], py), 0.9, "pale")
        # The pin the cables hang on. It goes a little sideways as the beam rocks, the cables do not: its ends are wide enough to hide that.
        for z in (4.6, 10):
            m.box([WELL - 1.9, py - 1.9, z], [WELL + 1.9, py + 1.9, z + 1.4], "dark", b)
        if near:
            for x in (30, 38, 50, 57):  # ribs
                m.box([x, py - 1.9, 6.6], [x + 0.7, py + 1.9, 9.4], "engine", 0, skip=("up", "down"))
            m.box([px - 2.2, py - 3.1, 6], [px + 2.2, py - 2.5, 10], "dark", 0.15)
            m.box([x2 + 1, py - 4, 5.7], [x2 + 5.5, py + 4, 10.3], "hazard", 0, skip=("up", "down"))
            m.box([CRANK[0] - 1.5, py - 1.7, 5.4], [CRANK[0] + 1.5, py + 1.7, 10.6], "dark", 0.3)
    return m


def connecting_rods():
    m = Mesh()
    x, y1, y2 = CRANK[0], CRANK[1], PIVOT[1]
    for z1, z2 in ((1.9, 3), (13, 14.1)):
        m.box([x - 0.9, y1 + 1, z1], [x + 0.9, y2 - 1, z2], "steel", 0.25)
        for y in (y1, y2):
            m.rod(2, z1 - 0.15, z2 + 0.15, (x, y), 1.7, "dark")
    return m


def pump_rod():
    m = Mesh()
    for z in (5.3, 10.7):  # beside the beam's head, up into its pin
        m.pipe([(WELL, 31, z), (WELL, PIVOT[1], z)], 0.4, "dark")
    m.box([WELL - 1.5, 29.4, 4.4], [WELL + 1.5, 31, 11.6], "red", 0.3)
    m.lathe(1, (WELL, 8), [(31, 1, "brass"), (32.4, 1, "brass_edge"), (32.6, 0.7, "pale"), (32.6, 0.5, "pale"), (34, 0.5, "pale"), (34, 0, None)])
    m.lathe(1, (WELL, 8), [(8.2, 0, "pale"), (8.2, 0.5, "pale"), (29.4, 0.5, None)])
    return m


def rods_in_hand():
    """Far shorter than in the machine: as items they would be thin lines."""
    m = Mesh()
    for z in (5, 10):
        m.box([7, 2, z], [9, 14, z + 1.6], "steel", 0.3)
        for y in (2, 14):
            m.rod(2, z - 0.3, z + 1.9, (8, y), 2, "dark")
            m.rod(2, z - 0.6, z + 2.2, (8, y), 0.9, "pale")
    return m


def pump_rod_in_hand():
    m = Mesh()
    m.lathe(1, (8, 8), [(0, 0, "pale"), (0, 0.9, "pale"), (15, 0.9, "pale"), (15, 0, None)])
    m.lathe(1, (8, 8), [(11.4, 1.6, "brass"), (13.2, 1.6, "brass_edge"), (13.5, 1.2, "brass"), (13.5, 0, None)])
    m.box([6, 9, 3.4], [10, 11.4, 12.6], "red", 0.4)
    for z in (5, 11):
        m.pipe([(8, 11, z), (8, 16, z)], 0.5, "dark")
    return m


def surveyor():
    m = Mesh()
    for sx in (-1, 1):
        for sz in (-1, 1):
            m.pipe([(8 + sx * 6.4, 0.6, 8 + sz * 6.4), (8 + sx * 4.6, 6.4, 8 + sz * 4.6)], 0.7, "steel")
            m.lathe(1, (8 + sx * 6.4, 8 + sz * 6.4), [(0, 1.4, "rubber"), (0.7, 1.4, "rubber_edge"), (1, 1, "rubber"), (1, 0, None)])
    m.box([2.8, 5.8, 2.8], [13.2, 6.8, 13.2], "steel", 0.3)
    m.box([3.4, 6.8, 4.2], [12.6, 11.2, 12.8], "engine", 0.6)
    m.box([3, 8.4, 4], [13, 9.2, 13.2], "dark", 0.2)
    m.box([4, 6.8, 2.4], [12, 8, 4.4], "dark", skip=("down",))  # the desk
    m.box([4.6, 8, 2.7], [7.4, 8.1, 4], "pale", 0, skip=("down",))
    m.panel("panel", "north", 4.1, 4.4, 9.3, 11.6, 11.0, uv=(0, 0, 16, 8))
    m.lathe(1, (8, 9), [(11.2, 2.4, "steel"), (12, 2.4, "steel_edge"), (12.3, 2.1, "steel"), (12.3, 0.8, "dark"), (13.6, 0.8, "dark"), (13.6, 0, None)])
    m.pipe([(11.4, 11, 11.4), (11.4, 15.6, 11.4)], 0.25, "pale")
    m.lathe(1, (11.4, 11.4), [(15.2, 0, "red"), (15.2, 0.5, "red"), (15.9, 0.5, "red"), (15.9, 0, None)])
    for z in (6, 11):
        m.bolt(1, 1, 11.2, (4.6, z), 0.5, 0.3, "dark")
    return m


def stamper():
    m = Mesh()
    m.lathe(1, (8, 8), [(1.6, 0, "dark"), (1.6, 3.6, "dark"), (2.4, 3.6, "dark_edge"), (2.7, 3.3, "steel"), (2.7, 1.5, "steel"), (3.4, 1.1, "pale"), (7, 1.1, None)])
    return m


def main():
    pictures = {"block/oil_seep": seep(1), "block/oil_seep_2": seep(2), "block/oil_seep_side": seep_side(), "gui/sprites/app/survey": app_icon()}
    for name, img in pictures.items():
        path = ASSETS / f"textures/{name}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path)
    app_icon().resize((128, 128), Image.NEAREST).save(ASSETS / "icon.png")

    base = frame()
    shapes = {"pumpjack_frame": base, "wellhead": wellhead(), "pump_gearbox": gearbox(), "pump_crank": crank(), "electric_motor": motor(False), "heavy_electric_motor": motor(True), "support_tower": tower(),
              "walking_beam": beam(), "connecting_rods": connecting_rods(), "pump_rod": pump_rod(), "oil_surveyor": surveyor(), "oil_surveyor_stamper": stamper(),
              "connecting_rods_item": rods_in_hand(), "pump_rod_item": pump_rod_in_hand()}
    still = ("wellhead", "pump_gearbox", "electric_motor", "heavy_electric_motor", "support_tower")
    alone = ("pump_crank", "walking_beam", "connecting_rods", "pump_rod", "oil_surveyor_stamper")  # near and far shapes are in one file: no shadows on each other
    with ProcessPoolExecutor(max(1, min(6, (os.cpu_count() or 2) // 2))) as pool:
        todo = {n: s for n, s in shapes.items() if n not in alone}
        shapes |= dict(zip(todo, pool.map(shadowed, todo.values(), [[base] if n in still else [] for n in todo])))
    for name, mesh in shapes.items():
        mesh.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_oil.py")

    def model(name):
        return {"model": f"nextech_oil:machine_part/{name}"}
    for name in ("wellhead", "pump_gearbox", "electric_motor", "heavy_electric_motor", "support_tower", "walking_beam", "connecting_rods", "pump_rod", "oil_surveyor"):
        held = name + "_item" if name + "_item" in shapes else name
        write(ASSETS / f"models/item/{name}.json", {"display": display(shapes[held]), "textures": {"particle": "nextech:block/kit_steel"}})
        write(ASSETS / f"items/{name}.json", {"model": {"type": "minecraft:special", "base": f"nextech_oil:item/{name}", "model": {"type": "nextech:machine_part", **model(held)}}})
    for block in ("pumpjack", "oil_surveyor"):
        write(ASSETS / f"blockstates/{block}.json", {"variants": {"": {"fabric:type": "nextech:machine_kit", "particle": "nextech:block/kit_steel"}}})
    write(ASSETS / "items/crude_oil_bucket.json", {"model": {"type": "minecraft:model", "model": "nextech:item/fluid_bucket", "tints": [
        {"type": "minecraft:constant", "value": 0xFFFFFF}, {"type": "minecraft:constant", "value": 0x2A1D12}]}})  # as in NexTechOil
    for name, top in (("oil_seep", "oil_seep"), ("oil_seep_2", "oil_seep_2")):
        faces = {s: {"texture": "#side", "uv": [0, 2, 16, 16], "cullface": s} for s in ("north", "south", "west", "east")}
        write(ASSETS / f"models/block/{name}.json", {"parent": "minecraft:block/block", "textures": {"top": f"nextech_oil:block/{top}", "side": "nextech_oil:block/oil_seep_side", "particle": f"nextech_oil:block/{top}"},
              "elements": [{"from": [0, 0, 0], "to": [16, 14, 16], "faces": {**faces, "up": {"texture": "#top", "uv": [0, 0, 16, 16]}, "down": {"texture": "#side", "uv": [0, 6, 16, 16], "cullface": "down"}}}]})
    write(ASSETS / "blockstates/oil_seep.json", {"variants": {"": [{"model": f"nextech_oil:block/{n}", "y": y} for n in ("oil_seep", "oil_seep_2") for y in (0, 90, 180, 270)]}})
    write(ASSETS / "items/oil_seep.json", {"model": {"type": "minecraft:model", "model": "nextech_oil:block/oil_seep"}})

    strokes, mid = 0.35, [*PIVOT, 8]
    turning = dict(model("pump_crank"), axis="z", pivot=[*CRANK, 8], turns=strokes)
    rocking = dict(model("walking_beam"), axis="z", pivot=mid, turns=strokes, swing=round(-SWING, 3))
    joining = dict(model("connecting_rods"), axis="z", pivot=[CRANK[0], PIVOT[1], 8], turns=strokes, swing=round(math.degrees(math.asin(PIN / ROD)), 3), phase=0.25, slide=[0, PIN, 0])
    lifting = dict(model("pump_rod"), axis="z", pivot=[WELL, 30, 8], turns=strokes, slide=[0, round(-HEAD * math.sin(math.radians(SWING)), 3), 0])

    def part(item, stats=None, **more):
        return {"item": f"nextech_oil:{item}", **more, **({"stats": stats} if stats else {})}

    def step(name, parts, way, sound, fasten="bolts"):
        return {"id": name, "parts": parts, "from": way, "sound": "minecraft:" + sound, "fasten": fasten}
    write(DATA / "nextech/build_plan/pumpjack.json", {
        "text": "Lifts crude oil out of the field below its wellhead: up to 10 mB/t, or 20 mB/t with the better motor.",
        "frame": [model("pumpjack_frame")],
        "steps": [
            step("wellhead", [part("wellhead", models=[model("wellhead")])], [0, 14, 0], "block.anvil.land", "pipes"),
            step("gearbox", [part("pump_gearbox", models=[model("pump_gearbox")], moving=[turning])], [0, 14, 0], "block.anvil.land"),
            step("motor", [part("electric_motor", {"crude_oil": 10, "power": 128}, models=[model("electric_motor")]),
                           part("heavy_electric_motor", {"crude_oil": 20, "power": 256}, models=[model("heavy_electric_motor")])], [-10, 6, 0], "block.anvil.land", "wires"),
            step("tower", [part("support_tower", models=[model("support_tower")])], [0, 14, 0], "block.metal.place"),
            step("beam", [part("walking_beam", moving=[rocking])], [0, 14, 0], "block.anvil.land"),
            step("rods", [part("connecting_rods", moving=[joining])], [0, 0, -12], "block.metal.place"),
            step("pump_rod", [part("pump_rod", moving=[lifting])], [0, 14, 0], "block.metal.place"),
        ],
        "running": {"sound": "minecraft:block.piston.contract", "every": 57, "volume": 0.22, "pitch": 0.5},
        "notes": [{"text": "Build it so that the marked block with the wellhead is above an oil field. An Oil Surveyor finds one.", "cell": [4, 0, 0]},
                  {"text": "It presses the oil into a pipe or tank at a free side of the same block.", "cell": [4, 0, 0]},
                  {"text": "All pumpjacks on a field share what it gives. A field gets weaker, but never runs dry."}]})
    write(DATA / "nextech/build_plan/oil_surveyor.json", {
        "frame": [model("oil_surveyor")], "steps": [], "moving": [dict(model("oil_surveyor_stamper"), axis="y", pivot=[8, 0, 8], turns=1.5, slide=[0, 1.5, 0])],
        "running": {"sound": "minecraft:block.piston.extend", "every": 13, "volume": 0.18, "pitch": 0.55}})

    def recipe(result, pattern, count=1, **key):
        names = {"I": "minecraft:iron_ingot", "B": "minecraft:iron_block", "N": "minecraft:iron_nugget", "P": "nextech:metal_pipe", "C": "nextech:copper_cable", "R": "minecraft:redstone"} | key
        used = {c for row in pattern for c in row if c != " "}
        write(DATA / f"recipe/{result}.json", {"type": "minecraft:crafting_shaped", "category": "redstone", "pattern": pattern,
                                                "key": {c: names[c] for c in sorted(used)}, "result": {"id": f"nextech_oil:{result}", "count": count}})
    recipe("oil_surveyor", ["RGR", "ICI", "IOI"], G="minecraft:glass_pane", O="minecraft:piston", C="minecraft:copper_ingot")
    recipe("wellhead", [" L ", "PBP", " P "], L="minecraft:lever")
    recipe("pump_gearbox", ["NIN", "IBI", "NIN"])
    recipe("electric_motor", ["ICI", "CRC", "III"])
    recipe("heavy_electric_motor", ["CDC", "CEC", "CDC"], C="nextech:reinforced_cable", D="minecraft:diamond", E="nextech_oil:electric_motor")
    recipe("support_tower", [" I ", "I I", "I I"])
    recipe("walking_beam", ["IIB"])
    recipe("connecting_rods", ["I I", "I I", "N N"])
    recipe("pump_rod", ["H", "I", "I"], H="minecraft:iron_chain")
    write(DATA / "tags/dimension_type/has_oil.json", {"values": ["minecraft:overworld", "minecraft:overworld_caves"]})
    write(DATA / "tags/block/seep_replaceable.json", {"values": ["#minecraft:dirt", "#minecraft:sand", "#minecraft:base_stone_overworld", "#minecraft:terracotta", "minecraft:gravel", "minecraft:snow_block"]})
    write(DATA / "worldgen/configured_feature/oil_seep.json", {"type": "nextech_oil:oil_seep", "config": {}})
    write(DATA / "worldgen/placed_feature/oil_seep.json", {"feature": "nextech_oil:oil_seep", "placement": []})
    write(DATA / "loot_table/blocks/oil_seep.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "minecraft:dirt"}],
                                                                                           "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    for tool, block in (("pickaxe", ["pumpjack", "oil_surveyor"]), ("shovel", ["oil_seep"])):
        write(RES / f"data/minecraft/tags/block/mineable/{tool}.json", {"values": [f"nextech_oil:{b}" for b in block]})
    write(RES / "data/c/tags/fluid/crude_oil.json", {"values": ["nextech_oil:crude_oil"]})
    names = {"block.nextech_oil.pumpjack": "Pumpjack", "block.nextech_oil.oil_surveyor": "Oil Surveyor", "block.nextech_oil.oil_seep": "Oil Seep", "fluid.nextech_oil.crude_oil": "Crude Oil",
             "item.nextech_oil.crude_oil_bucket": "Bucket of Crude Oil", "item.nextech_oil.wellhead": "Wellhead", "item.nextech_oil.pump_gearbox": "Pump Gearbox", "item.nextech_oil.electric_motor": "Electric Motor",
             "item.nextech_oil.heavy_electric_motor": "Heavy Electric Motor", "item.nextech_oil.support_tower": "Support Tower", "item.nextech_oil.walking_beam": "Walking Beam",
             "item.nextech_oil.connecting_rods": "Connecting Rods", "item.nextech_oil.pump_rod": "Pump Rod", "machine_stat.crude_oil": "Crude oil: up to %s mB/t", "machine_stat.power": "Takes: %s FE/t"}
    write(ASSETS / "lang/en_us.json", names)
    print("faces:", ", ".join(f"{name} {len(mesh.faces)}" for name, mesh in shapes.items()))


if __name__ == "__main__":
    main()
