"""What item_models.py and device_models.py have in common: boxes with painted sides, all on one texture."""
import json, math, os
from PIL import Image

ASSETS = "src/main/resources/assets/malady"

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
    def __init__(self, name, size=64):
        self.name, self.frames, self.size = name, [], size
        self.image, self.faces, self.row, self.at, self.high = Image.new("RGBA", (size, size)), {}, 0, 0, 0
        self.frame()

    def frame(self):
        self.frames.append([])
        return self

    def place(self, pixels, w, h):
        """Puts the picture of a side on the texture; equal ones share a place."""
        key = (w, h, tuple(pixels))
        if key not in self.faces:
            if self.at + w > self.size:
                self.row, self.at, self.high = self.row + self.high, 0, 0
            assert self.row + h <= self.size, f"the texture of {self.name} is full"
            for i, p in enumerate(pixels):
                self.image.putpixel((self.at + i % w, self.row + i // w), p if len(p) == 4 else p + (255,))
            self.faces[key] = (self.at, self.row)
            self.at, self.high = self.at + w, max(self.high, h)
        return self.faces[key]

    def box(self, a, b, paint, turn=None, sides="north south east west up down", glow=0):
        """turn: axis, angle up to 45, origin; glow: light it gives by itself, up to 15"""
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
            s = 16 / self.size
            faces[side] = {"uv": [left * s, top * s, (left + w) * s, (top + h) * s], "texture": "#0"}
        element = {"from": list(a), "to": list(b), "faces": faces}
        if turn:
            element["rotation"] = {"axis": turn[0], "angle": turn[1], "origin": list(turn[2])}
        if glow:
            element["light_emission"], element["shade"] = glow, False
        self.frames[-1].append(element)

    def round(self, r, cut, y0, y1, paint, x=8, z=8):
        """An upright body with eight sides, more or less."""
        inner = r - cut
        self.box((x - r, y0, z - inner), (x + r, y1, z + inner), paint)
        self.box((x - inner, y0, z + inner), (x + inner, y1, z + r), paint, sides="south east west up down")
        self.box((x - inner, y0, z - r), (x + inner, y1, z - inner), paint, sides="north east west up down")

    def write(self, gui=(24, -32, 0), size=1.0, hand=0.32, lift=1.5, slots=False, first=0.6):
        for folder in ("textures/item", "models/item", "items"):
            os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)
        self.image.save(f"{ASSETS}/textures/item/{self.name}.png", optimize=True)
        show = lambda turn, move, scale: {"rotation": list(turn), "translation": list(move), "scale": [scale] * 3}
        display = {"gui": show(gui, (0, 0, 0), size), "ground": show((0, 0, 0), (0, 2, 0), 0.5), "fixed": show((0, 180, 0), (0, 0, 0), 0.9),
                   "head": show((0, 180, 0), (0, 13, 7), 1), "on_shelf": show((0, 180, 0), (0, 0, 0), 0.9),
                   "thirdperson_righthand": show((0, 0, 0), (0, lift, 0), hand), "thirdperson_lefthand": show((0, 0, 0), (0, lift, 0), hand),
                   "firstperson_righthand": show((0, -15, 0), (0, 3, 0), first), "firstperson_lefthand": show((0, -15, 0), (0, 3, 0), first)}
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
