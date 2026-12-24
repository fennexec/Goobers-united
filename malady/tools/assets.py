"""Writes Malady's generated files: the nutrition data, the condition icons, recipes, dressings and wounds. Run in the malady folder: python3 tools/assets.py"""
import json, math, os
from PIL import Image, ImageDraw

RES = "src/main/resources"

# energy, water, protein, vitamins, carbohydrates, risk of food poisoning
FOODS = {
    "cooked_red_meat": (["cooked_beef", "cooked_porkchop", "cooked_mutton"], 28, 0, 28, 2, 0, 0),
    "cooked_white_meat": (["cooked_chicken", "cooked_rabbit"], 22, 0, 24, 3, 0, 0),
    "cooked_fish": (["cooked_cod", "cooked_salmon"], 20, 0, 22, 8, 0, 0),
    "raw_meat": (["beef", "porkchop", "mutton", "rabbit"], 10, 0, 12, 2, 0, 0.3),
    "raw_chicken": (["chicken"], 8, 0, 10, 2, 0, 0.6),
    "raw_fish": (["cod", "salmon", "tropical_fish"], 8, 2, 12, 5, 0, 0.15),
    "spoiled": (["rotten_flesh", "spider_eye", "poisonous_potato", "pufferfish"], 6, 0, 3, 0, 0, 0.8),
    "bread": (["bread"], 20, 0, 3, 1, 24, 0),
    "baked_potato": (["baked_potato"], 20, 1, 2, 6, 22, 0),
    "sweets": (["cookie", "cake"], 8, 0, 1, 0, 10, 0),
    "pumpkin_pie": (["pumpkin_pie"], 24, 0, 4, 8, 20, 0),
    "roots": (["carrot", "beetroot", "potato"], 8, 3, 1, 12, 4, 0),
    "golden_carrot": (["golden_carrot"], 18, 3, 1, 28, 5, 0),
    "fruit": (["apple", "sweet_berries", "glow_berries", "chorus_fruit"], 7, 6, 0, 14, 4, 0),
    "golden_fruit": (["golden_apple", "enchanted_golden_apple"], 16, 6, 5, 40, 8, 0),
    "melon": (["melon_slice"], 5, 10, 0, 9, 3, 0),
    "dried_kelp": (["dried_kelp"], 4, 0, 3, 6, 1, 0),
    "vegetable_soup": (["mushroom_stew", "beetroot_soup", "suspicious_stew"], 22, 15, 6, 20, 10, 0),
    "rabbit_stew": (["rabbit_stew"], 38, 15, 24, 20, 16, 0),
    "honey": (["honey_bottle"], 14, 5, 0, 3, 18, 0),
    "milk": (["milk_bucket"], 8, 25, 12, 5, 4, 0),
    "potion": (["potion"], 0, 30, 0, 0, 0, 0.15),
}
os.makedirs(f"{RES}/data/malady/malady/nutrition", exist_ok=True)
def write(name, items, values):
    keys = ("energy", "water", "protein", "vitamins", "carbohydrates", "risk")
    data = {"items": items} | {k: v for k, v in zip(keys, values) if v}
    with open(f"{RES}/data/malady/malady/nutrition/{name}.json", "w") as f:
        json.dump(data, f, indent="\t"); f.write("\n")
for name, (items, *values) in FOODS.items():
    write(name, [f"minecraft:{i}" for i in items], values)
write("clean_water", ["malady:clean_water_bottle"], (0, 35, 0, 0, 0, 0))

PALETTE = {".": None, "#": "1b1b1f", "w": "f4f4f4", "g": "b9bec7", "b": "3f8fe0", "l": "9fd2ff", "d": "2a5fa8", "y": "f2c14e", "o": "d9822b",
           "r": "d9483b", "m": "8c2f2a", "p": "f0b9a0", "e": "5fae4b", "k": "3c7a30", "t": "c79a5b", "n": "8a6236"}
def draw(path, rows):
    image = Image.new("RGBA", (16, 16))
    for y, row in enumerate(rows):
        assert len(row) == 16, (path, y, len(row))
        for x, c in enumerate(row):
            if PALETTE[c]:
                image.putpixel((x, y), tuple(bytes.fromhex(PALETTE[c])) + (255,))
    assert len(rows) == 16, path
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image.save(path)
ICONS = {
"bleeding": """
................
.......##.......
.......##.......
......#rr#......
......#rr#......
.....#rprr#.....
.....#rprr#.....
....#rprrrr#....
....#rprrrr#....
...#rprrrrrm#...
...#rprrrrrm#...
...#rrrrrrrm#...
...#rrrrrrmm#...
....#rrrrmm#....
.....######.....
................""",
"blood_loss": """
................
.....######.....
...##wwwwww##...
..#wwwwwwwwww#..
..#wwwwwwwwww#..
.#wwwwwwwwwwww#.
.#ww##wwww##ww#.
.#w#ww#ww#ww#w#.
.#wwwwwwwwwwww#.
.#wwwwwwwwwwww#.
.#gwwww##wwwwg#.
..#gww#gg#wwg#..
..#ggwwwwwwgg#..
...##gggggg##...
.....######.....
................""",
"hurt": """
................
................
..####....####..
.#rrrr#..#rrrr#.
#rrpprr##rrrrrr#
#rrpprr#wrrrrrr#
#rrrrr#w#rrrrrr#
#rrrrrr#w#rrrrm#
.#rrrr#w#rrrrm#.
..#rrrr#w#rrm#..
...#rr#w#rrm#...
....#rr#rrm#....
.....#rrrm#.....
......#rm#......
.......##.......
................""",
"pain": """
................
.......#........
......#y#....#..
..#...#y#...#y#.
.#y#..#yy#.#yy#.
.#yy##yyy##yy#..
..#yyyyoyyyy#...
...#yyoooyy####.
.##yyooroooyyyy#
#yyyyyoooyyy##..
.###yyyoyyyy#...
...#yy#yy##yy#..
..#yy#.#y#.#yy#.
..#y#..#y#..#y#.
...#....#....#..
................""",
"infected": """
................
....######......
..##eeeeee##....
.#eeleeeeeee#...
.#eleeekkeee#...
#eeeeekkkkeee#..
#eekkeekkeeee#..
#eekkkeeeeeee#..
#eeekkeeekkee#..
#eeeeeeeekkee#..
.#eekeeeeeek#...
.#eeeeeekeek#...
..##ekeeek##....
....######......
................
................""",
"broken_bone": """
................
...........##...
..........#ww##.
..........#wwww#
.........#wwwww#
........#www###.
....##.#wwg#....
...#ww##wg#.....
.....#ww##ww#...
....#gww#.##....
...#gww#........
.###www#........
#wwwww#.........
#wwww#..........
.##ww#..........
...##...........""",
"thirsty": """
................
.......##.......
.......##.......
......#bb#......
......#bb#......
.....#blbb#.....
.....#blbb#.....
....#blbbbb#....
....#blbbbb#....
...#blbbbbbd#...
...#blbbbbbd#...
...#bbbbbbbd#...
...#bbbbbbdd#...
....#bbbbdd#....
.....######.....
................""",
"hungry": """
................
..........###...
........##tnn#..
.......#ttttnn#.
......#tttttnn#.
......#ttttnnn#.
......#ttttnnn#.
......#nttnnn#..
.......#nnnn#...
......#w####....
.....#wg#.......
..###wg#........
.#wwwg#.........
.#gww#..........
..#gw#..........
...##...........""",
"tired": """
................
..######........
..#wwww#........
..###w#.........
...#w#..######..
..#w###.#wwww#..
..#wwww#.##w##..
..######.#w##...
........#wwww#..
........######..
.####...........
.#gg#...........
.##g##..........
.#gg##..........
.#####..........
................""",
"winded": """
................
.......##.......
.......##.......
....##.##.##....
...#pp####pp#...
..#ppp#pp#ppp#..
..#pppp##pppp#..
.#ppppp##ppppp#.
.#ppprp##prppp#.
.#pprrp##prrpp#.
.#pprrp##prrpp#.
.#ppprp##prppp#.
.#ppppp##ppppp#.
..#ppp#..#ppp#..
...###....###...
................""",
"low_protein": """
................
.....#####......
...##rrrrr##....
..#rrrrrrrrr#...
.#rrrpprrrrrr#..
.#rrpwwprrrrr#..
.#rrpwwprrrrrr#.
.#rrrpprrrrrrr#.
.#mrrrrrrrrrrr#.
..#mrrrrrrrrrm#.
..#mmrrrrrrrm#..
...#mmmrrrmm#...
....##mmmmm#....
......#####.....
................
................""",
"low_vitamins": """
................
.........##.....
........#k###...
...####.#k#ee#..
..#oooo##keee#..
.#oyyooo###e#...
.#oywoooooo#....
#ooyooooooo#....
#oooooooooo#....
#oooooooooo#....
#oooooooooo#....
.#oooooooo#.....
.#oooooooo#.....
..##oooo##......
....####........
................""",
"low_carbohydrates": """
................
.......##.......
......#yy#......
.....##yy##.....
....#yy##yy#....
....#yyo#yy#....
.....##yy##.....
....#yy##yy#....
....#yyo#yy#....
.....##yy##.....
....#yy##yy#....
....#yyo#yy#....
.....##oo##.....
.......oo.......
.......oo.......
.......##.......""",
}
for name, art in ICONS.items():
    draw(f"{RES}/assets/malady/textures/gui/sprites/condition/{name}.png", art.strip("\n").split("\n"))

# ---------------------------------------------------------------- recipes; for the items themselves see item_models.py

# name: result, count, ingredients; or for a shape: pattern and keys. The first ingredient unlocks it in the recipe book
RECIPES = {
    "rag": ("rag", 3, ["#minecraft:wool"]),
    "rag_from_string": ("rag", 1, ["string", "string", "string"]),
    "rag_from_washing": ("rag", 1, ["malady:dirty_rag", "malady:clean_water_bottle"]),
    "bandage": ("bandage", 2, ["malady:rag", "paper", "string"]),
    "disinfectant": ("disinfectant", 3, ["malady:clean_water_bottle", "sugar", "wheat"]),
    "suture_kit": ("suture_kit", 2, ["string", "string", "iron_nugget"]),
    "burn_salve": ("burn_salve", 2, ["honeycomb", "#minecraft:small_flowers"]),
    "painkillers": ("painkillers", 1, ["poppy", "poppy", "sugar", "paper"]),
    "antibiotics": ("antibiotics", 1, ["brown_mushroom", "bread", "honey_bottle"]),
    "tweezers": ("tweezers", 1, (["# #", " # "], {"#": "iron_nugget"})),
    "splint": ("splint", 1, (["/r/", "/ /"], {"r": "malady:rag", "/": "stick"})),
}
full = lambda i: i if ":" in i else f"minecraft:{i}"
os.makedirs(f"{RES}/data/malady/advancement/recipes", exist_ok=True)
for name, (result, count, made) in RECIPES.items():
    if isinstance(made, list):
        recipe = {"type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": [full(i) for i in made]}
        first = full(made[0])
    else:
        recipe = {"type": "minecraft:crafting_shaped", "category": "misc", "pattern": made[0], "key": {k: full(i) for k, i in made[1].items()}}
        first = full(next(iter(made[1].values())))
    recipe["result"] = {"id": f"malady:{result}", "count": count}
    unlock = {"parent": "minecraft:recipes/root",
              "criteria": {"has_ingredient": {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": first}]}},
                           "has_the_recipe": {"trigger": "minecraft:recipe_unlocked", "conditions": {"recipe": f"malady:{name}"}}},
              "requirements": [["has_the_recipe", "has_ingredient"]], "rewards": {"recipes": [f"malady:{name}"]}}
    for path, data in ((f"recipe/{name}", recipe), (f"advancement/recipes/{name}", unlock)):
        with open(f"{RES}/data/malady/{path}.json", "w") as f:
            json.dump(data, f, indent="\t"); f.write("\n")

# ---------------------------------------------------------------- dressings on the player, laid out like a skin

# where the four sides of a part begin in a skin: x, y, width around, and the rows a dressing covers
AROUND = {"head": (0, 8, 32, (1, 4)), "torso": (16, 20, 24, (3, 9)), "right_arm": (40, 20, 16, (4, 9)), "left_arm": (32, 52, 16, (4, 9)),
          "right_leg": (0, 20, 16, (3, 8)), "left_leg": (16, 52, 16, (3, 8))}
def dressing(name, light, shade, stain, stains, ragged):
    image = Image.new("RGBA", (64, 64)); rgb = lambda c: tuple(bytes.fromhex(c)) + (255,)
    for part, (u, v, around, (first, last)) in AROUND.items():
        for row in range(first, last + 1):
            for x in range(around):
                if ragged and row in (first, last) and (x * 7 + row) % 5 == 0:
                    continue
                colour = shade if (row - first + x // 4) % 3 == 2 else light
                noise = (x * 37 + row * 101 + x * row * 13) % 100
                front = min(abs(x - around * 3 // 8), 9) + 2 * abs(row - (first + last) / 2)  # blood comes through at the front
                if stains and noise < stains * 45 - front * 7 or noise > 100 - stains * 14:
                    colour = stain if front < 4 + 2 * stains else "8a7650"
                image.putpixel((u + x, v + row), rgb(colour))
    path = f"{RES}/assets/malady/textures/entity/dressing"; os.makedirs(path, exist_ok=True)
    image.save(f"{path}/{name}.png")
for stains in range(3):
    dressing(f"bandage_{stains}", ("f4f0e6", "e6dfcc", "b9a57c")[stains], ("d2cab8", "c4b99e", "94805a")[stains], ("", "a8443a", "6e2a20")[stains], stains, False)
    dressing(f"rag_{stains}", ("cdbf9f", "bda983", "927b52")[stains], ("a99a78", "988560", "6f5b3a")[stains], ("", "96382f", "5f241c")[stains], stains, True)
splint_image = Image.new("RGBA", (64, 64))
for part in ("right_arm", "left_arm", "right_leg", "left_leg"):
    u, v, around, _ = AROUND[part]
    for row in range(1, 12):
        for x in range(around):
            wood = x % 4 in (1, 2) and x // 4 % 2 == 0 or x % 4 == 1 and x // 4 % 2 == 1  # a slat on every side
            strap = row in (3, 9)
            if wood or strap:
                splint_image.putpixel((u + x, v + row), tuple(bytes.fromhex("ece5d2" if strap else "a87a48" if (row + x) % 5 else "7c5630")) + (255,))
splint_image.save(f"{RES}/assets/malady/textures/entity/dressing/splint.png")

# Dressings while they are put on or taken off: the first rows only
def stage(name, k, keep):
    image = Image.open(f"{RES}/assets/malady/textures/entity/dressing/{name}.png").copy()
    for part, (u, v, around, rows) in AROUND.items():
        for row in range(12 if part != "head" else 8):
            for x in range(around):
                if not keep(row, x, rows):
                    image.putpixel((u + x, v + row), (0, 0, 0, 0))
    image.save(f"{RES}/assets/malady/textures/entity/dressing/{name}_{k}.png")
for kind in ("bandage", "rag"):
    for stains in range(3):
        for k in (1, 2, 3):  # the edge runs aslant, as a roll does
            stage(f"{kind}_{stains}", k, lambda row, x, rows: row + x % 8 / 8 < rows[0] + (rows[1] + 1 - rows[0]) * k / 4)
stage("splint", 1, lambda row, x, rows: row not in (3, 9))
stage("splint", 2, lambda row, x, rows: row != 9)

# ---------------------------------------------------------------- wounds on the player, laid out like a skin but finer

FINE = 4
# the middle of a wound at the front of a part, in pixels of a skin, and whether it runs along a limb
FRONT = {"head": (12, 11, False), "torso": (24, 26, False), "right_arm": (45.75, 26.5, True), "left_arm": (37.75, 58.5, True),
         "right_leg": (6, 26, True), "left_leg": (22, 58, True)}
def grain(a, b):
    h = (a * 374761393 + b * 668265263) & 0xffffffff
    h = ((h ^ h >> 13) * 1274126177) & 0xffffffff
    return ((h ^ h >> 16) & 1023) / 1023
def wound(name, paint):
    """paint(along, across, i, j) gives a colour or None; the places are in pixels of a skin, i and j whole fine pixels."""
    for variant in "ab":  # the second wound of a part lies elsewhere
        image = Image.new("RGBA", (64 * FINE, 64 * FINE))
        for part, (cx, cy, limb) in FRONT.items():
            if variant == "b":
                cx, cy = (cx, cy + 3) if limb else (cx + 2, cy + (2 if part == "head" else 3.5))
            wide, high = (2, 5) if limb else (4, 4)
            for j in range(-high * FINE, high * FINE):
                for i in range(-wide * FINE, wide * FINE):
                    x, y = (i + 0.5) / FINE, (j + 0.5) / FINE
                    colour = paint(y, x, j, i, True) if limb else paint(x, y, i, j, False)
                    px, py = int(cx * FINE) + i, int(cy * FINE) + j
                    top = {"head": 8, "torso": 20, "right_arm": 20, "left_arm": 52, "right_leg": 20, "left_leg": 52}[part] * FINE
                    bottom = top + (8 if part == "head" else 12) * FINE
                    if colour and top <= py < bottom:
                        image.putpixel((px, py), tuple(bytes.fromhex(colour)) + (255,))
        path = f"{RES}/assets/malady/textures/entity/wound"; os.makedirs(path, exist_ok=True)
        image.save(f"{path}/{name}_{variant}.png", optimize=True)

def gash(half, thick, k, count=4):
    def paint(a, c, i, j, limb):
        middle = 0.22 * math.sin(a * 2.1) + 0.1 * math.sin(a * 5)
        along = (a / half + 1) / 2
        for s in range(k):
            at = (2 * (s + 0.5) / count - 1) * half * 0.8
            if abs(a - at) < 0.13 and abs(c - middle) < 0.85:
                return "26262e"
        if abs(a) >= half:
            return None
        open_ = thick * (1 - (a / half) ** 2) * (0.25 if along < k / count else 1) + 0.1 * grain(i, 3)
        off = abs(c - middle)
        return "4e0d0c" if off < open_ * 0.45 else "8e1f1a" if off < open_ else "b8584a" if off < open_ + 0.28 else None
    return paint
def bite(half, k):
    cut = gash(half * 0.8, 0.22, k)
    def paint(a, c, i, j, limb):
        for row in (-1, 1):
            for t in range(-2, 3):
                off = math.hypot(a - t * half / 2.4, c - row * (1.25 - 0.13 * t * t))
                if off < 0.3:
                    return "4e0d0c" if off < 0.17 else "8e1f1a"
        return cut(a, c, i, j, limb)
    return paint
def burn(size, k):
    def paint(a, c, i, j, limb):
        off = math.hypot(a / size, c / min(size, 1.9 if limb else size)) + 0.35 * grain(i // 2, j // 2)
        if off > 1.15:
            return None
        if k and (a / size + 1) / 2 < k / 4:
            return "f6d88a" if grain(i, j) > 0.6 else "e8c468"
        return "7a2a1c" if off < 0.5 else "b5482e" if off < 0.85 else "d98a5a"
    return paint
def scratch(half):
    def paint(a, c, i, j, limb):
        for line in (-1, 0, 1):
            if abs(c - line * 0.6 - a * 0.12) < 0.14 and abs(a) < half and grain(i, line + 5) > 0.12:
                return "a8332a" if grain(i, line) > 0.4 else "c4584a"
        return None
    return paint
def bruise(size, colours):
    def paint(a, c, i, j, limb):
        off = math.hypot(a / size, c / min(size, 1.9 if limb else size)) + 0.25 * grain(i // 2, j // 2)
        if off > 1.1 or (i + j) % 2 and off > 0.45:  # the skin shows through
            return None
        return colours[0] if off < 0.5 else colours[1] if off < 0.85 else colours[2]
    return paint
for size, half in (("small", 1.3), ("large", 2.2)):
    for k in range(5):
        wound(f"laceration_{size}_{k}", gash(half, 0.42, k))
        wound(f"deep_wound_{size}_{k}", gash(half * 0.75, 0.75, k))
        wound(f"bite_{size}_{k}", bite(half, k))
        wound(f"burn_{size}_{k}", burn(half * 1.2, k))
    wound(f"scratch_{size}_0", scratch(half))
    wound(f"bruise_{size}_0", bruise(half, ("503058", "6a4468", "7e6a50")))
    wound(f"broken_bone_{size}_0", bruise(half * 1.35, ("3e2448", "5c3a60", "8a5a58")))
for k in (1, 2, 3):
    wound(f"dirt_{k}", lambda a, c, i, j, limb: ("3e3a22" if grain(j, i) > 0.5 else "5c5230")
          if (a / 2.3) ** 2 + (c / 1.6) ** 2 < 1 and grain(i // 2, j // 2 + 40) < 0.06 * k else None)
wound("infected", lambda a, c, i, j, limb: ("a8a83c" if grain(i, j) > 0.5 else "8c7a30")
      if 0.5 < abs(c - 0.22 * math.sin(a * 2.1)) < 1.1 and abs(a) < 2 and grain(i // 2 + 9, j // 2) < 0.3 else None)
for k, length in ((1, 1.7), (2, 3.6)):  # runs down, whichever way the wound lies
    def trickle(a, c, i, j, limb):
        down, side = (a, c) if limb else (c, a)
        for n in range(k + 1):
            if abs(side - (n - k / 2) * 0.95 - 0.1 * math.sin(down * 3 + n)) < 0.15 and 0 < down < length * (0.6 + 0.4 * grain(n, 7)):
                return "7a1814" if grain(i, j) > 0.4 else "8e1f1a"
        return None
    wound(f"blood_{k}", trickle)
