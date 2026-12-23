#!/usr/bin/env python3
"""Generates the laptop OS application icons (M12.2): 16 x 16 GUI sprites.

Every icon is the same graphite tile (rounded corners, 1 px dark edge, highlight row on top,
shadow row at the bottom) with one symbol in a 10 x 10 area (x/y 3..12) in its category accent
(docs/VISUAL_STYLE.md section 8). Output: assets/nextech/textures/gui/sprites/app/<name>.png,
used as the sprite id nextech:app/<name> (dev.nextech.mod.laptop.AppIcons).

    python3 design/blockbench/generate_app_icons.py
"""
from PIL import Image

from nextech_style import (AMBER, AMBER_HI, ASSETS, CYAN, CYAN_HI, G0, G1, G2, G3, G4, OK, PALE, PALE_HI, TEAL,
                           VIOLET, VIOLET_HI, FAULT, px, rect)

OUT = ASSETS / "textures/gui/sprites/app"
CLEAR = (0, 0, 0, 0)
TEAL_DIM = (26, 128, 104, 255)
RED_HI = (255, 128, 112, 255)


def tile():
    img = Image.new("RGBA", (16, 16), CLEAR)
    rect(img, 1, 0, 15, 16, G0)
    rect(img, 0, 1, 16, 15, G0)
    rect(img, 1, 1, 15, 15, G2)
    rect(img, 2, 1, 14, 2, G3)    # highlight
    rect(img, 2, 14, 14, 15, G1)  # shadow
    return img


def mask(img, rows, colours, ox=3, oy=3):
    """rows: strings; each character a key of colours ('.' = leave)."""
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((ox + x, oy + y), colours[ch])
    return img


def status():   # system information: a pulse line on a small screen
    img = tile()
    rect(img, 3, 3, 13, 13, G1)
    return mask(img, [
        "..........",
        "....#.....",
        "....#.....",
        "...#.#....",
        "...#.#....",
        "###...#.##",
        "......#.#.",
        "......##..",
        "..........",
        "hhhhhhhhhh",
    ], {"#": CYAN_HI, "h": G3})


def network():  # topology: a hub and four linked nodes
    return mask(tile(), [
        "##......##",
        "##......##",
        "..l....l..",
        "...l..l...",
        "....##....",
        "....##....",
        "...l..l...",
        "..l....l..",
        "##......##",
        "##......##",
    ], {"#": TEAL, "l": TEAL_DIM})


def messages():  # a speech bubble with three dots
    return mask(tile(), [
        "..........",
        ".hhhhhhhh.",
        "#########v",
        "##.##.##.v",
        "#########v",
        "#########v",
        ".vvvvvvvv.",
        ".#v.......",
        "#v........",
        "..........",
    ], {"#": VIOLET, "h": VIOLET_HI, "v": (110, 104, 196, 255)})


def files():  # a folder with a document in it
    return mask(tile(), [
        "..........",
        "###.......",
        "#hh#......",
        "#.wwwwww..",
        "##wwwwwwh#",
        "#hhhhhhhh#",
        "#########d",
        "#########d",
        "#c########",
        ".dddddddd.",
    ], {"#": PALE, "h": PALE_HI, "w": (236, 238, 242, 255), "d": (120, 126, 136, 255), "c": CYAN})


def redstone():  # control: a square signal wave
    img = tile()
    return mask(img, [
        "..........",
        "..........",
        "..hhhh....",
        "..#..#....",
        "..#..#.hhh",
        "..#..#.#..",
        "..#..#.#..",
        "hh#..###..",
        "..........",
        "..........",
    ], {"#": FAULT, "h": RED_HI})


def devices():  # device inventory: a chip with pins
    return mask(tile(), [
        "..p.p.p...",
        ".cccccccc.",
        "pcGGGGGGcp",
        ".cGhhGGGc.",
        "pcGhhGGGcp",
        ".cGGGGGGc.",
        "pcGGGGGGcp",
        ".cccccccc.",
        "..p.p.p...",
        "..........",
    ], {"c": CYAN, "G": G1, "h": CYAN_HI, "p": G4})


def automate():  # automation: a repeat cycle around a "run" mark
    return mask(tile(), [
        "...####.#.",
        "..#....###",
        ".#....####",
        "#.........",
        "#...#....#",
        "#...##...#",
        "#...#....#",
        ".#......#.",
        "..#....#..",
        "...####...",
    ], {"#": OK})


def energy():  # a lightning bolt
    return mask(tile(), [
        ".....###..",
        "....###...",
        "...###....",
        "..###.....",
        ".#######..",
        "....###...",
        "...###....",
        "..##......",
        ".##.......",
        "#.........",
    ], {"#": AMBER})


def power():  # the power monitor: a meter with a needle
    return mask(tile(), [
        "...gggg...",
        ".gg....gg.",
        ".g......g.",
        "g......a.g",
        "g.....aa.g",
        "g....aa..g",
        "g...hh...g",
        "....hh....",
        "..........",
        "gggggggggg",
    ], {"g": PALE, "a": AMBER, "h": AMBER_HI})


def config():  # network configuration: three sliders
    return mask(tile(), [
        "..........",
        "...##.....",
        "ll.##lllll",
        "...##.....",
        ".......##.",
        "lllllll##l",
        ".......##.",
        ".##.......",
        "l##lllllll",
        ".##.......",
    ], {"#": TEAL, "l": G4})


def services():  # hosted services: three service units with link lights
    return mask(tile(), [
        "hhhhhhhhhh",
        "#ss####.t#",
        "##########",
        "..........",
        "hhhhhhhhhh",
        "#ss####.t#",
        "##########",
        "..........",
        "hhhhhhhhhh",
        "#ss####.o#",
    ], {"#": G3, "h": G4, "s": G1, "t": TEAL, "o": OK, ".": G3})


def settings():  # a gear
    img = tile()
    return mask(img, [
        "....hh....",
        ".h.####.#.",
        "..######..",
        ".###..###.",
        "###....###",
        "###....###",
        ".###..###.",
        "..######..",
        ".#.####.#.",
        "....##....",
    ], {"#": PALE, "h": PALE_HI})


def notifications():  # system notifications (bell): the taskbar bell and the fallback icon
    return mask(tile(), [
        "....hh....",
        "...h##c...",
        "..h####c..",
        "..h####c..",
        "..h####c..",
        ".h######c.",
        "cccccccccc",
        "..........",
        "....oo....",
        "..........",
    ], {"#": CYAN, "h": CYAN_HI, "c": (40, 140, 168, 255), "o": CYAN_HI})


ICONS = {
    "status": status, "network": network, "messages": messages, "files": files, "redstone": redstone,
    "power": power, "config": config, "devices": devices, "automate": automate, "energy": energy,
    "services": services, "settings": settings, "notifications": notifications,
}

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, draw in ICONS.items():
        draw().save(OUT / (name + ".png"))
    print("wrote", len(ICONS), "app icons")
