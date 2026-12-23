#!/usr/bin/env python3
"""Generates the electric lamp's textures, block models and Blockbench sources.

A bright metal cage, as the generator's and battery's, around recessed frosted glass with a bulb
behind it. All six sides are alike: the lamp has no facing and hangs on ceilings and walls as well.

    python3 design/blockbench/generate_electric_lamp.py
"""
import json
import math

from nextech_style import (ASSETS, DIRECTIONS, G0, G1, K1, K2, K3, K3B, K4, box, canvas, px, rect, write_device)

BAR = 2   # the cage's bars, px
DEEP = 1  # how far the glass lies behind them


def cage():
    """A side of the cage, seen from outside: lit from above, a bolt in every corner."""
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 15, 16, 16, K1)
    rect(img, 0, 1, 1, 15, K3B)
    rect(img, 15, 1, 16, 15, K2)
    for x1, y1, x2, y2 in ((1, 1, 15, 2), (1, 14, 15, 15), (1, 2, 2, 14), (14, 2, 15, 14)):
        rect(img, x1, y1, x2, y2, K2)  # the inner edge, in the glass's shadow
    px(img, [(1, 1), (14, 1), (1, 14), (14, 14)], G1)
    return img


def mix(a, b, t):
    t = max(0, min(1, t))
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,)


def step(t, n):
    return math.floor(max(0, min(0.999, t)) * n) / (n - 1)  # few flat tones: pixel art, no smooth gradient


def glass(lit):
    img = canvas(G0)
    for y in range(1, 15):
        for x in range(1, 15):
            r = math.hypot(x - 7.5, y - 7.5)
            if lit:
                c = mix((255, 252, 232), (250, 178, 74), step((r - 1.6) / 7.4, 7))
            else:
                c = mix((98, 92, 80), (52, 50, 48), step((r - 1) / 8, 5))
            img.putpixel((x, y), c)
    if lit:
        rect(img, 6, 6, 10, 10, (255, 255, 250, 255))
        rect(img, 7, 5, 9, 11, (255, 255, 250, 255))
        rect(img, 5, 7, 11, 9, (255, 255, 250, 255))
    else:
        for x1, y1, x2, y2 in ((6, 5, 10, 11), (5, 6, 11, 10)):  # the cold bulb
            rect(img, x1, y1, x2, y2, (134, 124, 100, 255))
        rect(img, 6, 6, 10, 10, (152, 142, 116, 255))
        px(img, [(6, 6), (7, 6), (6, 7)], (190, 182, 158, 255))
        px(img, [(3, 5), (3, 4), (4, 3), (5, 3), (4, 4)], (150, 146, 136, 255))  # reflection
    return img


CAGE = {d: "cage" for d in DIRECTIONS}


def model(lit):
    pane = "glass_on" if lit else "glass"
    out = [box("glass", [DEEP] * 3, [16 - DEEP] * 3, {d: pane for d in DIRECTIONS}, light=15 if lit else 0, shade=not lit)]
    a, b = BAR, 16 - BAR
    for y in (0, b):
        name = "top" if y else "bottom"
        for z in (0, b):
            out.append(box(f"{name}_x_{z}", [0, y, z], [16, y + BAR, z + BAR], CAGE))
        for x in (0, b):
            out.append(box(f"{name}_z_{x}", [x, y, a], [x + BAR, y + BAR, b], CAGE, skip=("north", "south")))
    for x in (0, b):
        for z in (0, b):
            out.append(box(f"post_{x}_{z}", [x, a, z], [x + BAR, b, z + BAR], CAGE, skip=("up", "down")))
    return out


IMAGES = {"electric_lamp_cage": cage(), "electric_lamp": glass(False), "electric_lamp_on": glass(True)}
MODELS = {
    "electric_lamp": dict(elements=model(False), textures={"cage": "electric_lamp_cage", "glass": "electric_lamp"},
                          particle="electric_lamp", ao=False),
    "electric_lamp_on": dict(elements=model(True), textures={"cage": "electric_lamp_cage", "glass_on": "electric_lamp_on"},
                             particle="electric_lamp", ao=False),
}


def main():
    write_device(IMAGES, MODELS)
    # the item shows it lit, as the generator's: that is what one looks for
    (ASSETS / "items/electric_lamp.json").write_text(
        json.dumps({"model": {"type": "minecraft:model", "model": "nextech:block/electric_lamp_on"}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
