#!/usr/bin/env python3
"""Electric furnace, crusher and charging pad (M13): models, textures, block states, and the dust sprites.

They share the generator's metal frame. Furnace: a window with three heating coils that glow while it
works. Crusher: an open mouth with two toothed rollers (drawn turning by CrusherRenderer) under a
hopper opening. Charging pad: a low plate with a ring that pulses while it charges.

    python3 design/blockbench/generate_machines.py
"""
import json
import math

import generate_generator as gen
from nextech_style import (AMBER, AMBER_HI, ASSETS, G0, G1, G2, G3, HAZARD, K1, K2, K3, K4, SCREEN, SCREEN_GLARE, TEAL,
                           box, canvas, element, face, glow, led_at, parts, px, rect, solid, vents, write_device)

COIL_FRAMES = 8
WINDOW = (3, 4, 13, 13)
COIL_ROWS = (5, 8, 11)
FRAME = {d: "frame" for d in ("north", "south", "east", "west")}
SHARED = {"frame": "generator_frame", "bottom": "generator_bottom", "device_parts": "device_parts"}


# ---- electric furnace ----

def furnace_front():
    img = gen.body()
    u1, v1, u2, v2 = WINDOW
    rect(img, u1, v1, u2, v2, SCREEN)
    for v in COIL_ROWS:
        for u in range(u1 + 1, u2 - 1):
            img.putpixel((u, v), G3)
    px(img, [(u1, v1), (u1 + 1, v1), (u1, v1 + 1)], SCREEN_GLARE)
    return img


def furnace_coils():
    """The window at work, one picture per frame below the other: a wave of heat runs along the coils."""
    out = canvas(SCREEN).resize((16, 16 * COIL_FRAMES))
    u1, v1, u2, v2 = WINDOW
    for f in range(COIL_FRAMES):
        for u in range(u1, u2):
            for v in range(v1, v2):
                near = min(abs(v - c) for c in COIL_ROWS)
                out.putpixel((u, v + 16 * f), (70, 26, 10, 255) if near <= 1 else (38, 18, 12, 255))
        for i, c in enumerate(COIL_ROWS):
            for u in range(u1 + 1, u2 - 1):
                heat = math.sin(2 * math.pi * (f / COIL_FRAMES + u / 8 + i / 3))
                out.putpixel((u, c + 16 * f), AMBER_HI if heat > 0.6 else AMBER if heat > -0.2 else (232, 104, 24, 255))
    return out


def furnace_top():
    img = gen.top()
    rect(img, 2, 2, 14, 14, G2)
    rect(img, 4, 4, 12, 12, G0)
    vents(img, 4, 4, 12, 12, 2, G3)
    return img


def furnace(active):
    out = [
        box("foot", [0, 0, 0], [16, 2, 16], {**FRAME, "up": "frame", "down": "bottom"}),
        box("oven", [1, 2, 1], [15, 14, 15], {"north": "front", "south": "back", "east": "side", "west": "side"}),
        box("lid", [0, 14, 0], [16, 16, 16], {**FRAME, "up": "top", "down": "frame"}),
        solid("socket", [6, 3, 15], [10, 5, 15.7], "k3"),
    ] + posts()
    u1, v1, u2, v2 = WINDOW
    for name, a, b, c, d in (("rim_top", u1 - 1, v1 - 1, u2 + 1, v1), ("rim_bottom", u1 - 1, v2, u2 + 1, v2 + 1),
                             ("rim_left", u1 - 1, v1, u1, v2), ("rim_right", u2, v1, u2 + 1, v2)):
        out.append(solid(name, [16 - c, 16 - d, 0.4], [16 - a, 16 - b, 1], "k3"))
    if active:
        out += [glow("coils", "north", 1, u1, v1, u2, v2, "coils", light=15), led_at("led", "ok", "north", 0, 12, 14.5, 13, 15.5)]
    return out


def posts():
    return [box(f"post_{x}_{z}", [x, 2, z], [x + 2, 14, z + 2], FRAME) for x in (0, 14) for z in (0, 14)]


# ---- crusher ----

def crusher_inside():
    img = canvas(G0)
    for y in range(0, 16, 4):
        rect(img, 0, y, 16, y + 1, G1)
    return img


def crusher_top():
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 0, 1, 16, K4)
    rect(img, 0, 15, 16, 16, K2)
    rect(img, 15, 0, 16, 16, K2)
    for i in range(16):  # hazard border round the hopper
        for x, y in ((i, 2), (i, 13), (2, i), (13, i)):
            if 2 <= x <= 13 and 2 <= y <= 13:
                img.putpixel((x, y), HAZARD if (x + y) // 2 % 2 else G0)
    rect(img, 3, 3, 13, 13, G2)
    return img


def crusher_strip():
    img = gen.body()
    for u in range(16):
        for v in range(16):
            img.putpixel((u, v), HAZARD if (u + v) // 2 % 2 else G0)
    return img


def crusher(active):
    out = [
        box("foot", [0, 0, 0], [16, 2, 16], {**FRAME, "up": "frame", "down": "bottom"}),
        box("motor", [1, 2, 7], [15, 14, 15], {"north": "inside", "south": "back", "east": "side", "west": "side"}),
        box("cheek_east", [13.5, 2, 1], [15, 14, 7], {"north": "inside", "west": "inside", "east": "side"}),
        box("cheek_west", [1, 2, 1], [2.5, 14, 7], {"north": "inside", "east": "inside", "west": "side"}),
        box("brow", [2, 13, 0.6], [14, 14, 2], {"north": "strip", "down": "inside", "south": "inside"}),
        box("tray", [2, 2, 0.6], [14, 3, 7], {"north": "strip", "up": "inside"}),
        solid("socket", [6, 3, 15], [10, 5, 15.7], "k3"),
    ] + posts()
    # the lid is a ring about the hopper's hole
    for name, f, t in (("lid_n", [0, 14, 0], [16, 16, 4]), ("lid_s", [0, 14, 12], [16, 16, 16]), ("lid_w", [0, 14, 4], [4, 16, 12]), ("lid_e", [12, 14, 4], [16, 16, 12])):
        out.append(box(name, f, t, {**FRAME, "up": "top", "down": "frame"}))
    out.append(box("hole", [4, 13.9, 4], [12, 14.1, 12], {"up": "inside"}))
    if active:
        out.append(led_at("led", "ok", "north", 0, 12, 14.5, 13, 15.5))
    return out


def roller(name="", y=8.0, z=8.0):
    """About the block's middle: a core seen as an octagon, with rows of teeth."""
    def bar(n, h, d, swatch, x1=2.6, x2=13.4, turn=0):
        rot = {"angle": turn, "axis": "x", "origin": [8, y, z]} if turn else None
        return solid(name + n, [x1, y - h, z - d], [x2, y + h, z + d], swatch, rotation=rot)
    out = [bar("core", 1.6, 1.6, "k2"), bar("core_turned", 1.6, 1.6, "k3", turn=45)]
    for i in range(5):
        x = 3 + i * 2.2
        out.append(bar(f"tooth_{i}_a", 2.2, 0.5, "k4", x, x + 1.1, 45 if i % 2 else 0))
        out.append(bar(f"tooth_{i}_b", 0.5, 2.2, "k4", x, x + 1.1, 45 if i % 2 else 0))
    return out


# ---- charging pad ----

def ring(img, colour, dim):
    for y in range(16):
        for x in range(16):
            r = math.hypot(x - 7.5, y - 7.5)
            if 4.2 <= r < 5.4:
                img.putpixel((x, y), colour)
            elif 2.0 <= r < 2.9:
                img.putpixel((x, y), dim)
    return img


def pad_top():
    img = canvas(G2)
    rect(img, 1, 1, 15, 2, K2)
    ring(img, G3, G1)
    px(img, [(2, 2), (13, 2), (2, 13), (13, 13)], K3)
    return img


PAD_FRAMES = 8


def pad_ring():
    out = canvas((0, 0, 0, 0)).resize((16, 16 * PAD_FRAMES))
    for f in range(PAD_FRAMES):
        t = 0.5 + 0.5 * math.sin(2 * math.pi * f / PAD_FRAMES)
        c = tuple(round(a * (0.55 + 0.45 * t)) for a in TEAL[:3]) + (255,)
        d = tuple(round(a * (0.55 + 0.45 * (1 - t))) for a in TEAL[:3]) + (255,)
        out.paste(ring(canvas((0, 0, 0, 0)), c, d), (0, 16 * f))
    return out


def pad(active):
    out = [
        box("base", [1, 0, 1], [15, 1.6, 15], {**FRAME, "up": "bottom", "down": "bottom"}),
        box("plate", [2, 1.6, 2], [14, 2.8, 14], {**{d: "frame" for d in FRAME}, "up": "pad"}),
        solid("socket", [6.5, 0.4, 14.6], [9.5, 1.4, 15.2], "k4"),
    ]
    if active:
        out.append(element("ring", [2, 2.8, 2], [14, 2.85, 14], {"up": face("ring", [2, 2, 14, 14])}, light=15, shade=False))
        out.append(led_at("led", "teal", "north", 1, 12, 14.6, 13, 15.4))
    return out


# ---- dusts ----

PILE = ["................", "................", "................", "................", "................", ".......a........", "......aba.......",
        ".....abbca......", "....abcbbda.....", "...abbbcbbda....", "..abcbbbbbcda...", ".abbbbcbbcbbda..", ".adbcbbbbbbdca..", "..aaddddddaaa...",
        "................", "................"]
DUSTS = {"iron": [(94, 88, 84), (196, 190, 184), (232, 228, 222), (142, 134, 128)], "gold": [(130, 84, 14), (240, 192, 56), (255, 236, 130), (190, 132, 24)],
         "copper": [(108, 46, 26), (206, 114, 70), (240, 162, 112), (158, 76, 44)]}


def dust(ramp):
    img = canvas((0, 0, 0, 0))
    for y, row in enumerate(PILE):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), ramp["abcd".index(c)] + (255,))
    return img


def main():
    images = {"generator_frame": gen.frame_side(), "generator_bottom": gen.bottom(), "generator_side": gen.side(), "generator_back": gen.back(), "device_parts": parts(),
              "electric_furnace_front": furnace_front(), "electric_furnace_coils": furnace_coils(), "electric_furnace_top": furnace_top(),
              "crusher_inside": crusher_inside(), "crusher_top": crusher_top(), "crusher_strip": crusher_strip(),
              "charging_pad_top": pad_top(), "charging_pad_ring": pad_ring()}
    f = {**SHARED, "front": "electric_furnace_front", "side": "generator_side", "back": "generator_back", "top": "electric_furnace_top"}
    c = {**SHARED, "inside": "crusher_inside", "side": "generator_side", "back": "generator_back", "top": "crusher_top", "strip": "crusher_strip"}
    p = {**SHARED, "pad": "charging_pad_top"}
    lit = {"indicators": "indicators"}

    def m(elements, textures):
        return dict(elements=elements, textures=textures, particle="generator_frame", ao=False)
    write_device(images, {
        "electric_furnace": m(furnace(False), f), "electric_furnace_on": m(furnace(True), {**f, **lit, "coils": "electric_furnace_coils"}),
        "crusher": m(crusher(False), c), "crusher_on": m(crusher(True), {**c, **lit}),
        "crusher_roller": m(roller(), {"device_parts": "device_parts"}),
        "crusher_whole": m(crusher(True) + roller("upper_", 10.3, 4) + roller("lower_", 5.7, 4), {**c, **lit}),
        "charging_pad": m(pad(False), p), "charging_pad_on": m(pad(True), {**p, **lit, "ring": "charging_pad_ring"})})
    for t, n in (("electric_furnace_coils", 2), ("charging_pad_ring", 3)):
        (ASSETS / f"textures/block/{t}.png.mcmeta").write_text(json.dumps({"animation": {"frametime": n, "interpolate": True}}, indent=2) + "\n")
    for name, item in (("electric_furnace", "electric_furnace_on"), ("crusher", "crusher_whole"), ("charging_pad", "charging_pad_on")):
        variants = {}
        for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            for active, suffix in (("false", ""), ("true", "_on")):
                variants[f"active={active},facing={facing}"] = {"model": f"nextech:block/{name}{suffix}", **({"y": y} if y else {})}
        (ASSETS / f"blockstates/{name}.json").write_text(json.dumps({"variants": variants}, indent=2) + "\n")
        (ASSETS / f"items/{name}.json").write_text(json.dumps({"model": {"type": "minecraft:model", "model": "nextech:block/" + item}}, indent=2) + "\n")
    for metal, ramp in DUSTS.items():
        dust(ramp).save(ASSETS / f"textures/item/{metal}_dust.png")
        (ASSETS / f"models/item/{metal}_dust.json").write_text(json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": f"nextech:item/{metal}_dust"}}, indent=2) + "\n")
        (ASSETS / f"items/{metal}_dust.json").write_text(json.dumps({"model": {"type": "minecraft:model", "model": f"nextech:item/{metal}_dust"}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
