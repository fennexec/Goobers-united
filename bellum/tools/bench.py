"""What stands and lies on the gunsmith's bench, in the same millimetres as the gun. Run in the bellum folder: python3 tools/bench.py [folder for pictures]

The bench is 660 wide and 330 deep. x goes to the right, z to the worker, y = 0 is its top; the back left corner is (0, 0, 0). See BenchView.java for what moves.
"""
import json, math, sys
import os
from geo import *
import geo

GREEN, IRON, STEEL_, BRIGHT_ = metal("#3d5c4e", 0.05, 0.30, 0.22), metal("#4a4d52", 0.06, 0.4, 0.2), metal("#7d838c", 0.05, 0.3, 0.3), metal("#b4bac2", 0.03, 0.15, 0.3)
RAW = metal("#8b8d90", 0.10, 0.25, 0.15)      # not yet worked
HANDLE, DARKWOOD = wood("#a8713c", "#7a4d26"), wood("#6b4526", "#4a2e18")
PEGS = [(270, 135), (400, 135), (262, 35), (400, 35), (530, 118), (600, 118), (500, 78), (600, 78), (193, 87), (207, 87)]
def disc(x, y, r, n=14): return arc(x, y, r, 0, 360 - 360 / n, n - 1)
def board(s): return shade(DARKWOOD(s), 0.92)
def mat(s):
    edge = min(s.u, s.v, s.w - s.u, s.h - s.v)
    c = shade("#39503f", 0.93 + 0.12 * noise(s.u / s.px, s.v / s.px, 5))
    return shade("#5d7a5f", 1) if 5 < edge < 7 else c

def stands():
    """What never leaves the bench."""
    m = Model("bench", 512, 0.55)
    m.bone("rack")
    m.extrude("rack board", "z", rounded([(175, 0, 0), (650, 0, 0), (650, 168, 6), (175, 168, 6)], 2), 6, 16, board, bevel=2)
    for x, y in PEGS: m.lathe("peg", "z", (x, y), [(16, 3), (30, 3), (31, 4.5), (34, 4.5), (34.5, 0)], IRON, 8)
    m.bone("mat")
    m.extrude("mat", "y", rounded([(392, 88, 8), (654, 88, 8), (654, 308, 8), (392, 308, 8)], 2), 0, 3, mat, bevel=1)
    # ---------------------------------------------------------------- vice
    m.bone("vice")
    m.extrude("vice foot", "y", rounded([(278, 120, 14), (382, 120, 14), (382, 246, 14), (278, 246, 14)]), 0, 12, GREEN, bevel=3)
    m.extrude("vice body", "x", rounded([(128, 10, 0), (214, 10, 0), (206, 42, 14), (184, 46, 5), (184, 78, 3), (140, 78, 8), (128, 50, 12)]), 296, 364, GREEN, bevel=4)
    m.block("vice jaw", (286, 50, 166), (374, 85, 184), IRON, 2)
    m.block("vice slide", (312, 22, 200), (348, 46, 268), IRON, 2)
    for x in (288, 372):
        for z in (132, 234): m.lathe("bolt", "y", (x, z), [(11, 6), (17, 6), (18, 5), (18, 0)], STEEL_, 6)
    m.bone("jaw")  # goes to and from the worker
    m.extrude("vice front", "x", rounded([(204, 14, 4), (240, 14, 10), (240, 60, 14), (222, 78, 5), (204, 78, 0)]), 296, 364, GREEN, bevel=4)
    m.block("vice jaw", (286, 50, 196), (374, 85, 208), IRON, 2)
    m.bone("screw", "jaw", (330, 38, 250))
    m.lathe("vice screw", "z", (330, 38), [(238, 8), (262, 8), (262, 12), (274, 12), (276, 10), (276, 0)], STEEL_, 14)
    m.lathe("vice bar", "x", (268, 38), [(274, 0), (274, 6), (282, 6), (283, 4), (377, 4), (378, 6), (386, 6), (386, 0)], STEEL_, 10)
    # ---------------------------------------------------------------- drill press, turned by hand
    m.bone("press")
    m.extrude("press foot", "y", rounded([(38, 34, 16), (152, 34, 16), (152, 222, 22), (38, 222, 22)]), 0, 13, GREEN, bevel=3)
    m.lathe("column", "y", (95, 62), [(12, 15), (296, 15), (298, 13), (298, 0)], STEEL_, 18)
    m.lathe("column foot", "y", (95, 62), [(12, 27), (30, 25), (36, 18), (44, 18)], GREEN, 18)
    m.extrude("press arm", "x", rounded([(36, 214, 12), (88, 214, 8), (128, 236, 10), (192, 236, 12), (192, 284, 16), (110, 288, 24), (36, 288, 12)]), 70, 120, GREEN, bevel=6)
    m.extrude("maker", "x", rounded([(120, 252, 4), (176, 252, 4), (176, 270, 4), (120, 270, 4)], 2), 120, 121.5, metal("#a5854a", 0.04, 0.1), bevel=0.6, steps=1)
    for x in (72, 106): m.block("clamp", (x, 13, 146), (x + 12, 50, 184), IRON, 2)
    m.lathe("clamp screw", "x", (165, 34), [(116, 4), (138, 4), (138, 9), (148, 9), (148, 0)], STEEL_, 10)
    m.bone("quill", "root", (95, 210, 165))  # goes down with the bit
    m.lathe("quill", "y", (95, 165), [(214, 11), (300, 11), (301, 9), (301, 0)], BRIGHT_, 16)
    m.bone("bit", "quill", (95, 200, 165))   # and turns
    m.lathe("chuck", "y", (95, 165), [(180, 5), (184, 11), (196, 15), (212, 15), (214, 12)], STEEL_, 12)
    for a in range(3):
        x, z = 95 + 15 * math.cos(a * 2.094), 165 + 15 * math.sin(a * 2.094)
        m.block("chuck key", (x - 2.5, 199, z - 2.5), (x + 2.5, 208, z + 2.5), IRON, 1)
    m.lathe("bit core", "y", (95, 165), [(116, 0), (121, 3.4), (182, 3.6)], BRIGHT_, 8)
    for a in range(13):  # its flutes, seen as a band that winds up
        x, z = 95 + 2.4 * math.cos(a * 1.05), 165 + 2.4 * math.sin(a * 1.05)
        m.block("flute", (x - 2.5, 121 + a * 4.2, z - 2.5), (x + 2.5, 124.6 + a * 4.2, z + 2.5), STEEL_, 0.8, rot=(0, -a * 60, 0), pivot=(x, 0, z))
    m.bone("crank", "root", (95, 262, 200))
    m.lathe("gear", "z", (95, 262), [(188, 24), (196, 24), (198, 21), (204, 9), (216, 9), (217, 0)], STEEL_, 20)
    m.extrude("crank arm", "z", rounded([(88, 256, 5), (102, 256, 5), (101, 320, 6), (89, 320, 6)], 2), 208, 216, IRON, bevel=2)
    m.lathe("crank knob", "z", (95, 312), [(216, 4), (222, 4), (223, 9), (244, 11), (258, 9), (262, 5), (262, 0)], HANDLE, 12)
    return m.paint()

def tools():
    """Around the place where a hand holds them, their business end to -x, or to -y for the hammer and the screwdriver."""
    m = Model("bench_tools", 512, 0.9)
    m.bone("file")
    m.lathe("file handle", "x", (0, 0), [(-22, 0), (-22, 6), (-18, 8), (0, 9), (24, 11), (38, 9), (42, 0)], HANDLE, 12)
    m.lathe("ferrule", "x", (0, 0), [(-30, 5.4), (-21, 6.6)], metal("#a5854a", 0.04, 0.1), 12)
    m.extrude("file blade", "y", rounded([(-186, -9, 2), (-30, -12, 2), (-26, -3, 0), (-26, 3, 0), (-30, 12, 2), (-186, 9, 2)]), -2.6, 2.6, ribbed_(STEEL_), bevel=0.5, steps=1)
    m.bone("saw")
    m.extrude("saw grip", "z", rounded([(-14, -52, 9), (16, -50, 9), (22, 4, 9), (4, 14, 9), (-10, 8, 6)]), -8, 8, DARKWOOD, bevel=4)
    m.extrude("saw bow", "z", band(rounded([(0, 8, 0), (4, 46, 14), (-196, 46, 14), (-196, -20, 0)], 4), 8), -4, 4, GREEN, bevel=1.5)
    m.extrude("saw arm", "z", rounded([(-14, -24, 2), (2, -24, 2), (2, -14, 2), (-14, -14, 2)], 1), -4, 4, STEEL_, bevel=1, steps=1)
    m.extrude("saw blade", "z", [(-196, -22), (-12, -22), (-12, -13), (-196, -13)], -0.8, 0.8, ribbed_(BRIGHT_))
    m.bone("hammer")
    m.lathe("hammer handle", "x", (0, 0), [(-128, 6), (-60, 6), (-20, 8.5), (30, 9), (40, 7), (41, 0)], HANDLE, 12)
    m.lathe("hammer head", "y", (-124, 0), [(-34, 0), (-34, 10), (-31, 12), (-16, 12), (-13, 9), (-9, 9), (-8, 12), (9, 12), (14, 8), (30, 5), (32, 3), (32, 0)], STEEL_, 14)
    m.bone("driver")
    m.lathe("driver handle", "y", (0, 0), [(-20, 5), (-16, 9), (10, 11), (30, 11), (38, 8), (39, 0)], metal("#9c2f28", 0.03, 0.1, 0.2), 10)
    m.lathe("driver shaft", "y", (0, 0), [(-86, 2.6), (-20, 3)], BRIGHT_, 8)
    m.block("driver tip", (-3.4, -92, -0.9), (3.4, -84, 0.9), BRIGHT_, 0.3)
    m.bone("rod")  # with the cutter that makes the grooves
    m.lathe("pull rod", "x", (0, 0), [(-190, 0), (-190, 3.4), (-176, 3.4), (-174, 2.6), (-10, 2.6)], BRIGHT_, 8)
    m.lathe("pull grip", "y", (-4, 0), [(-34, 0), (-34, 6), (-30, 8), (30, 8), (34, 6), (34, 0)], HANDLE, 12)
    m.bone("brush")  # brass bristles, at -100
    m.extrude("brush back", "y", rounded([(-134, -7, 5), (-30, -7, 3), (0, -5, 4), (44, -6, 5), (44, 6, 5), (0, 5, 4), (-30, 7, 3), (-134, 7, 5)]), 0, 7, HANDLE, bevel=2)
    for i in range(9): m.block("bristles", (-130 + i * 7.4, -9, -5.4), (-125 + i * 7.4, 0.5, 5.4), ribbed_(metal("#c79a4a", 0.1, 0.2)), 0.8)
    m.bone("bore")   # the same on a rod
    m.lathe("bore rod", "x", (0, 0), [(-150, 1.8), (-6, 1.8)], BRIGHT_, 8)
    for i in range(8): m.lathe("bore bristles", "x", (0, 0), [(-190 + i * 5, 1.4), (-188.6 + i * 5, 3.9), (-186.6 + i * 5, 3.9), (-185 + i * 5, 1.4)], metal("#c79a4a", 0.1, 0.2), 10)
    m.lathe("bore grip", "x", (0, 0), [(-8, 0), (-8, 5), (-2, 7), (24, 8), (34, 6), (36, 0)], HANDLE, 10)
    m.bone("oiler")  # its tip at -43, -62
    m.lathe("oil can", "y", (8, 0), [(-34, 0), (-34, 21), (-32, 22), (-12, 22), (-8, 19), (6, 9), (8, 6), (8, 0)], metal("#9c2f28", 0.04, 0.35, 0.25), 16)
    m.lathe("oil cap", "y", (8, 0), [(7, 7), (13, 7), (14, 5), (14, 0)], metal("#a5854a", 0.04, 0.1), 12)
    m.extrude("oil spout", "z", band([(4, 9), (-14, 16), (-30, -8), (-43, -62)], [5, 4.4, 3.4, 2]), -1.8, 1.8, metal("#a5854a", 0.04, 0.1), bevel=0.8, steps=1)
    m.bone("winder")  # stands in the vice; x along the rod, its handle to the right
    m.block("winder post", (-60, -30, -7), (-46, 12, 7), IRON, 2)
    m.block("winder post", (46, -30, -7), (60, 12, 7), IRON, 2)
    m.block("winder base", (-60, -34, -6), (60, -20, 6), IRON, 2)
    m.bone("mandrel", "winder")
    m.lathe("mandrel", "x", (0, 0), [(-66, 0), (-66, 3.2), (62, 3.2), (62, 8), (72, 8), (72, 0)], BRIGHT_, 10)
    m.extrude("winder arm", "x", rounded([(-5, -6, 4), (5, -6, 4), (4, 42, 4), (-4, 42, 4)], 2), 66, 72, IRON, bevel=1.4, steps=1)
    m.lathe("winder knob", "x", (0, 36), [(72, 3), (76, 6.4), (92, 7.4), (102, 6), (104, 0)], HANDLE, 10)
    return m.paint()

def ribbed_(base):
    return lambda s: shade(base(s), 0.8 if int((s.u + s.v) / 1.6) % 2 else 1.08)

def slices(m, name, many, z0, z1, half, top, bottom, paint):
    """name0 goes first; top and bottom are heights along z."""
    at = lambda line, z: float(np.interp(z, [p[0] for p in line], [p[1] for p in line]))
    for i in range(many):
        a, b = sorted((z0 + (z1 - z0) * i / many, z0 + (z1 - z0) * (i + 1) / many))
        zs = [a] + sorted({p[0] for p in top + bottom if a < p[0] < b}) + [b]
        m.bone(f"{name}{i}")
        m.extrude(f"{name}{i}", "x", [(z, at(bottom, z)) for z in zs] + [(z, at(top, z)) for z in reversed(zs)], -half, half, paint)

def pieces():
    """What the gun is made from."""
    m = Model("bench_pieces", 512, 0.9)
    m.bone("bar", "root", (0, 0, 0))  # stands
    m.lathe("bar", "y", (0, 0), [(0, 0), (0, 9), (1, 10), (112, 10), (113, 9), (113, 5)], RAW, 16)
    m.lathe("bar hole", "y", (0, 0), [(113, 5), (113, 0)], lambda s: shade("#232427", 1), 12)
    # The rough blocks, in the place and direction of the gun's own parts. They go slice by slice, and what is inside is seen
    slices(m, "slide_block", 9, 30, -150, 14.5, [(-150, 47), (30, 47)], [(-150, 11), (30, 11)], RAW)
    slices(m, "frame_block", 9, -139, 54, 16.4, [(-139, 14), (15, 14), (19, 24), (37, 24), (41, 14), (54, 14)], [(-139, -10), (-72, -10), (-70, -31), (-22, -31), (-10, -101), (54, -101)], RAW)
    slices(m, "grip_block", 6, -20, 48, 18.4, [(-20, 0), (48, 0)], [(-20, -97), (48, -97)], wood("#7d5a35", "#5f4226"))
    m.bone("grip_core")
    m.block("grip core", (-7, -90, -12), (7, -6, 34), IRON, 1)
    m.bone("offcut")
    m.extrude("offcut", "z", rounded([(14.5, 11, 1), (14.5, 47, 1), (-14.5, 47, 1), (-14.5, 11, 1)], 1), 30.6, 72, RAW, bevel=0.6, steps=1)
    m.bone("ingot")
    m.extrude("ingot", "x", rounded([(-11, 0, 1.5), (11, 0, 1.5), (8, 12, 2), (-8, 12, 2)], 2), -24, 24, metal("#c4c7cb", 0.05, 0.2, 0.25), bevel=2)
    m.bone("plank")
    m.block("plank", (-34, 0, -13), (34, 8, 13), wood("#7d5a35", "#5f4226"), 1.2)
    m.bone("coil")  # one turn of a spring, 4 long; along z
    ring = [(7.4 * math.cos(math.radians(a)), 7.4 * math.sin(math.radians(a))) for a in range(0, 360, 30)]
    m.lathe("coil", "z", (0, 0), [(-0.9, 5.2), (-0.9, 6.6), (0.9, 6.6), (0.9, 5.2), (-0.9, 5.2)], BRIGHT_, 12)
    m.bone("wire")
    m.lathe("wire", "y", (0, 0), [(0, 1), (100, 1)], BRIGHT_, 5)
    m.bone("pin")
    m.lathe("pin", "z", (0, 0), [(0, 0), (0, 1.8), (22, 1.8), (22.5, 1.2), (22.5, 0)], BRIGHT_, 8)
    return m.paint()

def table():
    """The table under it all, of Minecraft's own wood: a block for each half, and both in one for the hand."""
    P, L, D, I = "minecraft:block/spruce_planks", "minecraft:block/stripped_spruce_log", "minecraft:block/dark_oak_planks", "minecraft:block/anvil"
    def box(a, b, t, only="north south east west up down", turn=0):
        faces = {}
        for f in only.split():
            u = {"north": (16 - b[0], 16 - a[0]), "south": (a[0], b[0]), "east": (16 - b[2], 16 - a[2]), "west": (a[2], b[2]), "up": (a[0], b[0]), "down": (a[0], b[0])}[f]
            v = {"up": (a[2], b[2]), "down": (a[2], b[2])}.get(f, (16 - b[1], 16 - a[1]))
            faces[f] = {"uv": [max(0, min(16, k)) for k in (u[0], v[0], u[1], v[1])], "texture": "#" + t}
        return {"from": list(a), "to": list(b), "faces": faces}
    def half(left):
        o = [box((0, 12, 0), (16, 15, 16), "p"), box((0, 10, 1), (16, 12, 2), "d"), box((0, 3, 2), (16, 4, 14), "d")]
        legs = (0, 3) if left else (13, 16)
        for z in ((1, 4), (12, 15)): o.append(box((legs[0], 0, z[0]), (legs[1], 12, z[1]), "l"))
        o.append(box((3, 7, 2), (16, 12, 15), "d") if left else box((0, 10, 13), (13, 12, 14), "d"))
        if left:
            o += [box((4, 7.6, 15), (15.5, 11.4, 15.5), "p"), box((8.5, 9, 15.5), (11, 9.8, 16.2), "i")]
        else:  # what a workshop keeps below
            o += [box((2, 4, 4), (9, 8, 11), "p"), box((3, 8, 5), (8, 8.4, 10), "i"), box((10, 4, 5), (12, 5.5, 12), "i")]
        return o
    textures = {"p": P, "l": L, "d": D, "i": I, "g": "minecraft:block/green_terracotta", "particle": P}
    os.makedirs(ASSETS + "/models/block", exist_ok=True); os.makedirs(ASSETS + "/blockstates", exist_ok=True)
    save = lambda path, data: open(f"{ASSETS}/{path}.json", "w").write(json.dumps(data, indent="\t"))
    for left in (True, False): save(f"models/block/gunsmith_bench_{'left' if left else 'right'}", {"parent": "minecraft:block/block", "textures": textures, "elements": half(left)})
    both = [dict(e, **{"from": [e["from"][0] + dx, *e["from"][1:]], "to": [e["to"][0] + dx, *e["to"][1:]]}) for left, dx in ((True, -8), (False, 8)) for e in half(left)]
    both += [box((-6, 15, 3), (-1, 16, 11), "g"), box((-5, 16, 3), (-2, 25, 5), "i"), box((-5, 23, 3), (-2, 26, 11), "g"), box((7, 15, 6), (11, 19, 13), "g"), box((4, 15, 0), (23, 22, 1), "d")]
    turns = {"gui": ([30, 210, 0], [0, 0, 0], 0.42), "ground": ([0, 0, 0], [0, 3, 0], 0.22), "fixed": ([0, 180, 0], [0, 0, 0], 0.4), "thirdperson_righthand": ([75, 45, 0], [0, 2.5, 0], 0.22), "firstperson_righthand": ([0, 215, 0], [0, 2, 0], 0.2)}
    save("models/item/gunsmith_bench", {"parent": "minecraft:block/block", "textures": textures, "elements": both, "display": {k: {"rotation": r, "translation": t, "scale": [z] * 3} for k, (r, t, z) in turns.items()}})
    save("items/gunsmith_bench", {"model": {"type": "minecraft:model", "model": "bellum:item/gunsmith_bench"}})
    save("blockstates/gunsmith_bench", {"variants": {f"facing={f},half={h}": {"model": f"bellum:block/gunsmith_bench_{h}", **({"y": y} if y else {})} for f, y in (("south", 0), ("west", 90), ("north", 180), ("east", 270)) for h in ("left", "right")}})

if __name__ == "__main__":
    made = [stands(), tools(), pieces()]
    for m in made: m.write()
    geo.DETAIL = 0.25
    stands().write(texture=False, name="bench_far")
    table()
    if len(sys.argv) > 1:
        bg = (120, 128, 138, 255); s, t, p = made
        sheet = Image.new("RGBA", (1500, 1300), bg)
        sheet.alpha_composite(look([(s.image, s.quads())], (28, 0), 1500, 760, 2, (330, 110, 160), bg), (0, 0))
        x = 0
        for n in ("file", "saw", "brush", "oiler", "bore"):
            sheet.alpha_composite(look([(t.image, t.quads(hidden=[b for b in t.order if b != n]))], (25, 10), 300, 270, 1.3, (-70 if n not in ("oiler",) else 0, 0 if n != "oiler" else -20, 0), bg), (x, 760)); x += 300
        x = 0
        for names in (("winder", "mandrel"), ("bar",), tuple(f"slide_block{i}" for i in range(9)) + ("offcut",), tuple(f"frame_block{i}" for i in range(9)), ("ingot",), ("plank",), ("coil",)):
            mm = t if "winder" in names else p
            sheet.alpha_composite(look([(mm.image, mm.quads(hidden=[b for b in mm.order if b not in names]))], (22, 60 if "block" in names[0] else 25), 214, 270, 1.2 if "block" in names[0] or "winder" in names else 2, (0, 40 if names[0] == "bar" else 0, -30 if "block" in names[0] else 0), bg), (x, 1030)); x += 214
        sheet.save(sys.argv[1] + "/bench.png")
