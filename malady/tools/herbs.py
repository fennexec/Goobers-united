"""Writes the herbs, the mortar and the remedies that are ground in it: textures, models, loot, tags and where the plants grow.
Run in the malady folder: python3 tools/herbs.py"""
from modelling import *

DATA = "src/main/resources/data"

def data(path, content):
    os.makedirs(os.path.dirname(f"{DATA}/{path}"), exist_ok=True)
    with open(f"{DATA}/{path}.json", "w") as out:
        json.dump(content, out, indent="\t")
        out.write("\n")
for folder in ("textures/item", "textures/block", "models/item", "models/block", "items", "blockstates"):
    os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)

# ---------------------------------------------------------------- plants, drawn like Minecraft's own flowers and mostly in their colours

GREENS = {"s": "#4a8f28", "l": "#55ab2d", "L": "#177c04"}
PLANTS = {
    "yarrow": ({**GREENS, "w": "#f7f7f7", "W": "#d6e8e8", "g": "#9bbdbd", "s": "#578c4d", "l": "#5b9c51", "L": "#2e6924"}, """
................
................
.....ww.ww......
...wwWwwwWww....
..wWwwWwWwwWw...
..gWgWwgwWgWg...
...s.gsWsg.s....
....s..s..s.....
.....s.s.s......
..l...sss..l....
.l.l...s..l.l...
..l.L..s.L.l....
...L.L.sL.l.....
....L.Ls.L......
.....L.sL.......
.......s........"""),
    "feverfew": ({**GREENS, "w": "#f7f7f7", "W": "#d6e8e8", "y": "#fed639", "Y": "#f5ba27"}, """
................
................
................
.......ww.......
...w..wyYw......
..wyW.wYyW..w...
..WYw..WW..wyW..
...W...s...wYw..
...s..ls....W...
...sl..s.l..s...
..l.s..sl..sl...
...lsl.s.lsL....
..l..sLsls.l....
...lL.lsL.l.....
.....LlsL.......
.......L........"""),
    "calendula": ({**GREENS, "o": "#f59b27", "O": "#ffb83d", "r": "#d9701a", "d": "#8a3f12", "y": "#c25a16"}, """
................
................
................
.....OO.OO......
....OooOooO.....
...OooyyyooO....
...roydddyor....
....oydddyo.....
...OoyddyyoO....
...roooyooor....
....rr.or.r.....
..ll...s........
...Lll.s..ll....
.....LlsllL.....
.......sL.......
.......L........"""),
    "thyme": ({"p": "#c08be8", "P": "#e0c4fb", "m": "#8f57c0", "b": "#6e5a36", "l": "#5b9c51", "L": "#3f7935"}, """
................
................
................
......p.........
.....pPm...p....
..p..mpm..pPm...
.pPm..b...mpm...
.mpm.lb.p..b.p..
..b..Lb.Pm.blPm.
..bl..bpmpLb.mp.
...bL.blb.lb.b..
.l.lb.bLb.b.lb..
..L.blb.blbLb...
...LlbbLbb.bl...
....lLbbbLbL....
......LbbL......"""),
}
for name, (colours, art) in PLANTS.items():
    image = Image.new("RGBA", (16, 16))
    for y, row in enumerate(art.strip("\n").split("\n")):
        assert len(row) == 16, (name, y, row)
        for x, c in enumerate(row):
            if c != ".":
                image.putpixel((x, y), rgb(colours[c]) + (255,))
    image.save(f"{ASSETS}/textures/block/{name}.png", optimize=True)
    save(f"models/block/{name}", {"parent": "minecraft:block/cross", "textures": {"cross": f"malady:block/{name}"}})
    save(f"models/block/potted_{name}", {"parent": "minecraft:block/flower_pot_cross", "textures": {"plant": f"malady:block/{name}"}})
    save(f"models/item/{name}", {"parent": "minecraft:item/generated", "textures": {"layer0": f"malady:block/{name}"}})
    save(f"items/{name}", {"model": {"type": "minecraft:model", "model": f"malady:item/{name}"}})
    for block in (name, f"potted_{name}"):
        save(f"blockstates/{block}", {"variants": {"": {"model": f"malady:block/{block}"}}})

def drops(*items):
    return {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": item}], "conditions": [{"condition": "minecraft:survives_explosion"}]} for item in items]}
GROWS = {
    "feverfew": ["plains", "forest", "birch_forest", "old_growth_birch_forest", "flower_forest", "dark_forest", "swamp"],
    "yarrow": ["plains", "sunflower_plains", "meadow", "windswept_hills", "savanna", "cherry_grove"],
    "calendula": ["sunflower_plains", "forest", "flower_forest", "savanna", "savanna_plateau", "windswept_savanna", "jungle", "sparse_jungle", "bamboo_jungle"],
    "thyme": ["meadow", "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "windswept_hills", "windswept_forest", "windswept_gravelly_hills", "birch_forest", "wooded_badlands", "cherry_grove"],
}
for name, biomes in GROWS.items():
    data(f"malady/loot_table/blocks/{name}", drops(f"malady:{name}"))
    data(f"malady/loot_table/blocks/potted_{name}", drops("minecraft:flower_pot", f"malady:{name}"))
    data(f"malady/tags/worldgen/biome/grows/{name}", {"values": [f"minecraft:{biome}" for biome in biomes]})
    data(f"malady/worldgen/configured_feature/{name}", {"type": "minecraft:flower", "config": {"tries": 32, "xz_spread": 5, "y_spread": 2, "feature": {
        "feature": {"type": "minecraft:simple_block", "config": {"to_place": {"type": "minecraft:simple_state_provider", "state": {"Name": f"malady:{name}"}}}},
        "placement": [{"type": "minecraft:block_predicate_filter", "predicate": {"type": "minecraft:matching_blocks", "blocks": "minecraft:air"}}]}}})
    data(f"malady/worldgen/placed_feature/{name}", {"feature": f"malady:{name}", "placement": [
        {"type": "minecraft:rarity_filter", "chance": 10}, {"type": "minecraft:in_square"}, {"type": "minecraft:heightmap", "heightmap": "MOTION_BLOCKING"}, {"type": "minecraft:biome"}]})
herbs = [f"malady:{name}" for name in PLANTS]
for kind in ("block", "item"):
    data(f"minecraft/tags/{kind}/small_flowers", {"values": herbs})
data("minecraft/tags/block/flower_pots", {"values": [f"malady:potted_{name}" for name in PLANTS]})
data("malady/tags/item/herbs", {"values": herbs})
data("malady/loot_table/blocks/mortar", drops("malady:mortar"))

# ---------------------------------------------------------------- the mortar: a bowl of stone with a wooden pestle that MortarRenderer moves

TONES = ("#777777", "#878787", "#929292", "#9f9f9f")
def stone(x, y, z, side):
    tone = TONES[int(grain(x // 2, y * 1.01, z // 2) * 3.99)]
    if side == "up":
        return shade(tone, 1.16 if y > 6 else 0.7)
    inside = 4 <= x <= 12 and 4 <= z <= 12 and y > 2
    return shade(tone, (0.62 + 0.03 * y) if inside else 1.12 if y > 6 else 0.78 if y < 1 else 0.95)
def bowl(item):
    item.box((5, 0, 5), (11, 1, 11), stone, sides="north south east west down")
    item.box((3, 1, 3), (13, 2, 13), stone)
    for a, b in (((3, 2, 2), (13, 7, 4)), ((3, 2, 12), (13, 7, 14)), ((2, 2, 4), (4, 7, 12)), ((12, 2, 4), (14, 7, 12))):
        item.box(a, b, stone)
OAK = ("#6b5130", "#8a6a3e", "#9c7b4a", "#b08d57")
wood = lambda x, y, z, side: shade(OAK[int(grain(x, y // 3, z) * 3.99)], 1)
worn = lambda x, y, z, side: shade(OAK[int(grain(x, y, z) * 2.99)], 0.8)  # dark from all that was ground
def stick(item, y=2.5, x=8, turn=None):
    item.box((x - 1.5, y, 6.5), (x + 1.5, y + 3, 9.5), worn, turn)
    item.box((x - 1, y + 3, 7), (x + 1, y + 10, 9), wood, turn)
    item.box((x - 1.4, y + 9.6, 6.6), (x + 1.4, y + 11, 9.4), wood, turn)

mortar = Item("mortar")
bowl(mortar)
mortar.frame()  # and with its pestle, in the hand
bowl(mortar)
stick(mortar, 2.2, 7, ("z", -35, (7, 2.2, 8)))
mortar.image.save(f"{ASSETS}/textures/block/mortar.png", optimize=True)
textures = {"0": "malady:block/mortar", "particle": "minecraft:block/stone"}
show = lambda turn, move, scale: {"rotation": list(turn), "translation": list(move), "scale": [scale] * 3}
save("models/block/mortar", {"textures": textures, "elements": mortar.frames[0]})
save("blockstates/mortar", {"variants": {"": {"model": "malady:block/mortar"}}})
save("models/item/mortar", {"gui_light": "side", "textures": textures, "elements": mortar.frames[1], "display": {
    "gui": show((30, -35, 0), (-0.5, 1.5, 0), 0.92), "ground": show((0, 0, 0), (0, 2, 0), 0.4), "fixed": show((0, 180, 0), (0, 2, 0), 0.8), "on_shelf": show((0, 180, 0), (0, 0, 0), 0.8),
    "head": show((0, 0, 0), (0, 14, 0), 1), "thirdperson_righthand": show((75, 45, 0), (0, 2.5, 0), 0.4), "thirdperson_lefthand": show((75, 45, 0), (0, 2.5, 0), 0.4),
    "firstperson_righthand": show((0, -20, 0), (0, 4, 0), 0.5), "firstperson_lefthand": show((0, -20, 0), (0, 4, 0), 0.5)}})
save("items/mortar", {"model": {"type": "minecraft:model", "model": "malady:item/mortar"}})

# Looks for MortarRenderer and no items
pestle = Item("mortar_pestle", 32)
stick(pestle)
pestle.write()
PASTE = {"feverfew": "#dccb78", "yarrow": "#93ab76", "calendula": "#e0932f", "thyme": "#8a6f9c"}
def ground(colour):
    def paint(x, y, z, side):
        speck = grain(x, y, z)
        return shade("#4d7a35" if speck > 0.86 else colour, (1.12 if side == "up" else 0.85) * (0.88 + 0.2 * grain(x + 3, y, z)))
    return paint
for name, colour in PASTE.items():
    paste = Item(f"paste_{name}", 32)
    paste.box((4, 6, 4), (12, 8, 12), ground(colour), sides="up")
    paste.box((6, 8, 5), (11, 9, 10), ground(colour), sides="north south east west up")
    paste.write()

# ---------------------------------------------------------------- remedies: paste in a leaf that is tied up, open, and empty

def leaf(x, y, z, side):
    vein = side in ("up", "down") and (abs(x - 8) < 0.6 or (int(x + z) % 4 == 0 if x < 8 else int(x - z) % 4 == 0))
    return shade("#7fb552" if vein else "#4f8a35" if grain(x, y, z) > 0.4 else "#457a2f", 1 if side == "up" else 0.85)
string = lambda x, y, z, side: shade("#e6dcc4", 0.85 if int((x + z) * 2) % 3 == 0 else 1)
BLOOM = {"feverfew": ("#f7f7f7", "#fed639"), "yarrow": ("#d6e8e8", "#f7f7f7"), "calendula": ("#f59b27", "#8a3f12"), "thyme": ("#c08be8", "#8f57c0")}
for name, remedy in (("feverfew", "feverfew_paste"), ("thyme", "thyme_paste"), ("yarrow", "yarrow_poultice"), ("calendula", "calendula_salve")):
    item = Item(remedy)
    item.box((3.5, 3, 4.5), (12.5, 8, 11.5), leaf)
    item.box((4.5, 8, 5.5), (11.5, 9, 10.5), leaf)
    item.box((1.8, 4, 6), (3.5, 7, 10), leaf)  # the ends that are turned in
    item.box((12.5, 4, 6), (14.2, 7, 10), leaf)
    item.box((7.3, 2.8, 4.2), (8.7, 9.3, 11.8), string)
    item.box((3.2, 5, 4.2), (12.8, 6, 11.8), string)
    outer, middle = BLOOM[name]
    item.box((6, 9.3, 6), (10, 10.3, 10), lambda x, y, z, side, o=outer, m=middle: shade(m if side == "up" and 7 <= x < 9 and 7 <= z < 9 else o, 1 if side == "up" else 0.8))
    for full in (True, False):
        item.frame()
        item.box((3, 4, 4), (13, 5, 12), leaf)
        item.box((1, 4, 5), (3.2, 5, 11), leaf, ("z", -25, (3, 4, 8)))
        item.box((12.8, 4, 5), (15, 5, 11), leaf, ("z", 25, (13, 4, 8)))
        if full:
            item.box((5, 5, 5), (11, 7, 11), ground(PASTE[name]))
            item.box((6, 7, 6), (10, 8.2, 10), ground(PASTE[name]))
    item.write(gui=(32, -35, 0), size=1.05)
