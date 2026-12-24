"""Writes the 3D models of Malady's items with their textures. Run in the malady folder: python3 tools/item_models.py

A model is a list of boxes in the usual 16 x 16 x 16 space, the front to the south. Items with moving parts have several models ("frames"), and
dev.malady.client.animation.Holding says which one is seen. The models open in Blockbench, but this script writes over them."""
import json, math, os
from PIL import Image

ASSETS = "src/main/resources/assets/malady"
SIZE = 64

def rgb(colour):
    return tuple(int(colour[i:i + 2], 16) for i in (1, 3, 5))
def shade(colour, by):
    return tuple(max(0, min(255, round(c * by))) for c in (rgb(colour) if isinstance(colour, str) else colour))
def grain(*at):
    h = 7
    for a in at:
        h = (h * 374761393 + int(math.floor(a * 4)) * 668265263) & 0xffffffff
        h = ((h ^ h >> 13) * 1274126177) & 0xffffffff
    return ((h ^ h >> 16) & 1023) / 1023

def plain(colour, rough=0.06):
    """A paint: gives a colour for a place in the model and the side it is seen from."""
    return lambda x, y, z, side: shade(colour, 1 + rough * (2 * grain(x, y, z) - 1))

class Item:
    def __init__(self, name):
        self.name, self.frames = name, []
        self.image, self.faces, self.row, self.at, self.high = Image.new("RGBA", (SIZE, SIZE)), {}, 0, 0, 0
        self.frame()

    def frame(self):
        self.frames.append([])
        return self

    def place(self, pixels, w, h):
        """Puts the picture of a side on the texture; equal ones share a place."""
        key = (w, h, tuple(pixels))
        if key not in self.faces:
            if self.at + w > SIZE:
                self.row, self.at, self.high = self.row + self.high, 0, 0
            assert self.row + h <= SIZE, f"the texture of {self.name} is full"
            for i, p in enumerate(pixels):
                self.image.putpixel((self.at + i % w, self.row + i // w), p if len(p) == 4 else p + (255,))
            self.faces[key] = (self.at, self.row)
            self.at, self.high = self.at + w, max(self.high, h)
        return self.faces[key]

    def box(self, a, b, paint, turn=None, sides="north south east west up down"):
        """turn: axis, angle up to 45, origin"""
        (x0, y0, z0), (x1, y1, z1) = a, b
        faces = {}
        for side in sides.split():
            # where the picture's u and v run in the model, seen from outside
            start, u, v = {
                "south": ((x0, y1, z1), (x1 - x0, 0, 0), (0, y0 - y1, 0)), "north": ((x1, y1, z0), (x0 - x1, 0, 0), (0, y0 - y1, 0)),
                "east": ((x1, y1, z1), (0, 0, z0 - z1), (0, y0 - y1, 0)), "west": ((x0, y1, z0), (0, 0, z1 - z0), (0, y0 - y1, 0)),
                "up": ((x0, y1, z0), (x1 - x0, 0, 0), (0, 0, z1 - z0)), "down": ((x0, y0, z1), (x1 - x0, 0, 0), (0, 0, z0 - z1))}[side]
            w, h = (max(1, math.ceil(abs(sum(d)) - 0.01)) for d in (u, v))
            pixels = [paint(*(start[k] + u[k] * (i + 0.5) / w + v[k] * (j + 0.5) / h for k in range(3)), side) for j in range(h) for i in range(w)]
            left, top = self.place(pixels, w, h)
            s = 16 / SIZE
            faces[side] = {"uv": [left * s, top * s, (left + w) * s, (top + h) * s], "texture": "#0"}
        element = {"from": list(a), "to": list(b), "faces": faces}
        if turn:
            element["rotation"] = {"axis": turn[0], "angle": turn[1], "origin": list(turn[2])}
        self.frames[-1].append(element)

    def round(self, r, cut, y0, y1, paint, x=8, z=8):
        """An upright body with eight sides, more or less."""
        inner = r - cut
        self.box((x - r, y0, z - inner), (x + r, y1, z + inner), paint)
        self.box((x - inner, y0, z + inner), (x + inner, y1, z + r), paint, sides="south east west up down")
        self.box((x - inner, y0, z - r), (x + inner, y1, z - inner), paint, sides="north east west up down")

    def write(self, gui=(24, -32, 0), size=1.0, hand=0.32, lift=1.5, slots=False):
        for folder in ("textures/item", "models/item", "items"):
            os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)
        self.image.save(f"{ASSETS}/textures/item/{self.name}.png", optimize=True)
        show = lambda turn, move, scale: {"rotation": list(turn), "translation": list(move), "scale": [scale] * 3}
        display = {"gui": show(gui, (0, 0, 0), size), "ground": show((0, 0, 0), (0, 2, 0), 0.5), "fixed": show((0, 180, 0), (0, 0, 0), 0.9),
                   "head": show((0, 180, 0), (0, 13, 7), 1), "on_shelf": show((0, 180, 0), (0, 0, 0), 0.9),
                   "thirdperson_righthand": show((0, 0, 0), (0, lift, 0), hand), "thirdperson_lefthand": show((0, 0, 0), (0, lift, 0), hand),
                   "firstperson_righthand": show((0, -15, 0), (0, 3, 0), 0.6), "firstperson_lefthand": show((0, -15, 0), (0, 3, 0), 0.6)}
        names = [self.name + (f"_{i}" if i else "") for i in range(len(self.frames))]
        for name, elements in zip(names, self.frames):
            save(f"models/item/{name}", {"gui_light": "side", "textures": {"0": f"malady:item/{self.name}", "particle": f"malady:item/{self.name}"},
                                         "elements": elements, "display": display})
        model = lambda name: {"type": "minecraft:model", "model": f"malady:item/{name}"}
        chosen = model(names[0])
        if len(names) > 1:  # nothing moves in the slots, unless it says how much is left
            chosen = {"type": "minecraft:range_dispatch", "property": "malady:frame", "fallback": model(names[0]),
                      "entries": [{"threshold": i, "model": model(name)} for i, name in enumerate(names) if i]}
            if not slots:
                chosen = {"type": "minecraft:select", "property": "minecraft:display_context", "cases": [{"when": "gui", "model": model(names[0])}], "fallback": chosen}
        save(f"items/{self.name}", {"model": chosen})

def save(path, data):
    with open(f"{ASSETS}/{path}.json", "w") as out:
        json.dump(data, out, indent="\t")
        out.write("\n")

IRON, STEEL, WOOD, RED = "#d8dce2", "#9aa2ae", "#b08250", "#c23a32"

# ---------------------------------------------------------------- bandage: the strip is pulled out to the left

def gauze(x, y, z, side):
    if side in ("up", "down"):
        d = math.hypot(x - 8, z - 8)
        return shade("#8f887a", 1) if d < 1.2 else shade("#f4f0e6" if int(d + math.atan2(z - 8, x - 8) / math.tau) % 2 else "#cbc3b1", 1)
    edge = y < 5 or y > 11
    return shade("#d9d2c2" if edge else "#f4f0e6", 0.95 + 0.06 * (int(x + z + y) % 2))
bandage = Item("bandage")
for i, out in enumerate((1, 4, 8, 12)):
    if i:
        bandage.frame()
    bandage.round(5, 2, 4, 12, gauze)
    bandage.box((5 - out, 4, 13), (8, 12, 13.4), gauze)
bandage.write(gui=(35, 30, 0), size=1.05)

# ---------------------------------------------------------------- rags

def cloth(light, stain=None):
    def paint(x, y, z, side):
        if stain and grain(x // 2, z // 2, y // 3) < 0.36:
            return shade(stain[int(grain(x // 2, z // 2) * 9) % len(stain)], 0.9 + 0.2 * grain(x, y, z))
        across, along = int(x) % 5 == 1, int(z if side in ("up", "down") else y) % 5 == 1
        return shade(light, (0.8 if across and along else 0.89 if across or along else 1) + 0.05 * grain(x, y, z))
    return paint
for name, paint in (("rag", cloth("#ddd3bd")), ("dirty_rag", cloth("#a48d68", ("#6e2720", "#705a3a", "#5d4a30")))):
    rag = Item(name)
    rag.box((2, 6, 3), (14, 8, 13), paint)
    rag.box((3, 8, 3.5), (13, 9.6, 12), paint)
    rag.box((3.5, 9.6, 4), (10, 10.8, 11), paint, ("z", 4, (4, 9.6, 8)))
    rag.box((4, 1, 13), (12, 8, 13.6), paint, ("x", -10, (8, 8, 13)))  # hangs over the hand
    rag.box((13.6, 3, 5), (14.2, 8, 11), paint, ("z", 12, (14, 8, 8)))
    rag.write(gui=(32, -35, 0), size=1.05)

# ---------------------------------------------------------------- disinfectant

def label(x, y, z, side):
    glass = "#7cc4d4" if y > 8.5 else "#5fb0c4"
    if 2 <= y < 8 and side not in ("up", "down"):
        i = x - 8 if side in ("north", "south") else z - 8
        cross = side in ("north", "south") and (abs(i) < 1 and 3 <= y < 7 or abs(i) < 2 and 4 <= y < 6)
        return shade("#2f9450" if cross else "#3d8f9f" if y < 3 and abs(i) >= 2 or y >= 7 else "#f4f2ea", 0.97 + 0.05 * grain(x, y, z))
    shine = 1.25 if side == "south" and int(x) == 5 else 1
    return shade(glass, shine * (0.97 + 0.06 * grain(x, y, z)))
disinfectant = Item("disinfectant")
for opened in range(2):
    if opened:
        disinfectant.frame()
    disinfectant.round(4, 1, 0, 10, label)
    disinfectant.round(3, 1, 10, 11, label)
    disinfectant.round(1.5, 0.5, 11, 13, plain("#a9dfe8"))
    if not opened:
        disinfectant.round(2, 0.5, 12.5, 16, lambda x, y, z, side: shade("#3a5f8a", 0.85 if int(x + z) % 2 else 1.1))
disinfectant.write()

# ---------------------------------------------------------------- tweezers, the tips up

metal = lambda x, y, z, side: shade("#e8ecf2" if side in ("south", "up", "east") else "#7d8694", (0.7 if 4 < y < 8 and int(y * 2) % 2 else 1) + 0.05 * grain(x, y, z))
tweezers = Item("tweezers")
for i, angle in enumerate((11, 6, 2.5)):
    if i:
        tweezers.frame()
    tweezers.box((6.4, -0.5, 6.4), (9.6, 2, 9.6), metal)
    for side in (-1, 1):
        x = 8 + side * 0.85
        turn = ("z", -side * angle, (x, 1, 8))
        tweezers.box((x - 0.75, 1, 6.5), (x + 0.75, 9, 9.5), metal, turn)
        tweezers.box((x - 0.65, 9, 7), (x + 0.65, 13, 9), metal, turn)
        tweezers.box((x - 0.5, 13, 7.4), (x + 0.5, 16, 8.6), metal, turn)
tweezers.write(gui=(20, -25, -40), size=1.1)

# ---------------------------------------------------------------- suture kit: a spool with the needle; at work only the needle

steel = plain("#c9d0da", 0.05)
thread = lambda x, y, z, side: shade(RED, 1.08 if int(y * 2) % 2 else 0.8)
def needle(item, dx, dy, z):
    item.box((dx - 0.4, dy, z), (dx + 0.4, dy + 4, z + 0.8), steel, ("z", 38, (dx, dy, z)))
    item.box((dx - 0.4, dy - 4, z), (dx + 0.4, dy + 0.3, z + 0.8), steel)
    item.box((dx - 0.35, dy - 8, z), (dx + 0.35, dy - 3.8, z + 0.7), steel, ("z", 38, (dx, dy - 4, z)))
kit = Item("suture_kit")
ends = lambda x, y, z, side: shade(WOOD, 0.7 if math.hypot(x - 7, z - 8) < 1.2 and side in ("up", "down") else 0.92 + 0.12 * (int(x) % 2))
kit.round(5, 2, 1, 3, ends, x=7)
kit.round(3.5, 1, 3, 11, thread, x=7)
kit.round(5, 2, 11, 13, ends, x=7)
needle(kit, 8, 9, 11.8)
kit.box((10, 3, 11.8), (10.5, 12, 12.2), thread, ("z", -14, (10, 12, 12)))
kit.frame()
needle(kit, 9, 12, 7.6)  # the point up, in the fingers at the bottom
kit.box((5.8, 0, 7.8), (6.2, 5, 8.2), thread, ("z", 25, (6, 5, 8)))
kit.box((3.6, -5, 7.8), (4, 1, 8.2), thread, ("z", -10, (4, 1, 8)))
kit.write()

# ---------------------------------------------------------------- splint

plank = lambda x, y, z, side: shade(WOOD, (0.78 if grain(x, 1, z) > 0.62 or grain(x, y // 3, z) > 0.9 else 1) * (0.96 + 0.08 * grain(x, y, z)))
tie = lambda x, y, z, side: shade("#ece5d4", 0.86 if int(y * 2) % 3 == 0 else 1)
splint = Item("splint")
splint.box((3, -3, 7), (6, 19, 9), plank)
splint.box((10, -3, 7), (13, 19, 9), plank)
for y in (1, 12):
    splint.box((2.6, y, 6.6), (13.4, y + 3, 9.4), tie)
    splint.box((7, y + 0.4, 9.4), (9.4, y + 2.6, 10.6), tie)  # the knot
splint.box((7.2, 9, 9.6), (8.2, 13, 10), tie, ("z", -18, (8, 13, 10)))
splint.write(gui=(20, -25, -45), size=0.82, hand=0.36)

# ---------------------------------------------------------------- burn salve

def tin(x, y, z, side):
    i = x - 8 if side in ("north", "south") else z - 8
    if side in ("up", "down"):
        d = math.hypot(x - 8, z - 8)
        return shade("#f3d27c" if int(d * 1.2 + math.atan2(z - 8, x - 8) / 2) % 2 else "#e3b452", 1) if d < 4.4 else shade(STEEL, 1)
    flame = side in ("north", "south") and abs(i) < (2 if y < 6 else 1)
    return shade("#d8562c" if flame and 4 <= y < 8 else "#e2b04a" if 3.5 < y < 8.5 else "#a9762a", 0.95 + 0.08 * grain(x, y, z))
lid = lambda x, y, z, side: shade(IRON if side == "up" and 2.4 < math.hypot(x - 8, z - 8) < 3.6 else STEEL, (0.84 if side not in ("up", "down") and int(x + z) % 2 else 1.04))
salve = Item("burn_salve")
salve.round(5, 2, 3, 9, tin)
salve.round(5.4, 2, 8.6, 11, lid)
salve.frame().round(5, 2, 3, 9, tin)
salve.write(gui=(32, -32, 0), size=1.15)

# ---------------------------------------------------------------- painkillers

def jar(x, y, z, side):
    if side in ("up", "down"):
        inside = side == "up" and math.hypot(x - 8, z - 8) < 2.6
        return shade(("#f4f0e6" if grain(x, z, 3) > 0.5 else RED if grain(x, z, 3) > 0.25 else "#7a4a1a") if inside else "#e98a2e", 1)
    if 2 <= y < 8:
        i = x - 8 if side in ("north", "south") else z - 8
        pill = side in ("north", "south") and abs(i) < 2 and 4 <= y < 6
        return shade((RED if i < 0 else "#e0a090") if pill else RED if y >= 7 else "#f4f0e6", 0.97 + 0.05 * grain(x, y, z))
    return shade("#e98a2e", (1.2 if side == "south" and int(x) == 5 else 1) * (0.95 + 0.08 * grain(x, y, z)))
painkillers = Item("painkillers")
for opened in range(2):
    if opened:
        painkillers.frame()
    painkillers.round(4, 1, 0, 10, jar)
    painkillers.round(3, 1, 10, 11, jar)
    if not opened:
        painkillers.round(4, 1, 11, 15, lambda x, y, z, side: shade("#f0ece2", 0.82 if side not in ("up", "down") and int(x + z) % 2 else 1))
painkillers.write()

# ---------------------------------------------------------------- antibiotics: capsules in a card, one frame for every one that is gone

card = lambda x, y, z, side: shade("#c4cbd4", (0.86 if side == "north" and int(x + y) % 4 == 0 else 1.05 if side == "south" and int(y) % 4 == 3 else 0.97) + 0.04 * grain(x, y, z))
antibiotics = Item("antibiotics")
for gone in range(9):
    if gone:
        antibiotics.frame()
    antibiotics.box((2.5, 0, 7.6), (13.5, 16, 8.2), card)
    for k in range(4):
        for right, x in enumerate((3.4, 8.5)):
            y = 1.2 + 3.7 * k
            if 2 * (3 - k) + 1 - right < gone:  # from the top, the right one first
                antibiotics.box((x, y, 8.2), (x + 4, y + 2.2, 8.25), plain("#4a4f58"), sides="south")
            else:
                antibiotics.box((x, y, 8.2), (x + 4, y + 2.2, 9.9), lambda px, py, pz, side, x=x: shade("#f2c14e" if px < x + 2 else "#3f9a58", 1.18 if side == "up" else 1))
antibiotics.write(gui=(15, -28, -12), slots=True)

# ---------------------------------------------------------------- a single pill in the hand; no items, but looks for Holding

for name, one, two in (("painkiller_pill", "#f4f0e6", RED), ("antibiotics_pill", "#f2c14e", "#3f9a58")):
    pill = Item(name)
    half = lambda x, y, z, side, one=one, two=two: shade(one if x < 8 else two, 1.1 if side == "up" else 1)
    pill.box((3, 6, 6), (13, 10, 10), half)
    pill.box((2, 6.6, 6.6), (14, 9.4, 9.4), half)
    pill.write(hand=0.12, lift=0.4)

# ---------------------------------------------------------------- clean water: corked, open, and emptier with every sip

def glass(x, y, z, side):
    shine = side == "south" and (int(x) == 4 and 3 < y < 8 or int(x) == 6 and y > 10) or side == "east" and int(z) == 5 and 3 < y < 8
    return (255, 255, 255, 190) if shine else (196, 226, 236, 70)
def water(x, y, z, side):
    return shade("#6fb6ee" if side == "up" else "#3f86d8", (1.2 if side != "up" and grain(x, y, z) > 0.9 else 1) * (0.86 + 0.02 * y))
bottle = Item("clean_water_bottle")
for i, level in enumerate((9, 9, 6.5, 4, 0)):
    if i:
        bottle.frame()
    if level:  # before the glass, or it is not seen through it
        bottle.round(4.6, 2, 0.4, min(level, 8.6), water)
        if level > 8.6:
            bottle.round(2.6, 1, 8.6, 9.6, water)
    if not i:
        bottle.round(1.6, 0.5, 12.6, 16, lambda x, y, z, side: shade("#a87a48", 0.85 + 0.3 * grain(x, y, z)))
    bottle.round(5, 2, 0, 9, glass)
    bottle.round(3, 1, 9, 10.5, glass)
    bottle.round(2, 0.5, 10.5, 13, glass)
    bottle.round(2.5, 0.5, 13, 14, lambda x, y, z, side: (220, 240, 246, 170))
bottle.write()
