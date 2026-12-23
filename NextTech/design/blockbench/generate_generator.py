#!/usr/bin/env python3
"""Generates the generator's textures, block models, block state and Blockbench sources.

A dark engine block in a bright metal frame, as the battery. Front (north): a firebox window in a
metal door, with a moving flame while it burns, beside a four-segment amber fuel gauge. Back: the
fan and the power socket; sides: cooling fins; top: the exhaust grille. The gauge's segments are
models of their own, shown by the block state's `fuel` (0-4).

    python3 design/blockbench/generate_generator.py
"""
import json
import math

from nextech_style import (AMBER, ASSETS, G0, G1, G2, G3, HAZARD, K1, K2, K3, K4, LED_OFF, OK, SCREEN, SCREEN_GLARE, canvas, glow,
                           box, led_at, parts, px, rect, solid, vents, write_device)

FRAMES = 12
FIRE = (3, 4, 10, 12)       # the window, front view (u right, v down)
GAUGE = (11, 14)            # the gauge's columns
SEGMENTS = [(10, 12), (8, 10), (6, 8), (4, 6)]  # rows of fuel 1..4, bottom to top


def frame_side():
    """The metal frame, seen from any side: lit from above, dark at the foot."""
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 1, 16, 2, K2)
    rect(img, 0, 14, 16, 15, K2)
    rect(img, 0, 15, 16, 16, K1)
    for y in range(2, 14):
        px(img, [(1, y), (14, y)], K2)
    px(img, [(0, 1), (15, 1), (0, 14), (15, 14)], G1)  # bolts
    return img


def body():
    img = canvas(G2)
    rect(img, 1, 2, 15, 3, G1)
    return img


def front():
    img = body()
    u1, v1, u2, v2 = FIRE
    rect(img, u1, v1, u2, v2, SCREEN)
    px(img, [(u1 + 1, v1 + 2), (u1 + 2, v1 + 1), (u1 + 1, v1 + 3), (u1 + 2, v1 + 2), (u1 + 3, v1 + 1)], SCREEN_GLARE)
    for u in range(u1 + 1, u2 - 1, 2):
        px(img, [(u, v2 - 1)], G3)  # the grate
    rect(img, GAUGE[0], 4, GAUGE[1], 12, G0)
    for a, b in SEGMENTS:
        rect(img, GAUGE[0], a, GAUGE[1], b - 1, LED_OFF)
    return img


def side():
    img = body()
    rect(img, 3, 4, 13, 13, G1)
    for u in range(3, 13, 2):   # cooling fins
        rect(img, u, 4, u + 1, 13, G3)
        px(img, [(u, 4)], K2)
    return img


def back():
    img = body()
    for y in range(4, 13):      # fan
        for x in range(3, 13):
            r = math.hypot(x - 7.5, y - 8)
            if r < 4.6:
                blade = int((math.atan2(y - 8, x - 7.5) + r * 0.35) / (math.pi / 3)) % 2
                img.putpixel((x, y), K2 if 3.7 < r else (G0 if blade else G3))
    rect(img, 7, 7, 9, 9, K3)
    return img


def top():
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 0, 1, 16, K4)
    rect(img, 0, 15, 16, 16, K2)
    rect(img, 15, 0, 16, 16, K2)
    rect(img, 2, 2, 14, 14, G2)
    rect(img, 3, 3, 13, 8, G0)
    vents(img, 3, 3, 13, 8, 2, G3)
    for x, y in ((8, 9), (7, 10), (8, 10), (7, 11), (8, 11), (9, 11), (8, 12), (7, 13)):  # lightning mark
        img.putpixel((x, y), HAZARD)
    return img


def bottom():
    img = canvas(K1)
    rect(img, 2, 2, 14, 14, G1)
    return img


def fire():
    """The flame, one picture per frame below the other; every tongue loops within FRAMES."""
    out = canvas(SCREEN).resize((16, 16 * FRAMES))
    u1, v1, u2, v2 = FIRE
    ramp = [(120, 30, 8, 255), (200, 70, 12, 255), AMBER, (255, 214, 96, 255), (255, 246, 200, 255)]
    for f in range(FRAMES):
        t = 2 * math.pi * f / FRAMES
        for u in range(u1, u2):
            i = u - u1
            h = 4.6 - abs(i - 3) * 0.75 + 1.3 * math.sin(t + i * 1.9) + 0.8 * math.sin(2 * t + i * 2.7)
            for v in range(v1, v2):
                up = v2 - 1 - v
                heat = (h - up) / 1.3
                c = SCREEN if heat < -0.7 else (44, 18, 12, 255) if heat < 0 else ramp[min(4, int(heat))]
                out.putpixel((u, v + 16 * f), c)
    return out


IMAGES = {"generator_frame": frame_side(), "generator_front": front(), "generator_side": side(), "generator_back": back(),
          "generator_top": top(), "generator_bottom": bottom(), "generator_fire": fire(), "device_parts": parts()}

FRAME = {d: "frame" for d in ("north", "south", "east", "west")}


def shell():
    out = [
        box("foot", [0, 0, 0], [16, 2, 16], {**FRAME, "up": "frame", "down": "bottom"}),
        box("engine", [1, 2, 1], [15, 14, 15], {"north": "front", "south": "back", "east": "side", "west": "side"}),
        box("lid", [0, 14, 0], [16, 16, 16], {**FRAME, "up": "top", "down": "frame"}),
    ]
    for x in (0, 14):
        for z in (0, 14):
            out.append(box(f"post_{x}_{z}", [x, 2, z], [x + 2, 14, z + 2], FRAME))
    u1, v1, u2, v2 = FIRE       # the door's rim stands proud of the engine
    for name, a, b, c, d in (("rim_top", u1 - 1, v1 - 1, u2 + 1, v1), ("rim_bottom", u1 - 1, v2, u2 + 1, v2 + 1),
                             ("rim_left", u1 - 1, v1, u1, v2), ("rim_right", u2, v1, u2 + 1, v2)):
        out.append(metal(name, [16 - c, 16 - d, 0.3], [16 - a, 16 - b, 1]))
    out.append(metal("socket", [6, 3, 15], [10, 5, 15.7]))
    return out


def metal(name, frm, to):
    return solid(name, frm, to, "k3")


SHELL_TEXTURES = {"frame": "generator_frame", "front": "generator_front", "side": "generator_side", "back": "generator_back",
                  "top": "generator_top", "bottom": "generator_bottom", "device_parts": "device_parts"}
BURNING = [glow("fire", "north", 1, *FIRE, "fire", light=15), led_at("led_power", "ok", "north", 0, 12, 14.5, 13, 15.5)]


def segment(n):
    a, b = SEGMENTS[n - 1]
    return led_at(f"fuel_{n}", "amber", "north", 1, GAUGE[0], a, GAUGE[1], b - 1, light=10)


LIT = {**SHELL_TEXTURES, "fire": "generator_fire", "indicators": "indicators"}
MODELS = {
    "generator": dict(elements=shell(), textures=SHELL_TEXTURES, particle="generator_frame", ao=False),
    "generator_on": dict(elements=shell() + BURNING, textures=LIT, particle="generator_frame", ao=False),
    "generator_whole": dict(elements=shell() + BURNING + [segment(n) for n in (1, 2, 3)], textures=LIT, particle="generator_frame", ao=False),
    **{f"generator_fuel_{n}": dict(elements=[segment(n)], textures={"indicators": "indicators"}, particle="generator_frame", ao=False)
       for n in (1, 2, 3, 4)},
}


def main():
    write_device(IMAGES, MODELS)
    (ASSETS / "textures/block/generator_fire.png.mcmeta").write_text(
        json.dumps({"animation": {"frametime": 2, "interpolate": True}}, indent=2) + "\n")
    when = []
    for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        turn = {"y": y} if y else {}
        for active, name in (("false", "generator"), ("true", "generator_on")):
            when.append({"when": {"facing": facing, "active": active}, "apply": {"model": "nextech:block/" + name, **turn}})
        for n in (1, 2, 3, 4):
            when.append({"when": {"facing": facing, "fuel": "|".join(str(k) for k in range(n, 5))},
                          "apply": {"model": f"nextech:block/generator_fuel_{n}", **turn}})
    (ASSETS / "blockstates/generator.json").write_text(json.dumps({"multipart": when}, indent=2) + "\n")
    (ASSETS / "items/generator.json").write_text(
        json.dumps({"model": {"type": "minecraft:model", "model": "nextech:block/generator_whole"}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
