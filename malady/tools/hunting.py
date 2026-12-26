#!/usr/bin/env python3
"""Draws the hunting knife and the blood on the ground.  Run in the malady folder: python3 tools/hunting.py"""
import json, math, random
from PIL import Image

ASSETS = "src/main/resources/assets/malady"
rgb = lambda s: tuple(int(s[i:i + 2], 16) for i in (1, 3, 5))

def save(path, content):
    with open(f"{ASSETS}/{path}.json", "w") as f:
        f.write(json.dumps(content, indent="\t") + "\n")

# ---------------------------------------------------------------- knife: a drop point with a belly, a brass guard and a handle of horn, along the diagonal like all tools
COLOURS = {"o": "#2b2b2b", "l": "#ffffff", "s": "#d8d8d8", "m": "#a8a8a8", "d": "#6f6f6f", "g": "#c9973a", "G": "#7a5518", "h": "#8a5a34", "H": "#5a3820", "x": "#2c1a0e", "w": "#b88a5c"}
KNIFE = """
................
............oo..
...........olso.
..........olsmo.
.........olsmdo.
........olsmdo..
.......olsmdo...
......olsmdo....
.....golmdo.....
......gGdo......
......wgGo......
....xwhHgG......
...xwhHx........
..xwhHx.........
..xhHx..........
...xx...........
""".strip().split("\n")
picture = Image.new("RGBA", (16, 16))
for y, row in enumerate(KNIFE):
    for x, c in enumerate(row):
        if c != ".":
            picture.putpixel((x, y), rgb(COLOURS[c]) + (255,))
picture.save(f"{ASSETS}/textures/item/hunting_knife.png")
save("models/item/hunting_knife", {"parent": "minecraft:item/handheld", "textures": {"layer0": "malady:item/hunting_knife"}})
save("items/hunting_knife", {"model": {"type": "minecraft:model", "model": "malady:item/hunting_knife"}})

# ---------------------------------------------------------------- blood: white shapes, coloured by what it comes from. See the cells in client/hunting/Blood
S = 16
sheet = Image.new("RGBA", (4 * S, 2 * S))
noise = random.Random(11)

def blob(cell, circles, froth=False, bits=False, edge=0.8):
    for y in range(S):
        for x in range(S):
            inside = max(((r - math.hypot(x + .5 - cx, y + .5 - cy)) for cx, cy, r in circles), default=-1)
            if inside <= 0:
                continue
            shade = edge if inside < 1 else 1.0  # a darker rim, where it dries first
            shade *= noise.uniform(.92, 1)
            alpha = 255
            if froth and noise.random() < .28:
                shade, alpha = 1.0, 120  # bubbles
            colour = (int(255 * shade),) * 3
            if bits and noise.random() < .12:
                colour = (190, 235, 120)
            sheet.putpixel((cell % 4 * S + x, cell // 4 * S + y), colour + (alpha,))

def splash(seed, middle, drops, far):
    r = random.Random(seed)
    circles = [(8, 8, middle)]
    for _ in range(drops):
        a, d = r.uniform(0, math.tau), r.uniform(middle * .8, far)
        circles.append((8 + d * math.cos(a), 8 + d * math.sin(a), r.uniform(.8, 1.9) * (1.2 - d / 12)))
    return circles

blob(0, splash(3, 3.6, 9, 7))
blob(1, splash(8, 2.8, 12, 7))
blob(2, splash(21, 4.2, 7, 7))
blob(3, [(8, 8, 5), (10, 10, 4)])
blob(4, [(8, 8, 6.4), (5, 6, 3.6), (11, 10, 4), (10, 4.5, 2.6), (5, 11.5, 2.8)])
blob(5, splash(14, 3.4, 16, 7.2), froth=True)
blob(6, splash(17, 3.8, 9, 7), bits=True)
for y in range(S):
    for x in range(S):
        sheet.putpixel((3 * S + x, S + y), (255, 255, 255, 255))
sheet.save(f"{ASSETS}/textures/entity/blood.png")
