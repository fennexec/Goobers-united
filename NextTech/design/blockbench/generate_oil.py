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
import refinery_shapes as refinery
from kit_plan import ANVIL, Plan, TABLE
from generate_app_icons import mask, tile
from generate_diesel import TEXTURES as KIT_TEXTURES, TONES, cloud, display, shadowed, write
from kit_mesh import Mesh
from nextech_style import AMBER, AMBER_HI, G0, ROOT, canvas

RES = ROOT / "nextech-oil/src/main/resources"
ASSETS, DATA, OIL = RES / "assets/nextech_oil", RES / "data/nextech_oil", (42, 29, 18, 255)

# name and colour; the colours are in NexTechOil too
FLUIDS = {"crude_oil": ("Crude Oil", 0x2A1D12), "petrol": ("Petrol", 0xD8604E), "bitumen": ("Bitumen", 0x17151A)}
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


def asphalt():
    """Small stones in black, nearly even."""
    noise, dice = cloud("asphalt", 8), random.Random("asphalt stones")
    img = canvas((44, 45, 49, 255))
    for y in range(16):
        for x in range(16):
            v = 0.4 * noise[y][x] + 0.6 * dice.random()
            img.putpixel((x, y), (36, 37, 41, 255) if v < 0.36 else (53, 54, 59, 255) if v > 0.66 else (72, 73, 78, 255) if v > 0.6 and dice.random() < 0.3 else (44, 45, 49, 255))
    return img


def bitumen_lump():
    img = canvas((0, 0, 0, 0))
    rows = {4: (6, 10), 5: (4, 12), 6: (3, 13), 7: (3, 13), 8: (2, 14), 9: (2, 14), 10: (2, 14), 11: (3, 13), 12: (5, 11)}
    for y, (a, b) in rows.items():
        for x in range(a, b):
            edge = y in (4, 12) or x in (a, b - 1)
            img.putpixel((x, y), (12, 11, 14, 255) if edge else (30, 28, 34, 255) if y > 7 else (42, 40, 48, 255))
    for x, y, c in ((6, 6, 120), (7, 6, 150), (5, 7, 96), (10, 8, 70), (8, 5, 90)):
        img.putpixel((x, y), (c, c, c + 12, 255))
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


def casing():
    m = Mesh()
    w = WELL
    m.box([w - 5.5, 0.8, 2.5], [w + 5.5, 2.4, 13.5], "dark")
    m.box([w - 3.5, 2.4, 4.5], [w + 3.5, 11.5, 11.5], "steel", skip=("up", "down"))
    m.box([w - 5, 11.5, 3], [w + 5, 13, 13], "steel")
    for turn in (0, 90, 270):
        m.join(refinery.connection(turn, w, 8))
    return m


def valve():
    m = Mesh()
    w = WELL
    m.box([w - 3, 13, 5], [w + 3, 17, 11], "red", skip=("down",))
    m.box([w - 2, 17, 6], [w + 2, 20, 10], "brass", skip=("down",))
    m.box([w - 1, 20, 7], [w + 1, 21, 9], "dark", 0.2, skip=("down",))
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
    m.lathe(1, (22, 8), [(24.4, 1.4, "dark"), (25, 1.4, "dark_edge"), (25.3, 1.1, "dark"), (25.3, 0, None)])
    return m


def bearings():
    m = Mesh()
    for s in (-1, 1):
        a = [(4.95, 0, "steel"), (4.95, 3.2, "steel_edge"), (5.4, 3.4, None)] if s < 0 else [(10.6, 3.4, "steel"), (11.05, 3.2, "steel_edge"), (11.05, 0, None)]
        m.lathe(2, CRANK, a)
    m.lathe(2, (17.4, 13.4), [(4.8, 0, "pale"), (4.8, 1, "pale_edge"), (5.1, 1.2, "pale"), (5.5, 1.2, None)])
    return m


def belt():
    """The belt runs in a guard from the motor up to the gearbox."""
    m = Mesh().box([5.6, 6.2, 5.6], [18, 10.4, 8], "dark", 0.5).box([6.6, 7, 5.3], [17, 9.6, 5.7], "hazard", 0.12, skip=("south",), edge="dark_edge")
    return m.turned(2, 28, (6, 8.4, 0))


def crank(weights):
    """The arms, or the weights on them; both turn together."""
    m = Mesh()
    for group in ("far", "near"):
        m.group = group
        for z1, z2 in ((3.5, 4.8), (11.2, 12.5)):
            if weights:
                m.box([10.5, 13.5, z1 - 0.4], [19, 20.5, z2 + 0.4], "red")
                m.box([12, 12, z1 - 0.4], [18, 13.5, z2 + 0.4], "red", skip=("up",)).box([12, 20.5, z1 - 0.4], [18, 22, z2 + 0.4], "red", skip=("down",))
            else:
                m.box([12, 15.2, z1], [29.8, 18.8, z2], "steel", 0.3)
        if weights and group == "near":
            for z, s in ((3.1, -1), (12.9, 1)):
                for x in (13, 16.6):
                    for y in (14.4, 19.6):
                        m.bolt(2, s, z, (x, y), 0.7, 0.35, "dark")
        if not weights:
            m.rod(2, 3.2, 12.8, CRANK, 1.5, "pale")
            for z1, z2 in ((1.7, 4.8), (11.2, 14.3)):
                m.rod(2, z1, z2, (CRANK[0] + PIN, CRANK[1]), 0.8, "pale")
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
    if heavy:
        m.lathe(2, c, [(10.2, r - 0.4, "hazard"), (10.2, r + 0.3, "hazard"), (11.2, r + 0.3, "hazard"), (11.2, r - 0.4, None)])
    return m


LEGS = {(sx, sz): ((PIVOT[0] + sx * 7.4, 3, 2.8 if sz < 0 else 13.2), (PIVOT[0] + sx * 1.6, 44, 8 + sz * 3)) for sx in (-1, 1) for sz in (-1, 1)}


def on_leg(leg, y):
    a, b = LEGS[leg]
    t = (y - a[1]) / (b[1] - a[1])
    return tuple(p + (q - p) * t for p, q in zip(a, b))


def legs():
    m = Mesh()
    for a, b in LEGS.values():
        m.pipe([a, b], 0.95, "steel")
        m.box([a[0] - 1.8, 3, a[2] - 1.4], [a[0] + 1.8, 3.7, a[2] + 1.4], "dark", 0.2)
    return m


def braces():
    m = Mesh()
    for y in (16, 30):
        for a, b in (((-1, -1), (1, -1)), ((-1, 1), (1, 1)), ((-1, -1), (-1, 1)), ((1, -1), (1, 1))):
            m.pipe([on_leg(a, y), on_leg(b, y)], 0.55, "steel")
    for s in (-1, 1):  # crossed braces at front and back
        m.pipe([on_leg((-1, s), 4.5), on_leg((1, s), 16)], 0.4, "pale")
        m.pipe([on_leg((1, s), 4.5), on_leg((-1, s), 16)], 0.4, "pale")
    for y in range(6, 43, 3):  # the ladder, on the side of the well
        a, b = on_leg((1, -1), y), on_leg((1, 1), y)
        half = min(2, (b[2] - a[2]) / 2)
        m.pipe([(a[0] + 0.6, y, 8 - half), (a[0] + 0.6, y, 8 + half)], 0.25, "pale")
    return m


def saddle():
    m = Mesh()
    px, _ = PIVOT
    m.box([px - 3.4, 42.6, 4], [px + 3.4, 44.4, 12], "steel", 0.35)
    for z in (4.2, 10.2):
        m.box([px - 3, 44.4, z], [px + 3, 47, z + 1.6], "steel", 0.25, skip=("down",)).box([px - 2, 47, z], [px + 2, 50, z + 1.6], "steel", 0.25, skip=("down",))
    m.rod(2, 3.8, 12.2, PIVOT, 1.1, "brass")
    return m


def beam(head_only):
    """The beam, or the horse head at its front; both rock together."""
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
        if head_only:
            for a, c, y1, y2 in head:
                m.box([a, y1, 6], [c, y2, 10], "engine", b)
            # The pin the cables hang on. It goes a little sideways as the beam rocks, the cables do not: its ends are wide enough to hide that.
            for z in (4.6, 10):
                m.box([WELL - 1.9, py - 1.9, z], [WELL + 1.9, py + 1.9, z + 1.4], "dark", b)
            if near:
                m.box([x2 + 1, py - 4, 5.7], [x2 + 5.5, py + 4, 10.3], "hazard", 0, skip=("up", "down"))
            continue
        m.box([x1, py + 1.9, 6.2], [x2, py + 2.7, 9.8], "engine", b)
        m.box([x1, py - 2.7, 6.2], [x2, py - 1.9, 9.8], "engine", b)
        m.box([x1 + 0.2, py - 1.9, 7.4], [x2, py + 1.9, 8.6], "engine", 0, skip=("up", "down"))
        m.rod(2, 1.6, 14.4, (CRANK[0], py), 0.9, "pale")
        if near:
            for x in (30, 38, 50, 57):  # ribs
                m.box([x, py - 1.9, 6.6], [x + 0.7, py + 1.9, 9.4], "engine", 0, skip=("up", "down"))
            m.box([px - 2.2, py - 3.1, 6], [px + 2.2, py - 2.5, 10], "dark", 0.15)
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


def pumpjack_plan():
    p = Plan("nextech_oil", "pumpjack")
    w, (px, py) = WELL, PIVOT
    strokes, mid = 0.35, [*PIVOT, 8]

    def moving(name, mesh, **more):
        return dict(p.model(name, mesh, True), axis="z", turns=strokes, **more)
    turning = {"pivot": [*CRANK, 8]}
    rocking = {"pivot": mid, "swing": round(-SWING, 3)}
    p.piece("casing", "Well Casing", {"plate": 4, "pipe": 3, "bolts": 4}, casing(), p.bolts("up", *[(w + a, 2.4, z) for z in (3.5, 12.5) for a in (-4.5, 4.5)]), sound=ANVIL)
    p.piece("valve", "Well Valve", {"plate": 2, "copper": 2, "rod": 1}, valve(), p.bolts("up", (w - 4, 13, 4), (w + 4, 13, 4)))
    p.piece("gearbox", "Gearbox Housing", {"plate": 8, "bolts": 4}, gearbox(), p.bolts("north", (15.4, 10.5, 5.1), (28.6, 10.5, 5.1), (15.4, 19.1, 5.1), (28.6, 19.1, 5.1)), sound=ANVIL)
    p.piece("bearings", "Bearings", {"copper": 2, "rod": 1}, bearings(), p.hammer("north", (22, 17, 4.9), (17.4, 13.4, 4.8)), way=(0, 0, -8))
    p.step("crank", p.part("Crank Arms", {"rod": 4, "plate": 2}, moving=[moving("crank", crank(False), **turning)]), p.bolts("north", (22, 17, 3.2), (28, 17, 3.4)), way=(0, 0, -10))
    p.step("weights", p.part("Counterweights", {"block": 1, "bolts": 2}, moving=[moving("weights", crank(True), **turning)]), p.hammer("north", (13, 17, 3), (16.6, 17, 3)), way=(-10, 0, 0), sound=ANVIL)
    p.step("motor", [p.part("Electric Motor", {"coil": 2, "plate": 2, "wire": 2}, [p.model("motor", motor(False))], stats={"crude_oil": 10, "power": 128}),
                     p.part("Heavy Electric Motor", {"heavy_coil": 1, "plate": 2, "wire": 2}, [p.model("heavy_motor", motor(True))], stats={"crude_oil": 20, "power": 256}, id="heavy")],
           p.wires("north", [(2.8, 4.4, 9.8), (2.8, 13, 9.8), (3.7, 13, 9.8)], [(1.4, 3, 11.4), (1.4, 14, 11.4), (3.7, 14, 11.4)], texture="rubber"), way=(-10, 6, 0), sound=ANVIL)
    p.piece("belt", "Drive Belt", {"hose": 1, "plate": 2}, belt(), p.bolts("north", (8.6, 9.8, 5.3), (13.6, 12.4, 5.3)), way=(0, 0, -10))
    p.piece("legs", "Tower Legs", {"rod": 6, "bolts": 4}, legs(), p.bolts("up", *[(a[0] + sx * 1.2, 3.7, a[2]) for (sx, _), (a, _) in LEGS.items()]), sound=ANVIL)
    a, b, c, d = [on_leg(*q) for q in (((-1, -1), 16), ((1, -1), 16), ((-1, -1), 30), ((1, -1), 30))]
    p.piece("braces", "Tower Braces", {"rod": 6}, braces(), p.joints("north", (a, b), (c, d), kind="weld"))
    p.piece("saddle", "Saddle", {"plate": 3, "rod": 1}, saddle(), p.hammer("north", (px - 2.4, 45, 4.2), (px + 2.4, 45, 4.2)))
    p.step("beam", p.part("Walking Beam", {"plate": 8, "bolts": 4}, moving=[moving("beam", beam(False), **rocking)]), p.bolts("north", (px - 1.2, py, 7), (px + 1.2, py, 7)), sound=ANVIL)
    p.step("head", p.part("Horse Head", {"plate": 6}, moving=[moving("head", beam(True), **rocking)]), p.joints("north", ((w - 6.4, py + 5, 5.8), (w - 6.4, py - 5, 5.8)), kind="weld"), way=(10, 0, 0), sound=ANVIL)
    p.step("rods", p.part("Connecting Rods", {"rod": 4, "bolts": 2}, moving=[moving("rods", connecting_rods(), pivot=[CRANK[0], PIVOT[1], 8], swing=round(math.degrees(math.asin(PIN / ROD)), 3), phase=0.25, slide=[0, PIN, 0])]),
           p.bolts("north", (CRANK[0], CRANK[1], 1.8), (CRANK[0], PIVOT[1], 1.8)), way=(0, 0, -12))
    p.step("pump_rod", p.part("Pump Rod", {"rod": 3, "chain": 1}, moving=[moving("pump_rod", pump_rod(), pivot=[WELL, 30, 8], slide=[0, round(-HEAD * math.sin(math.radians(SWING)), 3), 0])]),
           p.joints("north", ((w, 33, 5.2), (w, 42, 4.6)), kind="pipes"))
    p.step("controls", p.part("Pump Controls", {"board": 1, "glass": 1, "wire": 2}, [p.model("controls", controls())]), p.wires("north", [(33, 3.2, 3), (33, 3.2, 1.6), (33, 9, 1.6)]), way=(0, 0, -12), sound=TABLE)
    return p


def controls():
    m = Mesh()
    m.box([31.4, 3, 3.4], [32.6, 14, 4.4], "steel", 0.15, skip=("down",)).box([37.4, 3, 3.4], [38.6, 14, 4.4], "steel", 0.15, skip=("down",))
    m.box([30.6, 8.6, 2], [39.4, 15.4, 4.4], "dark", 0.35)
    m.panel("panel", "north", 1.95, 31.2, 9.8, 38.8, 14.4, uv=(0, 0, 16, 8))
    return m


def heavy_burner():
    m = Mesh()
    m.box([3, 5, 3], [13, 9, 13], "dark", 0.3)
    m.panel("lit", "north", 2.95, 4.5, 6, 11.5, 8, uv=(9, 9, 15, 15))
    for y in (9.4, 11, 12.6):
        m.box([3.4, y, 3.4], [12.6, y + 1, 12.6], "copper", 0.2)
    m.box([4, 3, 4], [12, 5, 12], "red", 0.3)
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
    pictures = {"block/oil_seep": seep(1), "block/oil_seep_2": seep(2), "block/oil_seep_side": seep_side(), "gui/sprites/app/survey": app_icon(),
                "block/asphalt": asphalt(), "item/bitumen_lump": bitumen_lump()}
    for name, img in pictures.items():
        path = ASSETS / f"textures/{name}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path)
    app_icon().resize((128, 128), Image.NEAREST).save(ASSETS / "icon.png")

    base, plans = frame(), (pumpjack_plan(), refinery.plan())
    shapes = {"pumpjack_frame": base, "refinery_frame": refinery.frame(), "oil_surveyor": surveyor(), "oil_surveyor_stamper": stamper(), "heavy_burner": heavy_burner(), **plans[0].shapes, **plans[1].shapes}
    # near and far shapes are in one file: no shadows on each other
    alone = {"oil_surveyor_stamper"} | plans[0].alone | plans[1].alone
    under = {n: base if n.startswith("pumpjack_") else shapes["refinery_frame"] for q in plans for n in q.shapes}
    with ProcessPoolExecutor(max(1, min(6, (os.cpu_count() or 2) // 2))) as pool:
        todo = {n: s for n, s in shapes.items() if n not in alone}
        shapes |= dict(zip(todo, pool.map(shadowed, todo.values(), [[under[n]] if n in under else [] for n in todo])))
    for name, mesh in shapes.items():
        mesh.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, "Written by design/blockbench/generate_oil.py")

    def model(name):
        return {"model": f"nextech_oil:machine_part/{name}"}
    for name in ("oil_surveyor", "heavy_burner"):
        write(ASSETS / f"models/item/{name}.json", {"display": display(shapes[name]), "textures": {"particle": "nextech:block/kit_steel"}})
        write(ASSETS / f"items/{name}.json", {"model": {"type": "minecraft:special", "base": f"nextech_oil:item/{name}", "model": {"type": "nextech:machine_part", **model(name)}}})
    for block in ("pumpjack", "oil_surveyor", "refinery"):
        write(ASSETS / f"blockstates/{block}.json", {"variants": {"": {"fabric:type": "nextech:machine_kit", "particle": "nextech:block/kit_steel"}}})
    for fluid, (_, colour) in FLUIDS.items():
        write(ASSETS / f"items/{fluid}_bucket.json", {"model": {"type": "minecraft:model", "model": "nextech:item/fluid_bucket", "tints": [
            {"type": "minecraft:constant", "value": 0xFFFFFF}, {"type": "minecraft:constant", "value": colour}]}})
    write(ASSETS / "models/item/bitumen_lump.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "nextech_oil:item/bitumen_lump"}})
    write(ASSETS / "items/bitumen_lump.json", {"model": {"type": "minecraft:model", "model": "nextech_oil:item/bitumen_lump"}})
    write(ASSETS / "models/block/asphalt.json", {"parent": "minecraft:block/cube_all", "textures": {"all": "nextech_oil:block/asphalt"}})
    write(ASSETS / "blockstates/asphalt.json", {"variants": {"": [{"model": "nextech_oil:block/asphalt", "y": y} for y in (0, 90, 180, 270)]}})
    write(ASSETS / "items/asphalt.json", {"model": {"type": "minecraft:model", "model": "nextech_oil:block/asphalt"}})
    for name, top in (("oil_seep", "oil_seep"), ("oil_seep_2", "oil_seep_2")):
        faces = {s: {"texture": "#side", "uv": [0, 2, 16, 16], "cullface": s} for s in ("north", "south", "west", "east")}
        write(ASSETS / f"models/block/{name}.json", {"parent": "minecraft:block/block", "textures": {"top": f"nextech_oil:block/{top}", "side": "nextech_oil:block/oil_seep_side", "particle": f"nextech_oil:block/{top}"},
              "elements": [{"from": [0, 0, 0], "to": [16, 14, 16], "faces": {**faces, "up": {"texture": "#top", "uv": [0, 0, 16, 16]}, "down": {"texture": "#side", "uv": [0, 6, 16, 16], "cullface": "down"}}}]})
    write(ASSETS / "blockstates/oil_seep.json", {"variants": {"": [{"model": f"nextech_oil:block/{n}", "y": y} for n in ("oil_seep", "oil_seep_2") for y in (0, 90, 180, 270)]}})
    write(ASSETS / "items/oil_seep.json", {"model": {"type": "minecraft:model", "model": "nextech_oil:block/oil_seep"}})

    write(DATA / "nextech/build_plan/pumpjack.json", {
        "text": "Lifts crude oil out of the field below its wellhead: up to 10 mB/t, or 20 mB/t with the better motor.",
        "frame": [model("pumpjack_frame")],
        "steps": plans[0].steps,
        "running": {"sound": "minecraft:block.piston.contract", "every": 57, "volume": 0.22, "pitch": 0.5},
        "notes": [{"text": "Build it so that the marked block with the wellhead is above an oil field. An Oil Surveyor finds one.", "cell": [4, 0, 0]},
                  {"text": "It presses the oil into a pipe or tank at a free side of the same block.", "cell": [4, 0, 0]},
                  {"text": "All pumpjacks on a field share what it gives. A field gets weaker, but never runs dry."}]})
    write(DATA / "nextech/build_plan/refinery.json", {
        "text": "Makes diesel, petrol and bitumen from crude oil: up to 20 mB/t, or 40 mB/t with the better burner.",
        "frame": [model("refinery_frame")],
        "steps": plans[1].steps,
        "running": {"sound": "minecraft:block.fire.ambient", "every": 40, "volume": 0.4, "pitch": 0.7},
        "notes": [{"text": "Crude oil goes in at any block that has no connection of its own, such as this one.", "cell": [3, 0, 0]},
                  {"text": "Half becomes diesel. It comes out at the back, at the yellow mark.", "cell": [1, 0, 1]},
                  {"text": "Petrol comes out at the back too, at the red mark.", "cell": [3, 0, 1]},
                  {"text": "Bitumen comes out at the right end, at the black mark. A Bottler makes lumps of it, for asphalt.", "cell": [0, 0, 1]},
                  {"text": "Petrol and bitumen that nobody takes burn in the flare. Only a full diesel tank stops the refinery."}]})
    write(DATA / "nextech/build_plan/oil_surveyor.json", {
        "frame": [model("oil_surveyor")], "steps": [], "moving": [dict(model("oil_surveyor_stamper"), axis="y", pivot=[8, 0, 8], turns=1.5, slide=[0, 1.5, 0])],
        "running": {"sound": "minecraft:block.piston.extend", "every": 13, "volume": 0.18, "pitch": 0.55}})

    def recipe(result, pattern, count=1, **key):
        names = {"I": "minecraft:iron_ingot", "B": "minecraft:iron_block", "N": "minecraft:iron_nugget", "P": "nextech:metal_pipe", "C": "nextech:copper_cable", "R": "minecraft:redstone"} | key
        used = {c for row in pattern for c in row if c != " "}
        write(DATA / f"recipe/{result}.json", {"type": "minecraft:crafting_shaped", "category": "redstone", "pattern": pattern,
                                                "key": {c: names[c] for c in sorted(used)}, "result": {"id": f"nextech_oil:{result}", "count": count}})
    recipe("oil_surveyor", ["RGR", "ICI", "IOI"], G="minecraft:glass_pane", O="minecraft:piston", C="minecraft:copper_ingot")
    recipe("heavy_burner", ["DGD", "HBH", "PPP"], D="minecraft:diamond", G="minecraft:gold_ingot", H="nextech:heavy_coil", B="minecraft:blast_furnace", P="#c:plates/copper")
    recipe("asphalt", ["SGS", "GLG", "SGS"], 8, S="minecraft:sand", G="minecraft:gravel", L="nextech_oil:bitumen_lump")
    write(DATA / "recipe/bottling/bitumen_lump.json", {"type": "nextech:bottling", "fluid": {"id": "nextech_oil:bitumen", "amount": 250}, "result": {"id": "nextech_oil:bitumen_lump", "count": 1}, "energy": 2560})
    write(DATA / "tags/dimension_type/has_oil.json", {"values": ["minecraft:overworld", "minecraft:overworld_caves"]})
    write(DATA / "tags/block/seep_replaceable.json", {"values": ["#minecraft:dirt", "#minecraft:sand", "#minecraft:base_stone_overworld", "#minecraft:terracotta", "minecraft:gravel", "minecraft:snow_block"]})
    write(DATA / "worldgen/configured_feature/oil_seep.json", {"type": "nextech_oil:oil_seep", "config": {}})
    write(DATA / "worldgen/placed_feature/oil_seep.json", {"feature": "nextech_oil:oil_seep", "placement": []})
    write(DATA / "loot_table/blocks/oil_seep.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "minecraft:dirt"}],
                                                                                           "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    write(DATA / "loot_table/blocks/asphalt.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "nextech_oil:asphalt"}],
                                                                                         "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    for tool, block in (("pickaxe", ["pumpjack", "oil_surveyor", "refinery", "asphalt"]), ("shovel", ["oil_seep"])):
        write(RES / f"data/minecraft/tags/block/mineable/{tool}.json", {"values": [f"nextech_oil:{b}" for b in block]})
    for tag, fluid in (("crude_oil", "crude_oil"), ("gasoline", "petrol"), ("bitumen", "bitumen")):
        write(RES / f"data/c/tags/fluid/{tag}.json", {"values": [f"nextech_oil:{fluid}"]})
    names = {"block.nextech_oil.pumpjack": "Pumpjack", "block.nextech_oil.oil_surveyor": "Oil Surveyor", "block.nextech_oil.oil_seep": "Oil Seep",
             "block.nextech_oil.refinery": "Refinery", "block.nextech_oil.asphalt": "Asphalt", "item.nextech_oil.bitumen_lump": "Lump of Bitumen", "item.nextech_oil.heavy_burner": "Heavy Burner", "machine_stat.crude_oil": "Crude oil: up to %s mB/t", "machine_stat.power": "Takes: %s FE/t"}
    for fluid, (name, _) in FLUIDS.items():
        names |= {f"fluid.nextech_oil.{fluid}": name, f"item.nextech_oil.{fluid}_bucket": f"Bucket of {name}"}
    write(ASSETS / "lang/en_us.json", names)
    for q in plans:
        print(q.name, "takes:", q.totals())
    print("faces:", ", ".join(f"{name} {len(mesh.faces)}" for name, mesh in shapes.items()))


if __name__ == "__main__":
    main()
