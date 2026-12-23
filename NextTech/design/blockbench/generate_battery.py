#!/usr/bin/env python3
"""Generates the battery's textures, block state and item model (docs/BATTERY_BANKS.md §9).

In the world the battery is drawn by BatteryModel.java, because a bank's cells form one machine: one
frame, one energy window and one lid per surface, whatever its size. This script paints the pictures
that model cuts its pieces from, in the same face pixels (x right, y down), and names them in
blockstates/battery.json. Pictures that run on across cells (window, energy, surface, lid) repeat
without a seam every 16 px. battery_item is a single half-charged cell for the inventory; keep its
measures equal to BatteryModel's.

    python3 design/blockbench/generate_battery.py
"""
import json
import math

from nextech_style import (AMBER, AMBER_HI, ASSETS, BRUSH, FAULT, G0, G1, G2, G3, G4, K2, K3, box, canvas, px, rect, write_device)

FRAME, ENERGY, BACK, LID = 2, 1, 2.5, 1   # as in BatteryModel.java
FRAMES = 16                               # of the animated pictures
TAU = 2 * math.pi

DEEP = (196, 84, 6, 255)       # energy ramp, dark to light
LOW = (232, 122, 14, 255)
WHITE_HOT = (255, 238, 184, 255)
INLAY = (92, 62, 26, 255)      # the lid's inlay without energy
WINDOW = (13, 14, 17, 255)
WINDOW_PLATE = (24, 26, 31, 255)


def metal(x, y):
    """Brushed metal that repeats every 16 px."""
    streak = (x // 4 * 5 + y * 7) % 16
    return BRUSH if streak < 5 else G3


def mix(a, b, t):
    return tuple(round(p + (q - p) * t) for p, q in zip(a, b))


def frame_h():
    """The frame's top (rows 0-1) and bottom (rows 14-15)."""
    img = canvas(G1)
    rect(img, 0, 1, 16, 2, K3)
    rect(img, 0, 14, 16, 15, K2)
    return img


def frame_v():
    img = canvas(G1)
    rect(img, 1, 0, 2, 16, K2)
    rect(img, 14, 0, 15, 16, K2)
    return img


def frame():
    """Outer corners (2 x 2 px each); also the particles' picture, so its middle is casing."""
    img = canvas(G1)
    rect(img, 1, 1, 15, 15, K2)
    rect(img, 1, 1, 15, 2, K3)
    rect(img, 3, 3, 13, 13, G2)
    return img


def frame_corner():
    """Inner corners: the frame turns around a missing cell."""
    img = canvas(K2)
    px(img, [(0, 0), (15, 0), (0, 15), (15, 15)], G1)
    return img


def window():
    """The empty window: dark, with the edges of the cell plates."""
    img = canvas(WINDOW)
    for y in range(3, 16, 4):
        rect(img, 0, y, 16, y + 1, WINDOW_PLATE)
    return img


SPARKS = [(1, 3, 1), (4, 12, 2), (7, 7, 1), (10, 0, 2), (12, 10, 1), (15, 5, 2)]  # column, start row, rows per frame


def energy():
    """Glowing energy between the plates: a calm wide glow with sparks rising through it. Low contrast,
    so the repeat does not show on a large bank. Every motion fits 16 px and 16 frames."""
    img = canvas(AMBER).resize((16, 16 * FRAMES))
    for f in range(FRAMES):
        for y in range(16):
            for x in range(16):
                v = 0.5 + 0.3 * math.sin(TAU * (y + f) / 16 + 0.8 * math.sin(TAU * x / 16)) + 0.2 * math.sin(TAU * (x - f) / 16)
                c = mix(LOW, (255, 184, 62, 255), round(v * 5) / 5)
                if y % 4 == 3:
                    c = mix(c, DEEP, 0.3)
                img.putpixel((x, 16 * f + y), c)
        for x, start, speed in SPARKS:
            for tail, t in enumerate((0.95, 0.6, 0.3)):
                p = (x, 16 * f + (start - speed * f + tail) % 16)
                img.putpixel(p, mix(img.getpixel(p), WHITE_HOT, t))
    return img


def surface():
    """The bright line on top of the energy."""
    img = canvas(AMBER_HI).resize((16, 16 * FRAMES))
    for f in range(FRAMES):
        for x in range(16):
            v = 0.5 + 0.3 * math.sin(TAU * (x + f) / 16) + 0.2 * math.sin(TAU * (3 * x - 2 * f) / 16)
            rect(img, x, 16 * f, x + 1, 16 * f + 16, mix(AMBER_HI, WHITE_HOT, round(v * 4) / 4))
    return img


def fault():
    """Warning red, slowly pulsing."""
    img = canvas(FAULT).resize((16, 16 * FRAMES))
    for f in range(FRAMES):
        rect(img, 0, 16 * f, 16, 16 * f + 16, mix((150, 26, 22, 255), (255, 86, 70, 255), 0.5 + 0.5 * math.cos(TAU * f / FRAMES)))
    return img


def glass():
    """One reflection in the window's upper left corner."""
    img = canvas((255, 255, 255, 0))
    for y in range(2, 14):
        for x in range(2, 14):
            if x + y in (9, 10, 11):
                img.putpixel((x, y), (235, 244, 255, 46))
            elif x + y == 13:
                img.putpixel((x, y), (235, 244, 255, 30))
    return img


def lid():
    img = canvas(G2)
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), metal(x, y))
    return img


def bottom():
    img = canvas(G2)
    for y in range(3, 16, 4):
        rect(img, 0, y, 16, y + 1, G1)
    return img


def parts():
    """Small parts. Rows 0-3: terminal tops, plus at x 0, minus at x 8 (3 x 4 px); row 8: their sides;
    rows 12-13: the walls of the recesses, light at the surface and dark below."""
    img = canvas(G0)
    rect(img, 0, 0, 3, 4, AMBER)
    rect(img, 1, 0, 2, 4, AMBER_HI)
    rect(img, 8, 0, 11, 4, G4)
    rect(img, 9, 0, 10, 4, (152, 158, 168, 255))
    rect(img, 0, 8, 3, 9, LOW)
    rect(img, 8, 8, 11, 9, G3)
    rect(img, 0, 12, 4, 13, G1)
    return img


IMAGES = {"battery_" + f.__name__: f() for f in (frame, frame_h, frame_v, frame_corner, window, energy, surface, fault, glass, lid,
                                                 bottom, parts)}
IMAGES["battery_inlay"] = canvas(INLAY)
ANIMATED = {"battery_energy": 3, "battery_surface": 3, "battery_fault": 3}  # ticks per frame


def item():
    """A single half-charged cell out of boxes; the frame's beams hide where they meet."""
    f, g = FRAME, 16 - FRAME
    every = ("north", "south", "east", "west", "up", "down")
    out = []
    for x in (0, g):
        for z in (0, g):
            out.append(box(f"post_{x}_{z}", [x, 0, z], [x + f, 16, z + f], dict.fromkeys(every, "frame_v") | {"up": "frame", "down": "frame"}))
    for y in (0, g):
        for z in (0, g):
            out.append(box(f"beam_x_{y}_{z}", [f, y, z], [g, y + f, z + f], dict.fromkeys(every, "frame_h"), skip=("east", "west")))
        for x in (0, g):
            out.append(box(f"beam_z_{y}_{x}", [x, y, f], [x + f, y + f, g], {**dict.fromkeys(every, "frame_h"), "up": "frame_v", "down": "frame_v"},
                           skip=("north", "south")))
    sides = ("north", "south", "east", "west")
    out.append(box("window", [BACK, f, BACK], [16 - BACK, g, 16 - BACK], dict.fromkeys(sides, "window")))
    out.append(box("energy", [ENERGY, f, ENERGY], [16 - ENERGY, 7, 16 - ENERGY], dict.fromkeys(sides, "energy"), light=15, shade=False))
    out.append(box("surface", [ENERGY, 7, ENERGY], [16 - ENERGY, 8, 16 - ENERGY], dict.fromkeys(sides + ("up",), "surface"), light=15, shade=False))
    out.append(box("lid", [f, g, f], [g, 16 - LID, g], {"up": "lid"}))
    out.append(box("bottom", [f, 0, f], [g, 1, g], {"down": "bottom"}))
    for name, x, u in (("plus", 4, 0), ("minus", 9, 8)):
        out.append(box("terminal_" + name, [x, 16 - LID, 6], [x + 3, 16, 10], {}, skip=("down",),
                       parts={**{d: ("parts", [u, 8, u + 3, 9]) for d in sides}, "up": ("parts", [u, 0, u + 3, 4])}))
    i, j = f + 1, 15 - f
    for name, x1, z1, x2, z2 in (("n", i, i, j, i + 1), ("s", i, j - 1, j, j), ("w", i, i + 1, i + 1, j - 1), ("e", j - 1, i + 1, j, j - 1)):
        out.append(box("inlay_" + name, [x1, 15, z1], [x2, 15.05, z2], {"up": "inlay"}))
    return out


ITEM_KEYS = ("frame", "frame_h", "frame_v", "window", "energy", "surface", "lid", "bottom", "parts", "inlay")
MODELS = {"battery_item": dict(elements=item(), textures={k: "battery_" + k for k in ITEM_KEYS}, particle="battery_frame")}

if __name__ == "__main__":
    write_device(IMAGES, MODELS)
    for name, ticks in ANIMATED.items():
        meta = {"animation": {"frametime": ticks, "interpolate": True}}
        (ASSETS / f"textures/block/{name}.png.mcmeta").write_text(json.dumps(meta, indent=2) + "\n")
    model = {"fabric:type": "nextech:battery", "textures": {n.removeprefix("battery_"): "nextech:block/" + n for n in IMAGES}}
    state = {"variants": {"": model}}
    (ASSETS / "blockstates/battery.json").write_text(json.dumps(state, indent=2) + "\n")
