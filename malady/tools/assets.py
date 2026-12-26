"""Writes Malady's generated files: the nutrition and clothing data, the condition icons, recipes, dressings, wounds, wool clothes and particles. Run in the malady folder: python3 tools/assets.py"""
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
# What keeps warm: items, °C, and the part of the rain it keeps off
CLOTHING = {
    "leather_cap": (["minecraft:leather_helmet"], 3, 0.2), "leather_tunic": (["minecraft:leather_chestplate"], 6, 0.35),
    "leather_pants": (["minecraft:leather_leggings"], 4, 0.2), "leather_boots": (["minecraft:leather_boots"], 2, 0.1),
    "wool_cap": (["malady:wool_cap"], 4, 0), "wool_coat": (["malady:wool_coat"], 9, 0),
    "wool_trousers": (["malady:wool_trousers"], 5, 0), "wool_boots": (["malady:wool_boots"], 3, 0),
    "scarf": (["malady:scarf"], 3, 0),
    "metal": ([f"minecraft:{m}_{p}" for m in ("copper", "chainmail", "iron", "golden", "diamond") for p in ("helmet", "chestplate", "leggings", "boots")], 1, 0.08),
    "netherite": ([f"minecraft:netherite_{p}" for p in ("helmet", "chestplate", "leggings", "boots")], 2, 0.1),
    "turtle_helmet": (["minecraft:turtle_helmet"], 1, 0.25), "elytra": (["minecraft:elytra"], 0, 0.1),
}
os.makedirs(f"{RES}/data/malady/malady/clothing", exist_ok=True)
for name, (items, warmth, dryness) in CLOTHING.items():
    with open(f"{RES}/data/malady/malady/clothing/{name}.json", "w") as f:
        json.dump({"items": items, "warmth": warmth, "dryness": dryness}, f, indent="\t"); f.write("\n")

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
"hurt_inside": """
................
...##########...
..#wwwwwwwwww#..
.#wwwwwwwwwwww#.
.#ww#wwrrww#ww#.
.#w##wwrrww##w#.
.#w##wrrrrw##w#.
.#w##wrrrrw##w#.
.#w##rrprrr##w#.
.###wrprrrrw###.
...#wrrrrmrw#...
...#wwrrmrww#...
...#wwwwwwww#...
...#wwwwwwww#...
...##########...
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
"cold": """
.......##.......
.....#.#w.#.....
.....#w#w#w#....
..##..#wlw#..##.
..#w#..#w#..#w#.
...#w#.#w#.#w#..
.##.#w##w##w#.##
.#wwwwlwwwlwwww#
.##.#w##w##w#.##
...#w#.#w#.#w#..
..#w#..#w#..#w#.
..##..#wlw#..##.
.....#w#w#w#....
.....#.#w.#.....
.......##.......
................""",
"hot": """
.......#........
.......#....#...
..#...###...#...
...#.#yyy#.#....
....#yyyyy#.....
...#yywwyyy#....
..#yywwyyyyo#...
###ywwyyyyyo####
..#yyyyyyyoo#...
...#yyyyyoo#....
....#yyooo#.....
...#.#ooo#.#....
..#...###...#...
.#.....#.....#..
.......#........
................""",
"wet": """
................
......###.......
.....#gww##.....
..###gwwwww#....
.#gwwwwwwwww##..
#gwwwwwwwwwwww#.
#ggwwwwwwwwwww#.
.#gggggggggggg#.
..############..
................
...#...#...#....
..#l#.#l#.#l#...
..#b#.#b#.#b#...
.#lb##lb##lb#...
.#bd##bd##bd#...
..##..##..##....
""",
"room": """
................
.......##.......
......#rr#......
.....#rrrr#.....
....#rrrrrr#....
...#rrrrrrrr#...
..#rrrrrrrrrr#..
.##############.
..#tttttttttt#..
..#t####t###t#..
..#t#yy#t#n#t#..
..#t#yy#t#n#t#..
..#t####t#n#t#..
..#tttttt#n#t#..
..############..
................""",
"sheltered": """
................
.......##.......
......#gg#......
.....#gggg#.....
....#gggggg#....
...#gggggggg#...
..#gggggggggg#..
.##############.
..#n#......#n#..
..#n#......#n#..
..#n#......#n#..
..#n#......#n#..
..#n#......#n#..
..#n#......#n#..
..###......###..
................""",
"warm": """
...o....o....o..
..o....o....o...
..o....o....o...
...o....o....o..
...y....y....y..
..y....y....y...
................
....##.##.##....
.##.#p#p##p#....
.#p##p#p##p#.##.
.#pp#pppppp##p#.
..#ppppppppppp#.
...#ppppppppp#..
....#pppppmm#...
.....#ppmmm#....
......#####.....""",
}
for name, art in ICONS.items():
    draw(f"{RES}/assets/malady/textures/gui/sprites/condition/{name}.png", art.strip("\n").split("\n"))

# ---------------------------------------------------------------- recipes; for the items themselves see item_models.py

# name: result, count, ingredients; or for a shape: pattern and keys. The first ingredient unlocks it in the recipe book
WATER_BOTTLE = {"fabric:type": "fabric:components", "base": "minecraft:potion", "components": {"minecraft:potion_contents": {"potion": "minecraft:water"}}}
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
    "mortar": ("mortar", 1, (["  /", "s s", "sss"], {"s": "#minecraft:stone_crafting_materials", "/": "stick"})),
    "stethoscope": ("stethoscope", 1, (["s s", "l l", " c "], {"c": "copper_ingot", "l": "leather", "s": "stick"})),
    "tourniquet": ("tourniquet", 1, ["stick", "leather", "string"]),
    "gauze": ("gauze", 2, ["malady:rag", "malady:disinfectant", "string"]),
    "chest_seal": ("chest_seal", 2, ["honeycomb", "paper", "paper"]),
    "chest_needle": ("chest_needle", 2, ["iron_nugget", "iron_nugget", "feather"]),
    "scalpel": ("scalpel", 1, (["n", "n", "i"], {"i": "iron_ingot", "n": "iron_nugget"})),
    "clamp": ("clamp", 1, (["n n", " n ", "i i"], {"i": "iron_ingot", "n": "iron_nugget"})),
    "tweezers": ("tweezers", 1, (["# #", " # "], {"#": "iron_nugget"})),
    "wool_cap": ("wool_cap", 1, (["www", "w w"], {"w": "#minecraft:wool"})),
    "wool_coat": ("wool_coat", 1, (["w w", "wsw", "www"], {"w": "#minecraft:wool", "s": "string"})),
    "wool_trousers": ("wool_trousers", 1, (["wsw", "w w", "w w"], {"w": "#minecraft:wool", "s": "string"})),
    "wool_boots": ("wool_boots", 1, (["w w", "l l"], {"w": "#minecraft:wool", "l": "leather"})),
    "scarf": ("scarf", 1, (["ww", "sw", " w"], {"w": "#minecraft:wool", "s": "string"})),
    "sunglasses": ("sunglasses", 1, (["n n", "GnG"], {"n": "iron_nugget", "G": "tinted_glass"})),
    "waterskin": ("waterskin", 1, ([" s ", "l l", " l "], {"l": "leather", "s": "string"})),
    "canteen": ("canteen", 1, ([" l ", "c c", " c "], {"c": "copper_ingot", "l": "leather"})),
    "water_filter": ("water_filter", 1, ["charcoal", "sand", "gravel", "malady:rag"]),
    "clean_water_bottle_from_filtering": ("clean_water_bottle", 1, ["malady:water_filter", WATER_BOTTLE]),
    "trowel": ("trowel", 1, (["i", "s"], {"i": "iron_ingot", "s": "stick"})),
    "hunting_knife": ("hunting_knife", 1, ([" i", "s "], {"i": "iron_ingot", "s": "stick"})),
    "splint": ("splint", 1, (["/r/", "/ /"], {"r": "malady:rag", "/": "stick"})),
    "cold_pack": ("cold_pack", 1, ["leather", "kelp", "malady:clean_water_bottle"]),
    "empty_blood_bag": ("empty_blood_bag", 2, ["paper", "honeycomb", "iron_nugget"]),
    "water_purifier": ("water_purifier", 1, (["GKG", "GBG", "ICI"], {"I": "iron_ingot", "G": "glass", "K": "#minecraft:coals", "B": "bucket", "C": "nextech:copper_cable"})),
    "sterilizer": ("sterilizer", 1, (["III", "GFI", "ICI"], {"I": "iron_ingot", "G": "glass", "F": "furnace", "C": "nextech:copper_cable"})),
    "medical_fridge": ("medical_fridge", 1, (["ISI", "GHG", "ICI"], {"I": "iron_ingot", "S": "snow_block", "G": "glass", "H": "chest", "C": "nextech:copper_cable"})),
    "patient_monitor": ("patient_monitor", 1, (["QGQ", "ICI", " R "], {"I": "iron_ingot", "Q": "quartz", "G": "glass_pane", "C": "nextech:copper_cable", "R": "redstone"})),
    "room_heater": ("room_heater", 1, (["III", "ccc", "ICI"], {"I": "iron_ingot", "c": "copper_ingot", "C": "nextech:copper_cable"})),
    "air_conditioner": ("air_conditioner", 1, (["III", "SPS", "ICI"], {"I": "iron_ingot", "S": "snow_block", "P": "piston", "C": "nextech:copper_cable"})),
    "central_air": ("central_air", 1, (["IFI", "SPS", "ICI"], {"I": "iron_ingot", "F": "furnace", "S": "snow_block", "P": "piston", "C": "nextech:copper_cable"})),
    "air_duct": ("air_duct", 12, (["III", "   ", "III"], {"I": "iron_ingot"})),
    "air_vent": ("air_vent", 2, ["malady:air_duct", "iron_bars"]),
    "smart_watch": ("smart_watch", 1, ([" L ", "GRC", " L "], {"C": "nextech:copper_cable", "L": "leather", "G": "glass_pane", "R": "redstone"})),
    "surgical_mask": ("surgical_mask", 2, (["sPs", " P "], {"P": "paper", "s": "string"})),
}
full = lambda i: i if isinstance(i, dict) or ":" in i else f"minecraft:{i}"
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

# What is put on for organs: only at the front, but a tourniquet goes around
def patch(name, paint):
    image = Image.new("RGBA", (64, 64))
    for part, (u, v, around, (first, last)) in AROUND.items():
        wide = around // 3 if part == "torso" else 8 if part == "head" else 4
        for row in range(12 if part != "head" else 8):
            for x in range(around):
                colour = paint(x - (around - wide * 2) // 2 if part == "torso" else x - (8 if part == "head" else 4), row, wide, first)
                if colour:
                    image.putpixel((u + x, v + row), tuple(bytes.fromhex(colour)) + (255,))
    image.save(f"{RES}/assets/malady/textures/entity/dressing/{name}.png")
patch("gauze", lambda x, row, wide, first: None if not (0 <= x - max(0, wide // 2 - 2) < min(4, wide) and (6 <= row <= 9 if wide == 8 and first == 3 else 4 <= row <= 7)) else "a8443a" if (x * 7 + row * 5) % 6 == 0 else "f4f0e6" if (x + row) % 2 else "d2cab8")
patch("seal", lambda x, row, wide, first: None if not (0 <= x - max(0, wide // 2 - 2) < min(4, wide) and 1 <= row <= 4) else "4090a0" if row in (2, 3) and x - max(0, wide // 2 - 2) in (1, 2) else "d4e6ec")
patch("tourniquet", lambda x, row, wide, first: "b08250" if row == 2 and 0 <= x < wide else "20242c" if row in (1, 3) else "3a4250" if row == 2 else None)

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
def frostbite(size, k):
    """White and blue skin, black where it is worst; warmed it turns red."""
    def paint(a, c, i, j, limb):
        off = math.hypot(a / size, c / min(size, 1.9 if limb else size)) + 0.45 * grain(i // 2, j // 2)
        if off > 1.2:
            return None
        if k and (a / size + 1) / 2 < k / 4:
            return "c0605a" if off < 0.6 else "d88a7c" if (i + j) % 2 else None
        if size > 2 and off < 0.45:
            return "2c2c40" if grain(i, j) > 0.4 else "46466a"
        return "7d8fc0" if off < 0.6 else "b4c6e4" if off < 0.95 else "e8f0fa" if (i + j) % 2 else None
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
        wound(f"frostbite_{size}_{k}", frostbite(half * 1.25, k))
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

def incision(half, clamps=False):
    """A body that is open: skin, fat, and the dark below."""
    def paint(a, c, i, j, limb):
        if clamps and abs(abs(a) - 0.9) < 0.2 and -0.3 < c < 2:
            return "e4e8ee" if c > 1.6 or (i + j) % 2 else "9aa2ae"
        if abs(a) >= half:
            return None
        open_ = 1.15 * math.sqrt(1 - (a / half) ** 2) + 0.1 * grain(i, 3)
        off = abs(c)
        return ("2e0807" if grain(i, j) > 0.4 else "4e0d0c") if off < open_ * 0.6 else "8e1f1a" if off < open_ * 0.82 else "e0b45c" if off < open_ else "b8584a" if off < open_ + 0.25 else None
    return paint
for k, half in ((1, 0.9), (2, 1.8), (3, 2.7)):
    wound(f"incision_{k}", incision(half))
wound("incision_clamped", incision(2.7, True))

metal = Image.new("RGBA", (16, 16))  # splinters and bullets, tinted by the game
for j in range(16):
    for i in range(16):
        v = 200 + round(55 * grain(i, j + 90))
        metal.putpixel((i, j), (v, v, v, 255))
metal.save(f"{RES}/assets/malady/textures/entity/wound/metal.png", optimize=True)

# ---------------------------------------------------------------- wool clothes: icons, and what is seen on the body

WOOL = {"#": "3a2f2a", "c": "e9dfc8", "s": "cdbf9f", "k": "a89a7c", "r": "a63d32", "d": "762822", "b": "5a4334", "n": "7d5d45", ".": None}
WOOL_ITEMS = {
"wool_cap": """
................
.......##.......
......#rr#......
......#rd#......
.....######.....
...##ccccss##...
..#cccccccsss#..
..#ccsccsccssk#.
.#rcrrcrrcrdrd#.
.#ccsccsccssck#.
.##############.
#csccsccsccsksk#
#csccsccsccsksk#
#csccsccsccsksk#
.##############.
................""",
"wool_coat": """
................
..####....####..
.#ccc######ccs#.
#ccccsrrrrscccs#
#cccccsrrscccss#
#ccs#ccbbccs#ss#
#rrd#rcrrcrd#rd#
#ccs#crbbrcs#ss#
#ccs#rcrrcrd#ss#
#rrd#cccccsk#rd#
.###.#cbbcs#.###
.....#ccccsk#...
....#cccbbcsk#..
....#rrrrrrrd#..
....#ccccccsk#..
....##########..""",
"wool_trousers": """
................
...##########...
...#rrrrrrrd#...
...#ccccccsk#...
..#cccccccssk#..
..#ccccssccsk#..
..#cccs##ccsk#..
..#cccs##ccsk#..
..#cccs##ccsk#..
..#rrrd##rrrd#..
..#cccs##ccsk#..
..#cccs##ccsk#..
..#cccs##ccsk#..
..#rrrd##rrrd#..
..######.#####..
................""",
"wool_boots": """
................
................
..#####..#####..
.#cccsk##cccsk#.
.#rrrrd##rrrrd#.
..#ccs#..#ccs#..
..#ccs#..#ccs#..
..#nnb#..#nnb#..
.#nnnb#..#nnnb#.
#nnnnb#..#nnnnb#
#nnnbb#..#nnnbb#
#######..#######
................
................
................
................""",
}
PALETTE_BEFORE, PALETTE = PALETTE, WOOL
for name, art in WOOL_ITEMS.items():
    draw(f"{RES}/assets/malady/textures/item/{name}.png", art.strip("\n").split("\n"))
    for path, data in ((f"models/item/{name}", {"parent": "minecraft:item/generated", "textures": {"layer0": f"malady:item/{name}"}}),
                       (f"items/{name}", {"model": {"type": "minecraft:model", "model": f"malady:item/{name}"}})):
        with open(f"{RES}/assets/malady/{path}.json", "w") as f:
            json.dump(data, f, indent="\t"); f.write("\n")
PALETTE = PALETTE_BEFORE

def knit(x, y):
    """Wool in plain stitches."""
    return "s" if grain(x, y) > 0.8 or (x + 2 * (y % 2)) % 4 == 3 else "c"
def wool(paint_parts, folder):
    image = Image.new("RGBA", (64, 32))
    for (u, v, w, h, d), paint in paint_parts:  # a box laid out as Minecraft does: its top and bottom, then right, front, left and back
        for x in range(2 * w):
            for y in range(d):
                c = paint("top" if x < w else "bottom", x % w, y, w, d)
                if c: image.putpixel((u + d + x, v + y), tuple(bytes.fromhex(WOOL[c])) + (255,))
        at = u
        for side, wide in (("right", d), ("front", w), ("left", d), ("back", w)):
            for x in range(wide):
                for y in range(h):
                    c = paint(side, x, y, wide, h)
                    if c: image.putpixel((at + x, v + d + y), tuple(bytes.fromhex(WOOL[c])) + (255,))
            at += wide
    path = f"{RES}/assets/malady/textures/entity/equipment/{folder}"; os.makedirs(path, exist_ok=True)
    image.save(f"{path}/wool.png")
def pattern(x, y):
    """A band of three rows, as on old sweaters."""
    return "r" if y == 1 or (x + y) % 2 else "c"
def cap(side, x, y, w, h):
    if side == "bottom": return None
    if side == "top": return "r" if 3 <= x <= 4 and 3 <= y <= 4 else knit(x, y)
    return None if y > 2 else pattern(x, y) if y < 3 else knit(x, y)
def brim(side, x, y, w, h):
    return ("c", "s")[x % 2] if side not in ("top", "bottom") and 2 <= y <= 3 else None
def coat(side, x, y, w, h):
    if side == "top": return "r"
    if side == "bottom": return None
    if y == 0: return "r"
    if side == "front" and x in (3, 4): return "n" if x == 3 and y in (2, 5, 8) else "k"
    return pattern(x, y - 3) if 3 <= y <= 5 else "d" if y == 11 else knit(x, y)
def sleeve(side, x, y, w, h):
    if side == "top": return knit(x, y)
    if side == "bottom" or y > 10: return None
    return pattern(x, y - 3) if 3 <= y <= 5 else "r" if y == 10 else "d" if y == 9 else knit(x, y)
def boot(side, x, y, w, h):
    if side == "bottom": return "b"
    if side == "top" or y < 6: return None
    return ("c", "s")[x % 2] if y == 6 else "r" if y == 7 else knit(x, y) if y == 8 else "b" if y == 11 else "n"
def waist(side, x, y, w, h):
    return None if side in ("top", "bottom") or y < 8 else "r" if y == 8 else knit(x, y)
def trouser(side, x, y, w, h):
    return None if side in ("top", "bottom") or y > 10 else "r" if y == 10 else pattern(x, y - 4) if 4 <= y <= 6 else knit(x, y)
wool([((0, 0, 8, 8, 8), cap), ((32, 0, 8, 8, 8), brim), ((16, 16, 8, 12, 4), coat), ((40, 16, 4, 12, 4), sleeve), ((0, 16, 4, 12, 4), boot)], "humanoid")
wool([((16, 16, 8, 12, 4), waist), ((0, 16, 4, 12, 4), trouser)], "humanoid_leggings")
os.makedirs(f"{RES}/assets/malady/equipment", exist_ok=True)
with open(f"{RES}/assets/malady/equipment/wool.json", "w") as f:
    json.dump({"layers": {layer: [{"texture": "malady:wool"}] for layer in ("humanoid", "humanoid_leggings")}}, f, indent="\t"); f.write("\n")

# ---------------------------------------------------------------- particles: white, coloured by the game

def particle(name, frames, alpha):
    path = f"{RES}/assets/malady/textures/particle"; os.makedirs(path, exist_ok=True)
    for k in range(frames):
        image = Image.new("RGBA", (16, 16))
        for x in range(16):
            for y in range(16):
                a = alpha(x - 7.5, y - 7.5, k / (frames - 1), k)
                if a > 0.03: image.putpixel((x, y), (255, 255, 255, round(255 * min(1, a))))
        image.save(f"{path}/{name}_{k}.png")
    with open(f"{RES}/assets/malady/particles/{name}.json", "w") as f:
        json.dump({"textures": [f"malady:{name}_{k}" for k in range(frames)]}, f, indent="\t"); f.write("\n")
def breath(x, y, t, k):  # a soft ball that falls apart
    lumps = 0.75 + 0.5 * grain((int(x + 8) >> 1) + 9 * k, int(y + 8) >> 1)
    return max(0, 1 - math.hypot(x, y) / 7.8) ** 1.3 * (lumps if t < 0.4 else lumps * (1 if grain(int(x + 8) >> 1, (int(y + 8) >> 1) + 60) > t * 0.7 else 0.35))
def streak(x, y, t, k):  # thin lines along the ground
    a = 0
    for n, (at, long) in enumerate(((-3, 5), (0, 7.5), (2, 4), (4, 6))):
        middle = (grain(n, 90) - 0.5) * 5
        if abs(y - at) < 0.6:
            a = max(a, (1 - abs(x - middle) / long) * (0.9 if grain(int(x + 20), n + 8 * k) > 0.25 else 0.4))
    return a
os.makedirs(f"{RES}/assets/malady/particles", exist_ok=True)
particle("breath", 5, breath)
particle("blown_sand", 4, streak)
particle("blown_snow", 4, streak)

# ---------------------------------------------------------------- so that wool clothes can be enchanted, and keep powder snow from freezing

for tag, items in (("head_armor", ["cap"]), ("chest_armor", ["coat"]), ("leg_armor", ["trousers"]), ("foot_armor", ["boots"]),
                   ("freeze_immune_wearables", ["cap", "coat", "trousers", "boots"])):
    os.makedirs(f"{RES}/data/minecraft/tags/item", exist_ok=True)
    with open(f"{RES}/data/minecraft/tags/item/{tag}.json", "w") as f:
        json.dump({"values": [f"malady:wool_{i}" for i in items]}, f); f.write("\n")
