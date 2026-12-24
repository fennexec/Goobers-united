"""Writes what belongs to wood and fire: split logs, the trowel, the tags and the files of the blocks that are drawn by dev.malady.client.hearth.
Run in the malady folder: python3 tools/hearth.py"""
from modelling import *

DATA = "src/main/resources/data"
WOODS = ["oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak"]

def data(path, content):
    os.makedirs(os.path.dirname(f"{DATA}/{path}"), exist_ok=True)
    with open(f"{DATA}/{path}.json", "w") as out:
        json.dump(content, out, indent="\t")
        out.write("\n")
for folder in ("models/item", "models/block", "items", "blockstates"):
    os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)

# ---------------------------------------------------------------- split logs, one for each wood, with Minecraft's own textures

def show(turn, move, scale):
    return {"rotation": turn, "translation": move, "scale": [scale] * 3}
side = lambda uv, texture, turn=0: {"uv": uv, "texture": texture, **({"rotation": turn} if turn else {})}
save("models/item/split_log", {
    "gui_light": "side", "textures": {"particle": "#bark"},
    "elements": [{"from": [1, 6, 6], "to": [15, 10.5, 10.5], "faces": {
        "down": side([4, 1, 8, 15], "#bark", 90), "north": side([8, 1, 12, 15], "#bark", 90), "up": side([4, 1, 8, 15], "#wood", 90), "south": side([9, 1, 13, 15], "#wood", 90),
        "west": side([1, 1, 7, 7], "#end"), "east": side([1, 1, 7, 7], "#end")}}],
    "display": {"gui": show([28, -38, 0], [0, 0, 0], 1.05), "ground": show([0, 0, 0], [0, 1, 0], 0.62), "fixed": show([0, 180, 0], [0, 0, 0], 1), "on_shelf": show([0, 180, 0], [0, 0, 0], 1),
                "head": show([0, 0, 0], [0, 10, 0], 1), "thirdperson_righthand": show([0, 80, 0], [0, 1, 1], 0.6), "thirdperson_lefthand": show([0, 80, 0], [0, 1, 1], 0.6),
                "firstperson_righthand": show([5, 60, 0], [1, 2.5, 0], 0.62), "firstperson_lefthand": show([5, 60, 0], [1, 2.5, 0], 0.62)}})
model = lambda name: {"type": "minecraft:model", "model": f"malady:item/{name}"}
for wood in WOODS:
    save(f"models/item/split_log_{wood}", {"parent": "malady:item/split_log", "textures": {
        "bark": f"minecraft:block/{wood}_log", "wood": f"minecraft:block/stripped_{wood}_log", "end": f"minecraft:block/{wood}_log_top"}})
save("items/split_log", {"model": {"type": "minecraft:select", "property": "minecraft:component", "component": "malady:wood",
                                   "cases": [{"when": f"minecraft:{wood}_log", "model": model(f"split_log_{wood}")} for wood in WOODS], "fallback": model("split_log_oak")}})

# ---------------------------------------------------------------- trowel: held like a tool

# In the colours of Minecraft's iron tools
PALETTE = {"a": "#444444", "b": "#181818", "c": "#ffffff", "d": "#c1c1c1", "e": "#d8d8d8", "m": "#969696", "f": "#493615", "g": "#896727", "h": "#281e0b", "i": "#684e1e"}
# The handle goes along the diagonal; the blade is the same on both sides of it, but lit from above
picture = Image.new("RGBA", (16, 16))
def dot(x, y, c):
    picture.putpixel((x, y), rgb(PALETTE[c]) + (255,))
def blade(x, y):  # along the diagonal from the neck, and across it
    along, across = (x - y) / 2, (x + y - 15) / 2
    return 0.4 <= along <= 6 and abs(across) <= 2.9 * (6.3 - along) / 5.9 + 0.1
for y in range(16):
    for x in range(16):
        if blade(x, y):
            across = (x + y - 15) / 2
            if all(blade(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                dot(x, y, "c" if across < -0.9 else "e" if across < 0.4 else "d" if across < 1.2 else "m")
            else:
                dot(x, y, "a" if across < 0 else "b")
for x, y, c in ((7, 8, "m"), (6, 8, "a"), (7, 9, "b"), (5, 9, "f"), (6, 9, "g"), (6, 10, "h"), (4, 10, "f"), (5, 10, "i"), (5, 11, "h"), (3, 11, "f"), (4, 11, "g"), (4, 12, "h"),
                (2, 12, "f"), (3, 12, "i"), (3, 13, "h"), (2, 13, "g"), (1, 13, "f"), (2, 14, "h"), (1, 14, "h")):
    dot(x, y, c)
picture.save(f"{ASSETS}/textures/item/trowel.png")
save("models/item/trowel", {"parent": "minecraft:item/handheld", "textures": {"layer0": "malady:item/trowel"}})
save("items/trowel", {"model": model("trowel")})

# ---------------------------------------------------------------- fire: tongues that rise, as one over the whole width of a fireplace

import math, random

class Noise:
    """Smooth noise that repeats after so many cells."""
    def __init__(self, seed, across, up):
        r = random.Random(seed)
        self.across, self.up = across, up
        self.cells = [[r.random() for _ in range(across)] for _ in range(up)]

    def at(self, x, y):
        fx, fy = math.floor(x), math.floor(y)
        sx, sy = (t * t * (3 - 2 * t) for t in (x - fx, y - fy))
        c = lambda i, j: self.cells[(fy + j) % self.up][(fx + i) % self.across]
        return (c(0, 0) * (1 - sx) + c(1, 0) * sx) * (1 - sy) + (c(0, 1) * (1 - sx) + c(1, 1) * sx) * sy

os.makedirs(f"{ASSETS}/textures/block", exist_ok=True)
def animated(name, frames, time, smooth=False):
    wide, high = frames[0].size
    strip = Image.new("RGBA", (wide, high * len(frames)))
    for i, frame in enumerate(frames):
        strip.paste(frame, (0, i * high))
    strip.save(f"{ASSETS}/textures/block/{name}.png")
    with open(f"{ASSETS}/textures/block/{name}.png.mcmeta", "w") as out:
        json.dump({"animation": {"width": wide, "height": high, "frametime": time, **({"interpolate": True} if smooth else {})}}, out)
        out.write("\n")

FIRE = [(0.10, "#a33403"), (0.22, "#c85a05"), (0.36, "#e07c12"), (0.52, "#f0a024"), (0.72, "#f6c440"), (0.98, "#fbe07a"), (9, "#fef6cf")]
FRAMES = 32
def fire(name, wide, high, seed, tall, edge):
    big, small, sway = Noise(seed, wide // 4, 8), Noise(seed + 1, wide // 2, 24), Noise(seed + 2, max(2, wide // 8), 4)
    frames = []
    for f in range(FRAMES):
        frame = Image.new("RGBA", (wide, high))
        for y in range(high):
            up = high - 1 - y
            for x in range(wide):
                lean = 2.2 * (sway.at(x / 8, (up / 8 - f * 4 / FRAMES)) - 0.5) * up / high
                n = 0.68 * big.at((x + lean) / 4, up / 6 - f * 8 / FRAMES) + 0.32 * small.at((x + lean) / 2, up / 3 - f * 24 / FRAMES)
                middle = math.sin(math.pi * (x + 0.5) / wide) ** 0.65
                over = tall * (edge + (1 - edge) * middle) * (0.85 + 0.15 * math.sin(math.tau * (f / FRAMES + x / wide * 2)))
                heat = 1.15 * (over - up / high) + 1.5 * (n - 0.5) * (0.35 + 0.9 * up / high) - 0.02
                if x in (0, wide - 1):
                    heat -= 0.25
                if heat > 0:
                    frame.putpixel((x, y), rgb(next(c for limit, c in FIRE if heat < limit)) + (255,))
        frames.append(frame)
    animated(name, frames, 2)
for blocks in (1, 2, 3):
    fire(f"fire_{blocks}_back", 16 * blocks, 16, 40 + 10 * blocks, 0.88, 0.45)
    fire(f"fire_{blocks}_front", 16 * blocks, 16, 45 + 10 * blocks, 0.62, 0.5)
fire("blaze", 16, 32, 90, 0.86, 0.15)

# Wood chars in patches that grow together, then glows in cracks
coarse, fine, cracks = Noise(3, 4, 4), Noise(4, 8, 8), Noise(5, 5, 5)
patch = [[0.6 * coarse.at(x / 4, y / 4) + 0.4 * fine.at(x / 2, y / 2) for x in range(16)] for y in range(16)]
order = sorted(v for row in patch for v in row)
for level in range(1, 9):
    limit = order[min(255, int(256 * level / 8) - 1)]
    picture = Image.new("RGBA", (16, 16))
    r = random.Random(7)
    for y in range(16):
        for x in range(16):
            colour = r.choice(["#1d1714", "#241c18", "#15110f", "#2c2420"]) if r.random() > 0.02 * level else "#5c5650"
            if patch[y][x] <= limit:
                near = patch[y][x] > limit - 0.035 and level < 8
                picture.putpixel((x, y), rgb("#4a2f1c" if near else colour) + (255,))
    picture.save(f"{ASSETS}/textures/block/char_{level}.png")
def glow(name, wide, base=None):
    frames = []
    for f in range(8):
        frame = Image.new("RGBA", (16, 16))
        r = random.Random(11)
        for y in range(16):
            for x in range(16):
                ridge = abs(cracks.at(x * 5 / 16, y * 5 / 16) - 0.5) + 0.12 * (r.random() - 0.5)
                pulse = 0.5 + 0.5 * math.sin(math.tau * f / 8 + 9 * coarse.at(x / 4, y / 4))
                hot = 1 - ridge / wide
                if hot > 0:
                    heat = hot * (0.45 + 0.55 * pulse)
                    frame.putpixel((x, y), rgb("#ffcf5c" if heat > 0.62 else "#ff9428" if heat > 0.4 else "#e2560c" if heat > 0.2 else "#8f2606") + (255,))
                elif base:
                    frame.putpixel((x, y), rgb(r.choice(base)) + (255,))
        frames.append(frame)
    animated(name, frames, 5, True)
glow("glow_1", 0.05)
glow("glow_2", 0.10)
glow("glow_3", 0.16)
glow("ember_bed", 0.24, ["#2a1712", "#38201a", "#4a2a20", "#5a4238"])
picture = Image.new("RGBA", (16, 16))
r = random.Random(13)
for y in range(16):
    for x in range(16):
        n = 0.6 * coarse.at(x / 4, y / 4) + 0.4 * r.random()
        picture.putpixel((x, y), rgb("#3f3b39" if n < 0.24 else "#6b6663" if n < 0.42 else "#8a8582" if n < 0.6 else "#a19c98") + (255,))
picture.save(f"{ASSETS}/textures/block/ash_bed.png")

os.makedirs(f"{ASSETS}/textures/particle", exist_ok=True)
picture = Image.new("RGBA", (8, 8))
for x, y in ((3, 3), (4, 3), (3, 4), (4, 4)):
    picture.putpixel((x, y), (255, 255, 255, 255))
picture.save(f"{ASSETS}/textures/particle/spark.png")
save("particles/spark", {"textures": ["malady:spark"]})

# ---------------------------------------------------------------- blocks: only their particles are here

for name, texture in (("notched_log", "oak_log"), ("campfire", "campfire_log"), ("fireplace", "stone_bricks"), ("chimney", "stone_bricks")):
    save(f"models/block/{name}", {"textures": {"particle": f"minecraft:block/{texture}"}})
    save(f"blockstates/{name}", {"variants": {"": {"model": f"malady:block/{name}"}}})

# ---------------------------------------------------------------- tags, damage, recipes

STONES = ["stone", "cobblestone", "mossy_cobblestone", "smooth_stone", "stone_bricks", "mossy_stone_bricks", "cracked_stone_bricks", "chiseled_stone_bricks", "bricks", "mud_bricks", "resin_bricks",
          "granite", "polished_granite", "diorite", "polished_diorite", "andesite", "polished_andesite", "calcite", "dripstone_block",
          "deepslate", "cobbled_deepslate", "polished_deepslate", "deepslate_bricks", "cracked_deepslate_bricks", "deepslate_tiles", "cracked_deepslate_tiles", "chiseled_deepslate",
          "tuff", "polished_tuff", "tuff_bricks", "chiseled_tuff", "chiseled_tuff_bricks",
          "sandstone", "smooth_sandstone", "cut_sandstone", "chiseled_sandstone", "red_sandstone", "smooth_red_sandstone", "cut_red_sandstone", "chiseled_red_sandstone",
          "blackstone", "polished_blackstone", "polished_blackstone_bricks", "cracked_polished_blackstone_bricks", "chiseled_polished_blackstone", "basalt", "polished_basalt", "smooth_basalt",
          "nether_bricks", "cracked_nether_bricks", "chiseled_nether_bricks", "red_nether_bricks", "quartz_block", "smooth_quartz", "quartz_bricks", "chiseled_quartz_block", "quartz_pillar",
          "end_stone", "end_stone_bricks", "purpur_block", "purpur_pillar", "prismarine", "prismarine_bricks", "dark_prismarine"]
COLOURS = ["white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow", "lime", "green", "cyan", "light_blue", "blue", "purple", "magenta", "pink"]
data("malady/tags/block/fireplace_materials", {"values": [f"minecraft:{s}" for s in STONES] + [f"minecraft:{c}_concrete" for c in COLOURS]})
data("minecraft/tags/block/campfires", {"values": ["malady:campfire"]})
data("minecraft/tags/block/logs", {"values": ["malady:notched_log"]})
data("minecraft/tags/block/mineable/axe", {"values": ["malady:notched_log", "malady:campfire"]})
data("minecraft/tags/damage_type/damages_helmet", {"values": ["malady:falling_tree"]})
data("malady/tags/block/strong_heat", {"values": ["#minecraft:campfires", "#minecraft:fire", "malady:fireplace"]})
data("malady/damage_type/falling_tree", {"exhaustion": 0.1, "message_id": "malady.falling_tree", "scaling": "never"})
# Campfires are laid by hand
data("minecraft/recipe/campfire", {"fabric:load_conditions": [{"condition": "fabric:not", "value": {"condition": "fabric:true"}}],
                                   "type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": ["minecraft:stick"], "result": {"id": "minecraft:campfire"}})
data("minecraft/advancement/recipes/decorations/campfire", {"fabric:load_conditions": [{"condition": "fabric:not", "value": {"condition": "fabric:true"}}],
                                                            "criteria": {"never": {"trigger": "minecraft:impossible"}}})
