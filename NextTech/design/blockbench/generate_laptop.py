#!/usr/bin/env python3
"""Generates the laptop's textures, block models and Blockbench sources (M12.1, third pass M12.3).

A dark slab in a bright metal rim, as the battery. Closed (`laptop`, switched off): the lid with its
mark. Open (`laptop_on`): backlit keyboard and trackpad; the mark on the lid's back
glows. The display shows an empty desktop: near the player LaptopRenderer draws the real one over it. Footprint and outer bounds are unchanged from M8 (base 2..14 x 2..12, 1 px; lid 1 px; the
open lid leans back 22.5 degrees about its hinge). The lid is one part turning about LID_PIVOT:
0 degrees upright, LID_OPEN_ANGLE as shown open, -90 closed.

    python3 design/blockbench/generate_laptop.py
"""
from nextech_style import (CYAN, CYAN_HI, G0, G1, G2, G3, K2, K3, K4, LED_OFF, OK, canvas, element, face, led_uv, px, rect,
                           write_device)

LID_PIVOT = [8, 1.5, 11.5]   # the hinge axis: at -90 degrees the lid lies on the base
LID_OPEN_ANGLE = 22.5
KEY = (58, 62, 69, 255)
GLOW = (24, 104, 124, 255)     # key light between the keys
DESK = [(18, 48, 42, 255), (15, 41, 36, 255), (13, 34, 30, 255), (10, 26, 23, 255)]  # wallpaper, top to bottom


def casing():
    img = canvas(G1)
    rect(img, 3, 3, 13, 11, G2)
    px(img, [(3, 3), (12, 3), (3, 10), (12, 10)], G0)  # feet
    return img


def edges():
    """1 px edge strips: v0 base front, v2 base sides (ports), v4 hinge, v6 lid edge, v8 base back."""
    img = canvas(G1)
    rect(img, 0, 0, 16, 1, K2)
    rect(img, 6, 0, 10, 1, K3)                     # opening notch
    rect(img, 0, 2, 16, 3, K2)
    px(img, [(4, 2), (5, 2), (7, 2)], G0)          # ports
    rect(img, 0, 4, 16, 5, K3)
    rect(img, 0, 5, 16, 6, G2)
    rect(img, 0, 6, 16, 7, K3)
    rect(img, 0, 8, 16, 9, G2)
    for x in range(4, 12, 2):
        img.putpixel((x, 8), G0)
    return img


# the N, 4 x 6 px; upright for someone looking at the open lid's back
MARK = [(6, v) for v in range(4, 10)] + [(9, v) for v in range(4, 10)] + [(7, 5), (7, 6), (8, 7), (8, 8)]


def lid(mark):
    img = canvas(G2)
    rect(img, 2, 2, 14, 12, K2)
    rect(img, 2, 2, 14, 3, K3)
    rect(img, 3, 3, 13, 11, G2)
    rect(img, 3, 3, 13, 4, G3)
    px(img, MARK, mark)
    return img


def mark():
    """The glowing mark alone, on nothing."""
    img = canvas((0, 0, 0, 0))
    px(img, MARK, CYAN_HI)
    return img


def deck():
    """Top of the open base: keyboard at the back (v 6..11), trackpad at the front (v 3..5)."""
    img = canvas(G2)
    rect(img, 2, 2, 14, 12, K2)
    rect(img, 2, 2, 14, 3, K3)                     # palm edge catches the light
    rect(img, 3, 6, 13, 11, G1)
    rect(img, 6, 3, 10, 5, K3)                     # trackpad
    rect(img, 6, 3, 10, 4, K4)
    return img


def keys(glow=GLOW):
    """The keyboard: keys on glowing rows, or on dark ones when off."""
    img = canvas(glow)
    for v in (6, 8, 10):
        for x in range(3, 13):
            img.putpixel((x, v), KEY if (x + v // 2) % 4 else G3)
    rect(img, 5, 10, 11, 11, G3)                   # space bar
    return img


def screen():
    """The whole display, seen from afar: the desktop of the laptop's screen (LaptopScreen's colours)."""
    img = canvas(DESK[0])
    for y in range(15):
        rect(img, 0, y, 16, y + 1, DESK[y // 4])
    for x, y, c in ((1, 1, CYAN), (1, 4, OK), (1, 7, CYAN_HI), (1, 10, (255, 166, 36, 255)), (4, 1, OK), (4, 4, CYAN)):
        rect(img, x, y, x + 1, y + 2, c)
    rect(img, 0, 15, 16, 16, (16, 28, 23, 255))    # taskbar
    px(img, [(0, 15), (2, 15), (3, 15)], CYAN)
    return img


def bezel():
    img = canvas(G0)
    rect(img, 2, 3, 14, 4, G1)
    img.putpixel((8, 3), LED_OFF)                  # webcam
    rect(img, 2, 12, 14, 13, G1)
    return img


IMAGES = {"laptop_casing": casing(), "laptop_edges": edges(), "laptop_lid": lid(K4), "laptop_mark": mark(), "laptop_deck": deck(),
          "laptop_keys": keys(), "laptop_keys_off": keys(G0), "laptop_screen": screen(), "laptop_bezel": bezel()}


def base(top):
    return element("base", [2, 0, 2], [14, 1, 12], {
        "north": face("edges", [2, 0, 14, 1]), "south": face("edges", [2, 8, 14, 9]),
        "east": face("edges", [2, 2, 12, 3]), "west": face("edges", [2, 2, 12, 3]),
        "up": face(top, [2, 2, 14, 12]), "down": face("casing", [2, 2, 14, 12], "down")})


LID = element("lid", [2, 1, 11], [14, 11, 12], {
    "north": face("bezel", [2, 3, 14, 13]), "south": face("lid", [2, 2, 14, 12]),
    "east": face("edges", [0, 6, 10, 7], rotation=90), "west": face("edges", [0, 6, 10, 7], rotation=90),
    "up": face("edges", [2, 6, 14, 7]), "down": face("edges", [2, 6, 14, 7])})
DISPLAY = element("display", [2.5, 3, 10.95], [13.5, 9.5, 11], {"north": face("screen", [0, 0, 16, 16])}, light=13, shade=False)
MARK_GLOW = element("mark", [2, 1, 12], [14, 11, 12.03], {"south": face("mark", [2, 2, 14, 12])}, light=15, shade=False)
HINGE = element("hinge", [3.5, 0.5, 11.1], [12.5, 2, 12.25], {
    "north": face("edges", [3, 4, 12, 6]), "south": face("edges", [3, 4, 12, 6]), "up": face("edges", [3, 4, 12, 5]),
    "east": face("edges", [0, 4, 1, 6]), "west": face("edges", [0, 4, 1, 6])})
KEYS = element("keys", [3, 1, 6], [13, 1.05, 11], {"up": face("keys", [3, 6, 13, 11])}, light=9, shade=False)
KEYS_OFF = element("keys", [3, 1, 6], [13, 1.05, 11], {"up": face("keys_off", [3, 6, 13, 11])})
POWER_LED = element("power_led", [3, 0.25, 1.95], [4, 0.75, 2], {"north": face("indicators", led_uv("ok"))}, light=15, shade=False)

ALL_TEXTURES = {k: "laptop_" + k for k in ("casing", "edges", "lid", "mark", "deck", "keys", "keys_off", "screen", "bezel")} | {"indicators": "indicators"}


def part(*elements):
    used = {f["texture"] for e in elements for f in e["faces"].values()}
    return dict(elements=list(elements), textures={k: v for k, v in ALL_TEXTURES.items() if k in used}, particle="laptop_casing", ao=False)


OPEN = {"angle": LID_OPEN_ANGLE, "axis": "x", "origin": LID_PIVOT}
# The block models are the base; LaptopRenderer draws the lid parts, upright here, turned about LID_PIVOT.
MODELS = {
    "laptop": part(base("deck"), KEYS_OFF, HINGE),
    "laptop_on": part(base("deck"), KEYS, HINGE, POWER_LED),
    "laptop_lid": part(LID),
    "laptop_lid_screen": part(DISPLAY, MARK_GLOW),
    "laptop_whole": part(base("deck"), KEYS, HINGE, POWER_LED, *(dict(e, rotation=OPEN) for e in (LID, DISPLAY, MARK_GLOW))),  # the item
}

if __name__ == "__main__":
    write_device(IMAGES, MODELS)
