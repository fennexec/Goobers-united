"""The Corvus, a 9 mm pistol of our own design, with its magazine and cartridges. Run in the bellum folder: python3 tools/corvus.py [preview folder]"""
import numpy as np
import math, sys, os
from geo import *

STEEL, FRAME, DARK, BRIGHT = "#535862", "#3d4048", "#202227", "#a9aeb4"
slide, frame, dark, bright = metal(STEEL), metal(FRAME, wear=0.26, sheen=0.2), metal(DARK, wear=0.8, sheen=0.35), metal(BRIGHT, 0.03, 0.12, 0.3)
walnut = wood("#8f5a36", "#552f1b")
hole = flat("#08090a", 0)
brass, copper = metal("#c99c47", 0.035, 0.2, 0.45), metal("#b9743f", 0.03, 0.15, 0.4)
white = flat("#eaf3da", 0)

FONT = {"C": "xxx x   x   x   xxx", "O": "xxx x x x x x x xxx", "R": "xxx x x xx  x x x x", "V": "x x x x x x x x  x ", "U": "x x x x x x x x xxx", "S": "xxx x   xxx   x xxx",
        "9": "xxx x x xxx   x xxx", "M": "x x xxx xxx x x x x", " ": "                   "}
def engraved(base, text, u0, v0):
    """Letters of 3 by 5 texels cut into the steel."""
    def paint(s):
        c = base(s)
        i, j = int(s.u / s.px) - u0, int(s.v / s.px) - v0
        if 0 <= j < 5 and i >= 0 and i // 4 < len(text) and i % 4 < 3 and FONT[text[i // 4]][j * 4 + i % 4] == "x":
            return shade(c, 1.9)
        return c
    return paint

RAVEN = ["....xx....", "...xxxx...", "..xxxxxxx.", "..xxxx....", ".xxxxxx...", "xxxxxxx...", "xxxxxx....", "..x.x....."]
def medallion(s):
    i, j = int(s.u / s.w * 10), int(s.v / s.h * 8)
    return shade("#1c1410", 1) if RAVEN[j][i] == "x" else shade("#d0a34c", 1.15 - 0.3 * s.v / s.h)

def grip_panel(s):
    """Walnut with a field of cut diamonds."""
    c = walnut(s)
    if s.name in ("east", "west") and s.edge > 4.2 and s.v > 33:
        a, b = int((s.u + s.v) / s.px) % 3, int((s.u - s.v + 300) / s.px) % 3
        return shade(c, 0.6 if a == 0 or b == 0 else 1.16)
    if s.name in ("east", "west") and 3.2 < s.edge <= 4.2 and s.v > 31: return shade(c, 0.66)
    return c

def ribbed(base, every, axis="u"):
    return lambda s: shade(base(s), 0.62 if int(getattr(s, axis) / s.px) % every == 0 else 1.08)

GRIP = dict(rot=(-15, 0, 0), pivot=(0, 0, 0))  # the grip leans back

def slide_outline(cut=False):
    """From behind. With the opening for the cases, or whole."""
    left = [(-9.2, 13, 0), (-13, 13, 1.2), (-13, 31.5, 4.5), (-8.2, 38.2, 2.4)]
    if cut: return rounded([(9.2, 13, 0), *left[:0], (13, 13, 1.2), (13, 22, 0.8), (9.6, 22, 0), (9.6, 17, 0), (-8.8, 17, 0), (-8.8, 33, 0), (-4.5, 38.2, 0), (-8.2, 38.2, 2.4), (-13, 31.5, 4.5), (-13, 13, 1.2)])
    return rounded([(13, 13, 1.2), (13, 31.5, 4.5), (8.2, 38.2, 2.4), (-8.2, 38.2, 2.4), (-13, 31.5, 4.5), (-13, 13, 1.2)])

def slant(z, wide, y0, y1, by):
    return [(z, y0), (z + wide, y0), (z + wide + by, y1), (z + by, y1)]

def gun():
    m = Model("corvus", 512, 0.9)
    # ---------------------------------------------------------------- frame: a profile from the side, as if milled
    m.bone("frame"); m.bone("grips", "frame"); m.now = "frame"
    m.extrude("frame", "x", rounded([(-137, 13, 0), (-137, 4.5, 5), (-126, 0.5, 6), (-66, 0.5, 3), (-60, -1.5, 4), (-22, -1.5, 3), (-14, -6, 5), (8, -8, 5), (24, 0, 7), (34, 5, 6), (47, 6.5, 3.2), (46.5, 11, 2.6), (34, 11.6, 4), (24, 13, 0)]), -12, 12, frame, bevel=2.6)
    for i in range(3):
        m.extrude("rail", "x", rounded([(-128 + i * 13, 1.2, 0), (-127.2 + i * 13, -2, 0.8), (-119.8 + i * 13, -2, 0.8), (-119 + i * 13, 1.2, 0)], 1), -9.2, 9.2, frame, bevel=0.9, steps=1)
    m.both("frame line", rounded([(-130, 8.2, 0.6), (-24, 8.2, 0.6), (-24, 9.6, 0.6), (-130, 9.6, 0.6)], 1), 11.9, 12.35, dark)
    m.extrude("hammer seat", "x", rounded([(20, 12, 0), (35, 11, 3), (33, 20, 4), (24, 23, 3), (20, 23, 0)]), -9.4, -5, frame, bevel=1)
    m.extrude("hammer seat", "x", rounded([(20, 12, 0), (35, 11, 3), (33, 20, 4), (24, 23, 3), (20, 23, 0)]), 5, 9.4, frame, bevel=1)
    # the grip: thicker where the palm lies
    core = rounded([(-10.5, -21, 7), (10.5, -21, 7), (12.5, -8, 6), (12.5, 14, 6), (9.5, 25, 8), (-9.5, 25, 8), (-12.5, 14, 6), (-12.5, -8, 6)])
    m.extrude("grip", "y", core, -94, 2, frame, bevels=(1.5, 0), caps=(True, False), rings=[(-90, 1, 1.02, 0, 0), (-78, 1, 0.99, 0, 0), (-58, 1, 1.05, 0, 0.6), (-38, 1, 1.09, 0, 1.2), (-20, 1, 1.0, 0, 0.4), (-6, 0.98, 0.92, 0, -1.4)], **GRIP)
    for i in range(13 if DETAIL == 1 else 0):  # cut across the front
        m.extrude("front rib", "y", rounded([(-6.5, -23.2, 1.2), (6.5, -23.2, 1.2), (7.5, -20, 0), (-7.5, -20, 0)], 1), -82 + i * 5.4, -79 + i * 5.4, dark, rings=[(-81.9 + i * 5.4, 1, 1, 0, -0.4 - 1.4 * math.sin(max(0, i - 2) / 10 * math.pi))], bevel=0.5, steps=1, **GRIP)
    m.extrude("grip foot", "y", rounded([(-13, -23, 7), (13, -23, 7), (13.6, 26, 7), (-13.6, 26, 7)]), -96, -90.5, frame, bevel=1.8, **GRIP)
    m.now = "grips"
    panel = rounded([(-16, -4, 4), (-15, -30, 9), (-17, -60, 9), (-16.5, -88, 5), (20, -88, 5), (21.5, -60, 9), (22.5, -34, 9), (17, -4, 6)])
    m.both("grip panel", panel, 7, 17.2, grip_panel, bevel=4.2, steps=3, **GRIP)
    disc = lambda z, y, r, n=14: arc(z, y, r, 0, 360 - 360 / n, n - 1)
    m.both("medallion", disc(2, -21, 6.4), 16.8, 17.9, dark, cap=medallion, bevel=0.6, steps=1, **GRIP)
    for y in (-10, -82):
        m.both("screw", disc(1.5, y, 2.7, 10), 16, 17.4, bright, cap=lambda s: shade(bright(s), 0.35 if abs(s.v - s.h / 2) < 0.6 else 1), bevel=0.6, steps=1, **GRIP)
    m.now = "frame"
    # trigger guard: one bent strap
    guard = rounded([(-62.5, 2, 0), (-64.5, -19, 0), (-66.5, -26.5, 5), (-54, -27.5, 8), (-28, -27, 9), (-17, -17, 6), (-12, -8, 0)], 4)[0:]
    m.extrude("guard", "x", band(guard, 3.8), -5, 5, frame, bevel=1.5)
    # levers
    m.extrude("slide stop", "x", rounded([(-53, 8, 1.5), (-28, 6.8, 2), (-14, 7, 2.5), (-13, 12.6, 2.5), (-24, 12.4, 3), (-30, 10.4, 3), (-53, 11.5, 1.5)]), -14.6, -11.8, dark, bevels=(0.9, 0))
    for i in range(4):
        m.extrude("stop rib", "x", rounded(slant(-23 + i * 2.4, 1.3, 8, 11.8, 0), 1), -15.6, -14.4, dark, bevels=(0.4, 0), steps=1)
    m.lathe("takedown", "x", (-57, 7.5), [(-14.6, 0), (-14.6, 3.2), (-13.8, 4), (-11.8, 4)], dark, 12)
    m.lathe("stop pin", "x", (-50, 8.6), [(11.8, 2.2), (13, 2.2), (13.4, 1.6), (13.4, 0)], bright, 10)
    m.lathe("mag release", "x", (-17, -4.5), [(-16, 0), (-16, 2.6), (-15.2, 3.6), (-11, 3.6)], ribbed(dark, 2, "u"), 12)
    for z in (-3, 14):
        m.both("pin", disc(z, 3.2, 1.6, 8), 11.6, 12.5, bright, bevel=0.4, steps=1)
    m.bone("safety", "frame", (0, 9, 15))
    m.both("safety", rounded([(19, 9.5, 3), (18, 13.4, 3), (10, 13.2, 3), (-1, 13.4, 2), (-1.5, 9.6, 2), (9, 8.6, 3), (15, 5.4, 3)]), 11.8, 14.6, dark, bevel=0.9)
    for i in range(4):
        m.both("safety rib", rounded(slant(0.2 + i * 2.4, 1.3, 10, 13, 0), 1), 14.4, 15.5, dark, bevel=0.4, steps=1)
    # ---------------------------------------------------------------- trigger, hammer
    m.bone("trigger", "frame", (0, 0, -35))
    m.extrude("trigger", "x", band(rounded([(-35, 3, 0), (-36, -6, 0), (-37.5, -13, 14), (-40.5, -20.5, 0)], 6), [6.5, 6, 5.4, 5, 4.7, 4.3, 4, 3.6, 3.2, 3][:len(rounded([(-35, 3, 0), (-36, -6, 0), (-37.5, -13, 14), (-40.5, -20.5, 0)], 6))]), -3.6, 3.6, bright, bevel=1.3)
    m.bone("hammer", "frame", (0, 14, 28))
    ring = [(31 + 5.2 * math.cos(math.radians(a)), 28.6 + 5.2 * math.sin(math.radians(a))) for a in range(-110, 240, 30)]
    m.extrude("hammer ring", "x", band(ring, 3.6), -3.4, 3.4, dark, bevel=0.9)
    m.extrude("hammer leg", "x", rounded([(25.5, 12, 2), (32, 12, 2), (32.5, 24, 0), (26, 24.5, 0)]), -3.4, 3.4, dark, bevel=0.9)
    m.extrude("hammer spur", "x", rounded([(33, 30.6, 0), (39, 35.4, 1.2), (41, 33.6, 1.2), (36, 26.6, 0)]), -3.4, 3.4, ribbed(dark, 2, "v"), bevel=0.8)
    # ---------------------------------------------------------------- barrel, seen at the muzzle and through the opening
    m.bone("barrel", "root", (0, 20, -40))
    m.lathe("barrel", "z", (0, 26), [(-140, 3.9), (-152.2, 4.1), (-153, 5), (-153, 6.4), (-152, 7.4), (-40, 7.4)], bright, 16)
    m.lathe("bore", "z", (0, 26), [(-146, 0), (-146, 4.2)], hole, 16)
    m.extrude("chamber", "z", rounded([(9, 17, 0), (9, 31, 4), (6, 36.8, 3), (-6, 36.8, 3), (-9, 31, 4), (-9, 17, 0)]), -47, -9.6, bright, bevel=0.6, steps=1)
    m.bone("rod", "root", (0, 16.6, -40))
    m.lathe("guide rod", "z", (0, 16.6), [(-148.6, 0), (-148.6, 2.2), (-148, 3), (-130, 3)], dark, 12)
    # ---------------------------------------------------------------- slide: open on the right and above from -46 to -10
    m.bone("slide", "root", (0, 26, 0))
    whole = slide_outline()
    m.extrude("slide front", "z", whole, -148, -46, slide, bevels=(2, 0), cap=dark)
    m.extrude("slide port", "z", slide_outline(True), -46, -10, slide, caps=(False, False))
    m.extrude("slide rear", "z", whole, -10, 20, slide)
    # behind it a slot, open below, in which the hammer comes down on the firing pin
    m.extrude("slide tail", "z", rounded([(13, 13, 1.2), (13, 31.5, 4.5), (8.2, 38.2, 2.4), (-8.2, 38.2, 2.4), (-13, 31.5, 4.5), (-13, 13, 1.2), (-4.6, 13, 0.6), (-4.6, 35.4, 1.6), (4.6, 35.4, 1.6), (4.6, 13, 0.6)]), 20, 28, slide, bevels=(0, 1.2))
    m.extrude("pin plate", "z", rounded([(4.4, 14, 0.6), (4.4, 34.6, 1.4), (-4.4, 34.6, 1.4), (-4.4, 14, 0.6)]), 19.8, 20.7, bright, bevels=(0, 0.3), steps=1)
    m.lathe("pin hole", "z", (0, 27), [(20.8, 2.5), (20.8, 0)], hole, 12)
    m.lathe("firing pin", "z", (0, 27), [(20.6, 1.4), (22.6, 1.4), (23.1, 0.9), (23.1, 0)], bright, 10)
    m.extrude("breech", "z", rounded([(9, 17, 0), (9, 32, 3), (-9, 32, 3), (-9, 17, 0)]), -12, -9.9, bright)
    m.lathe("pin hole", "z", (0, 26), [(-12.1, 0), (-12.1, 1.3)], hole, 10)  # through which it strikes the primer
    if DETAIL == 1:
        for i in range(8): m.both("rib", slant(0 + i * 3.1, 1.7, 15, 31, 2.4), 12.9, 13.75, dark, bevel=0.45, steps=1)
        for i in range(6): m.both("rib", slant(-143 + i * 3.1, 1.7, 15, 31, 2.4), 12.9, 13.75, dark, bevel=0.45, steps=1)
    m.extrude("name", "x", rounded([(-117, 19, 1), (-66, 19, 1), (-66, 28.6, 1), (-117, 28.6, 1)], 1), -13.15, -12.9, slide, caps=(True, False), cap=engraved(slide, "CORVUS 9MM", 3, 2))
    m.extrude("extractor", "x", rounded([(-10, 23.4, 0), (4, 23.6, 1.5), (4, 26.6, 1.5), (-10, 27, 0)]), 12.6, 13.9, bright, bevels=(0, 0.6), steps=1)
    m.extrude("top rib", "z", rounded([(3.6, 38, 0), (3.2, 39.2, 0.5), (-3.2, 39.2, 0.5), (-3.6, 38, 0)], 1), -128, -48, ribbed(dark, 3), bevel=0.5, steps=1)
    m.extrude("front sight", "x", rounded([(-146, 38, 0), (-137.5, 46, 1), (-134, 46, 0.6), (-133.4, 38, 0)], 2), -1.9, 1.9, dark, bevel=0.5, steps=1)
    m.lathe("dot", "z", (0, 43.8), [(-133.3, 1.15), (-133.2, 1.15), (-133.2, 0)], white, 8)
    m.extrude("rear sight", "z", rounded([(10, 38, 0), (9.6, 45, 1.6), (8.6, 46, 1), (3, 46, 0.5), (2.6, 41.6, 0.8), (-2.6, 41.6, 0.8), (-3, 46, 0.5), (-8.6, 46, 1), (-9.6, 45, 1.6), (-10, 38, 0)], 2), 14, 24.6, dark, bevel=0.7, steps=1)
    for x in (-6, 6): m.lathe("dot", "z", (x, 43.8), [(24.6, 1.15), (24.75, 1.15), (24.75, 0)], white, 8)
    # ---------------------------------------------------------------- magazine, along the grip
    m.bone("magazine", "root", (0, 0, 0))
    magazine_parts(m, True)
    # the place where flame and cases come out, and where hands hold on; empty bones
    m.bone("muzzle", "root", (0, 26, -155))
    m.bone("port", "slide", (10, 30, -28))
    m.bone("right_hand", "root", (0, -30, 6))
    m.bone("left_hand", "root", (0, -40, -18))
    return m.paint()

def magazine_parts(m, inside):
    G = GRIP if inside else {}
    steel = metal("#646972", 0.05, 0.3)
    def body(s):
        c = steel(s)
        z = min(abs(s.v - 19), abs(s.v - s.h + 34))
        return c
    outline = rounded([(-7, -15.5, 6), (7, -15.5, 6), (9.5, -7, 4), (9.5, 17.5, 2.5), (-9.5, 17.5, 2.5), (-9.5, -7, 4)])
    m.extrude("mag body", "y", outline, -96, 8, body, caps=(False, True), cap=hole, **G)
    for i in range(6):
        m.both("mag hole", arc(6.5, -84 + i * 14, 1.9, 0, 315, 7), 9.4, 9.62, hole, **G)
    m.both("mag groove", rounded([(-4, -94, 0), (-2.6, -94, 0), (-2.6, 2, 0.6), (-4, 2, 0.6)], 1), 9.4, 9.6, metal("#4a4e55"), **G)
    m.extrude("mag lip", "z", rounded([(9.5, 6, 0), (9.5, 11, 2), (5.6, 13, 0.6), (5.2, 11.8, 0.6), (7.8, 10, 1), (7.8, 6, 0)], 2), -9, 17, steel, **G)
    m.extrude("mag lip", "z", rounded([(-7.8, 6, 0), (-7.8, 10, 1), (-5.2, 11.8, 0.6), (-5.6, 13, 0.6), (-9.5, 11, 2), (-9.5, 6, 0)], 2), -9, 17, steel, **G)
    m.extrude("mag foot", "y", rounded([(-10, -26, 6), (10, -26, 6), (13, -14, 6), (13, 27, 6), (-13, 27, 6), (-13, -14, 6)]), -103, -96, dark, bevel=2, **G)
    holder = m.now
    m.bone("round", holder, (0, 0, 0))
    cartridge_parts(m, 0, 8.6, 15.5, G)
    m.bone("follower", holder, (0, 0, 0))
    m.extrude("follower", "x", rounded([(-13, 7, 0), (-12, 9.4, 1.5), (15.5, 9.4, 1.5), (15.5, 7, 0)]), -6.6, 6.6, metal("#9a6430"), bevel=1, steps=1, **G)

def cartridge_parts(m, x, y, z, G, hollow=False):
    k = 14
    m.lathe("case", "z", (x, y), [(z - 19, 4.55), (z - 3, 4.95), (z - 2.4, 4.3), (z - 1.7, 4.3), (z - 1.2, 4.95), (z - 0.3, 4.95), (z, 4.6), (z, 2.1)], brass, k, **G)
    m.lathe("primer", "z", (x, y), [(z - 0.1, 2.1), (z - 0.1, 0)], metal("#d9b878", 0.02, 0, 0.1), k, **G)
    if hollow:
        m.lathe("bullet", "z", (x, y), [(z - 22.5, 0), (z - 23.5, 1.2), (z - 26.2, 2.1), (z - 26.6, 2.6), (z - 26, 3.3), (z - 23, 4.2), (z - 19, 4.45)], lambda s: shade("#2a150c", 1) if s.u < 4.2 else copper(s), k, **G)
    else:
        m.lathe("bullet", "z", (x, y), [(z - 28.4, 0), (z - 28, 1.3), (z - 26.6, 2.5), (z - 24.4, 3.6), (z - 22, 4.2), (z - 19, 4.45)], copper, k, **G)

def magazine():
    m = Model("corvus_magazine", 256, 0.9)
    m.bone("magazine")
    magazine_parts(m, False)
    return m.paint()

def cartridge(name, hollow):
    m = Model(name, 128, 2)
    m.bone("cartridge")
    cartridge_parts(m, 0, 0, 14, {}, hollow)
    return m.paint()

def case():
    m = Model("case_9mm", 128, 2)
    m.bone("cartridge")
    m.lathe("case", "z", (0, 0), [(6, 0), (6, 3.9), (-9.5, 4), (-9.5, 4.55), (6.5, 4.95), (7.1, 4.3), (7.8, 4.3), (8.3, 4.95), (9.2, 4.95), (9.5, 4.6), (9.5, 0)], lambda s: shade("#4a3210", 1) if s.u < 19 else brass(s), 12)
    return m.paint()

def fit(parts, view, turned, size, room):
    """The scale and middle with which all parts just fill a picture."""
    r = turn((0, 0, turned)) @ turn((view[0], 0, 0)) @ turn((0, view[1], 0))
    p = np.array([c for _, quads in parts for f in quads for c in f[0]]) @ r.T
    lo, hi = p.min(0), p.max(0)
    return (size - room) / max(hi[0] - lo[0], hi[1] - lo[1]), r.T @ ((lo + hi) / 2)

def icon(name, parts, view, turned=0, size=64, light=(-0.45, 0.8, 0.5), strong=1.0, frame=None):
    """Art for the inventory from the model itself: brighter and with harder light than in the world, few shades, a dark line around it and light on its upper edges.
    parts: [(model, pose, hidden)]; frame: parts that decide the size, so that pictures of one thing in several states match."""
    over = 8
    drawn = lambda ps: [(m.image, list(m.quads(pose, hidden=hidden))) for m, pose, hidden in ps]
    scale, middle = fit(drawn(frame or parts), view, turned, size, 5)
    # turning the picture turns the light, which therefore is turned back first
    l = turn((0, 0, -turned)) @ np.array(light, float)
    wide = int(size * 1.6)
    big = look(drawn(parts), view, wide * over, wide * over, scale * over, middle, over=1, light=l)
    big = big.rotate(turned, Image.BICUBIC)
    cut = (wide - size) * over // 2
    x = np.asarray(big.crop((cut, cut, cut + size * over, cut + size * over))).astype(float) / 255
    # shrink, each pixel weighted by how much of it is covered
    cells = x.reshape(size, over, size, over, 4)
    cover = cells[..., 3].mean((1, 3))
    rgb = (cells[..., :3] * cells[..., 3:]).sum((1, 3)) / np.maximum(cells[..., 3].sum((1, 3)), 1e-6)[..., None]
    solid = cover > 0.45
    # local contrast, so that ribs, levers and lines stay readable when small
    blur = np.zeros_like(rgb); weight = np.zeros((size, size, 1))
    for dy in range(-2, 3):
        for dx in range(-2, 3):
            m = np.roll(solid, (dy, dx), (0, 1))[..., None]; blur += np.roll(rgb, (dy, dx), (0, 1)) * m; weight += m
    blur /= np.maximum(weight, 1)
    rgb = blur + (rgb - blur) * (1 + 0.9 * strong)
    value = rgb.max(2, keepdims=True)
    lifted = np.clip(value, 0, 1) ** 0.72 * 1.12
    rgb = np.clip(rgb / np.maximum(value, 1e-3) * lifted, 0, 1)
    off = lambda dy, dx: np.roll(solid, (dy, dx), (0, 1))
    rim = solid & (~off(1, 0) | ~off(1, 1) & ~off(0, 1))   # its upper left edge
    low = solid & (~off(-1, 0) | ~off(0, -1)) & ~rim
    rgb[rim] = rgb[rim] * 0.62 + np.array((0.86, 0.90, 0.96)) * 0.38 * (0.45 + rgb[rim].max(1, keepdims=True))
    rgb[low] *= 0.72
    grey = rgb.mean(2, keepdims=True)
    rgb = np.clip(grey + (rgb - grey) * 1.18, 0, 1)
    rgb = np.round(rgb * 17) / 17
    out = np.zeros((size, size, 4)); out[solid, :3] = rgb[solid]; out[solid, 3] = 1
    line = ~solid & (off(1, 0) | off(-1, 0) | off(0, 1) | off(0, -1))
    near = np.zeros((size, size, 3)); many = np.zeros((size, size, 1))
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        near += np.roll(rgb * solid[..., None], (dy, dx), (0, 1)); many += off(dy, dx)[..., None]
    out[line, :3] = (near / np.maximum(many, 1))[line] * 0.16 + np.array((0.035, 0.035, 0.05)); out[line, 3] = 1
    one = Image.fromarray((out * 255).astype("uint8"), "RGBA")
    os.makedirs(f"{ASSETS}/textures/item", exist_ok=True)
    one.save(f"{ASSETS}/textures/item/{name}.png", optimize=True)
    return one

def effects():
    """All that flies, glows and stays behind, on one picture of 8 by 8 cells with 32 pixels each. Effects.java knows the cells by number."""
    import random
    n = 32
    sheet = Image.new("RGBA", (256, 256))
    def cell(index, paint, seed=0):
        r = random.Random(index * 97 + seed)
        img = Image.new("RGBA", (n, n))
        colour = paint(r)
        for y in range(n):
            for x in range(n):
                c = colour((x + 0.5) / n * 2 - 1, (y + 0.5) / n * 2 - 1, x, y)
                if c and c[3] > 8: img.putpixel((x, y), tuple(int(max(0, min(255, k))) for k in c))
        sheet.paste(img, (index % 8 * n, index // 8 * n))
    steps = lambda v, k: math.floor(v * k + 0.5) / k  # few shades, as pixels want it

    def cloud(frame, hard):
        def paint(r):
            old = frame / 7
            lumps = [(0, 0, 0.5)] + [(math.cos(a) * d, math.sin(a) * d, r2) for a, d, r2 in ((r0 * math.tau, 0.18 + 0.32 * r1, 0.26 + 0.2 * r2) for r0, r1, r2 in LUMPS)]
            def colour(x, y, i, j):
                d = max((1 - math.hypot(x - a, y - b) / q) * (0.7 + q) for a, b, q in lumps)
                holes = noise(i / 5 + frame * 0.35, j / 5, 71) * 0.62 + noise(i / 2.2, j / 2.2, 72) * 0.38
                t = d * (1.5 if hard else 1.15) - old * 0.95 * holes - 0.10 * old
                if t <= 0.03: return None
                top = 0.80 + 0.20 * steps(max(0, min(1, 0.55 - 0.5 * y + 0.25 * (holes - 0.5) - 0.15 * x)), 5)  # lit from above
                return (255 * top, 255 * top, 255 * top, 255 * steps(min(1, t * (2.6 if hard else 1.7)), 6))
            return colour
        return paint
    q = random.Random(11)
    LUMPS = [(k / 7 + q.uniform(-0.04, 0.04), q.random(), q.random()) for k in range(7)]
    for f in range(8): cell(f, cloud(f, False)); 
    q = random.Random(23)
    LUMPS = [(k / 7 + q.uniform(-0.06, 0.06), q.random(), q.random()) for k in range(7)]
    for f in range(8): cell(8 + f, cloud(f, True))

    heat = lambda t: (255, 253, 236) if t > 0.62 else (255, 232, 150) if t > 0.4 else (255, 190, 82) if t > 0.2 else (246, 132, 44)
    def star(r):
        k = r.choice((5, 6, 7)); start = r.random() * math.tau
        spikes = [(start + i * math.tau / k + r.uniform(-0.3, 0.3), r.uniform(0.45, 1), r.uniform(0.16, 0.30)) for i in range(k)]
        def colour(x, y, i, j):
            d, a = math.hypot(x, y), math.atan2(y, x)
            reach = 0.30 + max(l * 0.70 * max(0, 1 - abs((a - b + math.pi) % math.tau - math.pi) / w) ** 1.3 for b, l, w in spikes)
            t = 1 - d / reach + 0.16 * (noise(i / 2, j / 2, k) - 0.5)
            return heat(t) + (255 * min(1, 0.55 + t * 1.8),) if t > 0.05 else None
        return colour
    for f in range(4): cell(16 + f, star)
    def tongue(r):  # comes out to the right
        s0 = r.random() * 9
        def colour(x, y, i, j):
            u = (x + 1) / 2
            wide = 0.62 * math.sin(math.pi * min(1, u * 0.9 + 0.12)) ** 0.8 * (1 - 0.55 * u) * (0.75 + 0.5 * noise(i / 4, s0, 5))
            t = 1 - abs(y) / max(0.01, wide) - 0.55 * u * noise(i / 3, j / 3, 6)
            return heat(t * (1.1 - 0.5 * u)) + (255 * min(1, 0.4 + t * 1.8),) if t > 0.05 else None
        return colour
    for f in range(2): cell(20 + f, tongue)
    cell(22, lambda r: lambda x, y, i, j: (255, 255, 255, 235 * (1 - abs(math.hypot(x, y) - 0.8) / 0.16) * (0.5 + 0.7 * noise(i / 3, j / 3, 9))) if abs(math.hypot(x, y) - 0.8) < 0.16 else None)
    cell(23, lambda r: lambda x, y, i, j: (255, 214, 140, 150 * steps(max(0, 1 - math.hypot(x, y)) ** 1.6, 8)))

    drop = lambda size: lambda r: lambda x, y, i, j: ((255, 255, 255, 255) if math.hypot(x + 0.2 * size, y + 0.25 * size) < 0.3 * size else (205, 205, 205, 255)) if math.hypot(x, y) < size else None
    cell(24, drop(0.72)); cell(25, drop(0.45))
    cell(26, lambda r: lambda x, y, i, j: heat(0.95 * (1 - abs(y) * 2.4) * (0.35 + 0.65 * (x + 1) / 2)) + (255 * min(1, (x + 1.1) * (1 - abs(y) * 2.2) * 1.5),) if abs(y) < 0.42 * (0.25 + 0.75 * (x + 1) / 2) else None)
    def shard(r):
        p = sorted((r.random() * math.tau for _ in range(3)))
        p = [(math.cos(p[0] + k * 2.1 + r.uniform(-0.5, 0.5)) * r.uniform(0.5, 0.95), math.sin(p[0] + k * 2.1 + r.uniform(-0.5, 0.5)) * r.uniform(0.5, 0.95)) for k in range(3)]
        def colour(x, y, i, j):
            c = [(p[(k + 1) % 3][0] - p[k][0]) * (y - p[k][1]) - (p[(k + 1) % 3][1] - p[k][1]) * (x - p[k][0]) for k in range(3)]
            if min(c) < 0 < max(c): return None
            return (255, 255, 255, 230) if min(abs(k) for k in c) < 0.14 else (214, 236, 242, 120)
        return colour
    for f in range(2): cell(27 + f, shard, f)
    def splat(r):
        blobs = [(0, 0, r.uniform(0.34, 0.45))] + [(math.cos(a) * d, math.sin(a) * d, r.uniform(0.06, 0.2)) for a, d in ((r.random() * math.tau, r.uniform(0.3, 0.85)) for _ in range(9))]
        def colour(x, y, i, j):
            t = max(1 - math.hypot(x - a, y - b) / q for a, b, q in blobs) + 0.35 * (noise(i / 2, j / 2, 3) - 0.5)
            return (255 if t > 0.3 else 215,) * 3 + (235,) if t > 0.05 else None
        return colour
    for f in range(3): cell(29 + f, splat)

    # holes; the hole itself is the middle third
    def wood_hole(r):
        cracks = [(r.uniform(-0.16, 0.16), r.uniform(0.45, 0.95), s) for s in (-1, 1, -1, 1, 1)]
        def colour(x, y, i, j):
            d = math.hypot(x, y * 1.15) + 0.16 * (noise(i / 2, j / 2, 1) - 0.5)
            if d < 0.24: return (14, 9, 6, 255)
            for off, long, s in cracks:  # along the grain
                if 0 < x * s < long and abs(y - off * (1 + x * s)) < 0.075 * (1 - x * s / long) + 0.02: return (40, 25, 14, 235)
            if d < 0.42: return (196, 156, 104, 235) if noise(i / 1.5, j / 3, 2) > 0.45 else (92, 62, 36, 225)
            return (222, 186, 130, 190) if d < 0.62 and noise(i / 3, j, 4) > 0.72 else None
        return colour
    def stone_hole(r):
        rays = [(k * math.tau / 6 + r.uniform(-0.35, 0.35), r.uniform(0.55, 0.98)) for k in range(6)]
        def colour(x, y, i, j):
            d, a = math.hypot(x, y) + 0.2 * (noise(i / 3, j / 3, 5) - 0.5), math.atan2(y, x)
            if d < 0.17: return (18, 17, 17, 255)
            if d < 0.46: return (226, 224, 218, 215) if y > 0.05 * math.sin(a * 5) else (72, 70, 68, 220)  # a crater, lit from above
            if any(abs((a - b + math.pi) % math.tau - math.pi) * d < 0.045 and d < l for b, l in rays): return (34, 33, 33, 205)
            return (205, 203, 198, 95) if d < 0.68 and noise(i / 1.6, j / 1.6, 8) > 0.55 else None
        return colour
    def metal_hole(r):
        def colour(x, y, i, j):
            d = math.hypot(x, y)
            if d < 0.24: return (9, 9, 11, 255)
            if d < 0.36: return (238, 240, 244, 255) if y > -0.1 * x else (120, 124, 130, 255)
            if d < 0.46: return (52, 54, 60, 215)
            return (30, 28, 28, 120 * (1 - (d - 0.46) / 0.4) * (0.5 + noise(i / 2, j / 2, 6))) if d < 0.84 else None
        return colour
    def soft_hole(r):
        def colour(x, y, i, j):
            d = math.hypot(x, y) + 0.3 * (noise(i / 2.5, j / 2.5, 7) - 0.5)
            return (16, 12, 9, 235) if d < 0.24 else (52, 40, 30, 165) if d < 0.44 else (74, 58, 44, 90) if d < 0.62 and noise(i / 1.5, j / 1.5, 9) > 0.5 else None
        return colour
    for f, paint in enumerate((wood_hole, stone_hole, metal_hole, soft_hole)): cell(32 + f, paint)
    os.makedirs(f"{ASSETS}/textures/effect", exist_ok=True)
    sheet.save(f"{ASSETS}/textures/effect/effects.png", optimize=True)
    img = Image.new("RGBA", (16, 4))
    for x in range(16):
        for y in range(4):
            t = x / 15
            img.putpixel((x, y), (255, 236 if y in (1, 2) else 190, 190 if y in (1, 2) else 96, int(255 * t * t * (1 if y in (1, 2) else 0.45))))
    img.save(f"{ASSETS}/textures/effect/streak.png")
    return sheet

if __name__ == "__main__":
    sheet_ = effects()
    g, mag, fmj, hp, spent = gun(), magazine(), cartridge("cartridge_9mm", False), cartridge("cartridge_9mm_hollow", True), case()
    for m in (g, mag, fmj, hp, spent): m.write()
    SOOT, LEVELS = [(8, 32, -26, 34), (0, 26, -150, 24), (0, 24, 22, 20)], (0.35, 0.68, 1.0)  # the opening, the muzzle, the hammer; see Dirt.grade
    g.grimy("corvus", SOOT, LEVELS)
    far = Model("case_far", 32, 0.8); far.bone("cartridge")
    far.lathe("case", "z", (0, 0), [(-9.5, 0), (-9.5, 4.8), (9.5, 4.8), (9.5, 0)], brass, 5); far.paint().write()
    import geo
    geo.DETAIL = globals()["DETAIL"] = 0.4  # for guns that are far away, on a small texture of its own
    m = gun(); m.write(name="corvus_far"); m.grimy("corvus_far", SOOT, LEVELS)
    geo.DETAIL = globals()["DETAIL"] = 0.2
    m = gun(); m.write(name="corvus_low"); m.grimy("corvus_low", SOOT, LEVELS)
    geo.DETAIL = globals()["DETAIL"] = 1.0
    NONE, BACK, COCKED = ("magazine", "round", "follower"), {"slide": ((0, 0, 36), (0, 0, 0)), "hammer": ((0, 0, 0), (30, 0, 0))}, {"hammer": ((0, 0, 0), (30, 0, 0))}
    gun_view, both = dict(view=(10, 106), turned=-24, light=(-0.35, 0.75, 0.75), strong=1.35), [(g, None, ()), (g, BACK, ())]
    shot_view = dict(view=(14, 128), turned=-38, strong=0.7)
    icons = [icon("corvus", [(g, COCKED, ())], frame=both, **gun_view), icon("corvus_empty", [(g, None, NONE)], frame=both, **gun_view),
             icon("corvus_open", [(g, BACK, ())], frame=both, **gun_view), icon("corvus_open_empty", [(g, BACK, NONE)], frame=both, **gun_view),
             icon("corvus_magazine", [(mag, None, ())], (34, 118), -24, strong=1.2), icon("corvus_magazine_empty", [(mag, None, ("round", "follower"))], (34, 118), -24, strong=1.2, frame=[(mag, None, ())]), icon("cartridge_9mm", [(fmj, None, ())], **shot_view), icon("cartridge_9mm_hollow", [(hp, None, ())], **shot_view),
             icon("case_9mm", [(spent, None, ())], **shot_view)]
    if len(sys.argv) > 1:
        out = sys.argv[1]; os.makedirs(out, exist_ok=True)
        bg = (120, 128, 138, 255)
        sheet = Image.new("RGBA", (1500, 1130), bg)
        def put(img, x, y): sheet.alpha_composite(img, (x, y))
        put(look([(g.image, g.quads())], (0, 90), 750, 480, 3, (0, -28, -55), bg), 0, 0)
        put(look([(g.image, g.quads())], (0, -90), 750, 480, 3, (0, -28, -55), bg), 750, 0)
        open_ = {"slide": ((0, 0, 40), (0, 0, 0)), "magazine": ((0, -60, 16), (0, 0, 0))}
        put(look([(g.image, g.quads(open_))], (22, 50), 600, 560, 2.7, (0, -40, -40), bg), 0, 480)
        put(look([(g.image, g.quads())], (18, -150), 450, 420, 2.7, (0, -28, -45), bg), 600, 480)
        put(look([(g.image, g.quads())], (6, 0), 330, 420, 5, (0, 20, 0), bg), 1050, 480)
        put(look([(g.image, g.quads({"hammer": ((0, 0, 0), (30, 0, 0))}))], (12, 28), 330, 330, 5.5, (0, 20, 20), bg), 1160, 800)
        x = 30
        for i in icons:
            put(i.resize((128, 128), Image.NEAREST), x, 930); x += 135
        slots = Image.new("RGBA", (5 * 270, 2 * 270 + 70), (139, 139, 139, 255))
        for k, i in enumerate(icons):
            slots.alpha_composite(i.resize((256, 256), Image.NEAREST), (k % 5 * 270 + 7, k // 5 * 270 + 7)); slots.alpha_composite(i.resize((48, 48), Image.NEAREST), (k * 60 + 10, 548))
        slots.save(out + "/icons.png")
        sheet.save(out + "/corvus.png")
        big = Image.new("RGBA", (1024, 640), (96, 104, 112, 255)); big.alpha_composite(sheet_.crop((0, 0, 256, 160)).resize((1024, 640), Image.NEAREST)); big.save(out + "/effects.png")
