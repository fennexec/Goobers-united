#!/usr/bin/env python3
"""Generates the server's textures, block models and Blockbench sources (M12.1).

A rack server: brushed-metal cabinet, a front bezel with rack ears, a pull handle, three drive
bays and a vent strip; the back has a PSU with its fan grille and a centred port panel (lined up
with the 6 px cable core). The status lights are emissive elements that exist only in the powered
model; the textures show them dark, so the unpowered server reads as dead. Full cube; the
blockstate rotates the model for the facing (front = north in the model).

    python3 design/blockbench/generate_server.py
"""
from nextech_style import (G0, G1, G2, G3, G4, LED_OFF, brushed, canvas, cube_faces, element, frame, led,
                           px, rect, seam_h, seam_v, vents, write_device)

# front LED positions in texture pixels: (name, colour, x1, y1, x2, y2)
BAY_ROWS = (4, 7, 10)
FRONT_LEDS = [
    ("led_bay1", "teal", 10, 4, 11, 5), ("led_bay1_act", "warn", 11, 4, 12, 5),
    ("led_bay2", "teal", 10, 7, 11, 8),
    ("led_bay3", "teal", 10, 10, 11, 11),
    ("led_power", "ok", 10, 13, 12, 14),
]
BACK_LEDS = [  # link lights above the four ports
    ("led_port1", "teal", 6, 5, 7, 6), ("led_port2", "teal", 9, 5, 10, 6),
]


def front():
    img = canvas(G2)
    brushed(img, 1, 1, 15, 15, G2, G3)
    frame(img)
    # rack ears with screws and vertical pull handles
    for ex, hx in ((1, 2), (14, 13)):
        rect(img, ex, 2, ex + 1, 15, G1)
        px(img, [(ex, 3), (ex, 12)], G0)
        rect(img, hx, 4, hx + 1, 12, G4)
        px(img, [(hx, 3), (hx, 12)], G1)
    # drive caddies: light face, dark latch slot, LED spots (lit by the powered model's elements)
    rect(img, 4, 2, 12, 12, G0)
    for y in BAY_ROWS:
        rect(img, 4, y - 1, 12, y, G4)
        rect(img, 4, y, 12, y + 1, G3)
        rect(img, 4, y + 1, 12, y + 2, G2)
        rect(img, 5, y, 8, y + 1, G1)
    for _, _, x1, y1, x2, y2 in FRONT_LEDS:
        rect(img, x1, y1, x2, y2, LED_OFF)
    # intake slot and power button
    rect(img, 4, 13, 9, 14, G0)
    return img


def back():
    img = canvas(G2)
    brushed(img, 1, 1, 15, 15)
    frame(img)
    # PSU (left): dark module with a fan grille and a power socket
    rect(img, 1, 2, 5, 14, G1)
    for y in range(4, 10):
        for x in range(2, 4):
            img.putpixel((x, y), G0 if (x + y) % 2 else G2)
    rect(img, 2, 11, 4, 13, G0)
    img.putpixel((3, 11), G4)
    # port panel, centred on the cable core (x/y 5..11)
    rect(img, 5, 5, 11, 11, G1)
    for x in (6, 9):
        for y in (6, 9):
            rect(img, x, y, x + 2, y + 2, G0)
            img.putpixel((x, y), G3)
    for _, _, x1, y1, x2, y2 in BACK_LEDS:
        rect(img, x1, y1, x2, y2, LED_OFF)
    # exhaust grille (right)
    for y in range(3, 13, 2):
        rect(img, 12, y, 14, y + 1, G0)
    return img


def side():
    """Plain brushed panel with one seam; perforations at the rear edge (texture u 2..4; the west
    face's UV is mirrored so both sides have them at the back)."""
    img = canvas(G3)
    brushed(img, 1, 1, 15, 15)
    frame(img)
    seam_h(img, 8)
    for x in (2, 4):
        for y in range(3, 14, 2):
            if y not in (7, 9):
                img.putpixel((x, y), G1)
    return img


def top():
    img = canvas(G3)
    brushed(img, 1, 1, 15, 15)
    frame(img)
    seam_v(img, 8, 1, 15)
    vents(img, 3, 4, 7, 13, 2)
    vents(img, 10, 4, 14, 13, 2)
    return img


def bottom():
    img = canvas(G2)
    frame(img, bevel=G2)
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):  # feet
        rect(img, x, y, x + 1, y + 1, G0)
    return img


IMAGES = {
    "server_front": front(),
    "server_back": back(),
    "server_side": side(),
    "server_top": top(),
    "server_bottom": bottom(),
}

TEXTURES = {"front": "server_front", "back": "server_back", "side": "server_side", "top": "server_top",
            "bottom": "server_bottom"}

CABINET = element("cabinet", [0, 0, 0], [16, 16, 16], cube_faces(
    {"north": "front", "south": "back", "east": "side", "west": "side", "up": "top", "down": "bottom"},
    uvs={"west": [16, 0, 0, 16]}))

LEDS = [led(n, c, "north", *r) for n, c, *r in FRONT_LEDS] + [led(n, c, "south", *r) for n, c, *r in BACK_LEDS]

MODELS = {
    "server": dict(elements=[CABINET] + LEDS, textures={**TEXTURES, "indicators": "indicators"}, particle="server_side"),
    "server_off": dict(elements=[CABINET], textures=TEXTURES, particle="server_side"),
}

if __name__ == "__main__":
    write_device(IMAGES, MODELS)
