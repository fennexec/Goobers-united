#!/usr/bin/env python3
"""Generates the cable tool item texture (H2): 16 x 16, held diagonally like vanilla tools.

A graphite grip (lower left) and a brushed-metal head (upper right) with a teal network tip and a
small amber mark (the tool handles network and energy layers). Output:
assets/nextech/textures/item/cable_tool.png

    python3 design/blockbench/generate_cable_tool.py
"""
from PIL import Image

from nextech_style import AMBER, ASSETS, G0, G1, G2, G3, G4, TEAL

CLEAR = (0, 0, 0, 0)
TEAL_HI = (120, 236, 200, 255)


def main():
    img = Image.new("RGBA", (16, 16), CLEAR)
    put = img.putpixel
    # grip: two pixels wide, outlined, from (2,13) up to (7,8)
    for i in range(6):
        x, y = 2 + i, 13 - i
        put((x, y), G2)
        put((x + 1, y), G1)
        put((x, y - 1), G0)
        put((x + 1, y + 1), G0)
    put((1, 14), G0)
    put((2, 14), G0)
    put((1, 13), G0)
    put((3, 11), G3)  # grip highlights
    put((5, 9), G3)
    # head: a block from (7,4) to (11,8), rotated feel by a stepped outline
    for y in range(4, 9):
        for x in range(7, 12):
            put((x, y), G3 if (x + y) % 2 else G4)
    for x in range(7, 12):
        put((x, 3), G0)
        put((x, 9), G0)
    for y in range(4, 9):
        put((6, y), G0)
        put((12, y), G0)
    put((8, 5), AMBER)   # layer mark
    put((10, 7), G1)     # seam
    # network tip toward the upper right
    for x, y in ((12, 3), (13, 2), (14, 1)):
        put((x, y), TEAL)
    put((13, 3), TEAL_HI)
    put((12, 2), TEAL_HI)
    put((15, 0), G0)
    put((14, 0), G0)
    put((15, 1), G0)
    out = ASSETS / "textures/item/cable_tool.png"
    img.save(out)
    print(out)


if __name__ == "__main__":
    main()
