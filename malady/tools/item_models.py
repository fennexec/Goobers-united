"""Writes the 3D models of Malady's items with their textures. Run in the malady folder: python3 tools/item_models.py

A model is a list of boxes in the usual 16 x 16 x 16 space, the front to the south. Items with moving parts have several models ("frames"), and
dev.malady.client.animation.Holding says which one is seen. The models open in Blockbench, but this script writes over them."""
from modelling import *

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

# ---------------------------------------------------------------- for what is hurt inside

tube = plain("#262b36", 0.08)
ear = Item("stethoscope")
ear.round(3.2, 1, 0, 1.6, metal, x=8, z=8)
ear.round(2.2, 0.8, 1.6, 2.6, plain("#5a6272"), x=8, z=8)
ear.box((7.4, 2.4, 7.4), (8.6, 8, 8.6), tube)
for side in (-1, 1):
    ear.box((7.5, 7.4, 7.5), (8.5, 12.6, 8.5), tube, ("z", -side * 38, (8, 7.8, 8)))
    x = 8 + side * 3.3
    ear.box((x - 0.4, 11.4, 7.6), (x + 0.4, 16, 8.4), metal, ("z", side * 10, (x, 11.4, 8)))
    ear.box((x - side * 0.8 - 0.7, 15.6, 7.3), (x - side * 0.8 + 0.7, 16.8, 8.7), plain("#e8e4da"))
ear.write(gui=(24, -28, 0), size=0.98, first=0.42)

band = lambda x, y, z, side: shade("#343c4c" if int(y * 2) % 3 else "#4c566a", 0.95 + 0.08 * grain(x, y, z))
tie = Item("tourniquet")
tie.round(5.5, 2, 3, 6.5, band)
tie.round(4.6, 1.8, 6.5, 6.6, plain("#1c2028"))
tie.box((4.5, 4, 13.4), (11.5, 6, 14.4), plain("#20242c"))
tie.box((2, 4.2, 14.2), (14, 5.8, 15.6), lambda x, y, z, side: shade(WOOD, 0.8 + 0.25 * grain(x // 3, y, z)), ("z", 22.5, (8, 5, 15)))
tie.write(gui=(34, -28, 0), size=1.05)

folded = lambda x, y, z, side: shade("#f4f0e6" if (int(x) + int(z if side in ("up", "down") else y * 2)) % 2 else "#d8d0be", 0.97 + 0.05 * grain(x, y, z))
gauze_pack = Item("gauze")
gauze_pack.box((3, 2, 4), (13, 4, 12), folded)
gauze_pack.box((3.4, 4, 4.3), (12.7, 6, 11.8), folded)
gauze_pack.box((3, 6, 4), (12.4, 7.6, 11.6), folded)
gauze_pack.box((4, 7.6, 5), (10, 8.6, 11), folded, ("z", 6, (4, 7.6, 8)))
gauze_pack.box((6.4, 1.8, 3.8), (9.6, 7.8, 12.2), plain("#7fb2c4", 0.04))
gauze_pack.write(gui=(32, -35, 0), size=1.1)

def film(x, y, z, side):
    across, along = abs(x - 8), abs(y - 8)
    if side in ("north", "south"):
        if across < 2 and along < 2:
            return shade("#4090a0", 1.15 if across < 1 or along < 1 else 0.85)
        return shade("#f0f8fa" if across > 5 or along > 5 else "#bfd8e0", 0.98 + 0.04 * grain(x, y))
    return shade("#dcecf0", 1)
patch = Item("chest_seal")
patch.box((2, 2, 7.6), (14, 14, 8.2), film)
patch.box((6.5, 6.5, 8.2), (9.5, 9.5, 9), plain("#4090a0"))
patch.box((11, 11, 8.2), (14.6, 14.6, 8.6), plain("#e8d9a8"), ("y", -20, (11, 11, 8)))
patch.write(gui=(12, -24, 0), size=1.05)

hollow = Item("chest_needle")
hollow.box((7.7, -4, 7.7), (8.3, 6, 8.3), steel)
hollow.round(1.2, 0.4, 6, 9, plain("#e07830"))
hollow.round(1.9, 0.6, 9, 10, plain("#b85a20"))
hollow.round(1.3, 0.4, 10, 14, plain("#e8f0f4"))
hollow.round(1.8, 0.6, 14, 15, plain("#b85a20"))
hollow.write(gui=(20, -25, -45), size=1.15)

# ---------------------------------------------------------------- surgery, the points up

scalpel = Item("scalpel")
grip = lambda x, y, z, side: shade("#b4bcc8" if side in ("south", "up", "east") else "#7d8694", (0.72 if 3 < y < 7 and int(y * 2) % 2 else 1) + 0.05 * grain(x, y, z))
scalpel.box((7.2, -2, 7.4), (8.8, 8, 8.6), grip)
scalpel.box((7.45, 8, 7.55), (8.55, 10, 8.45), grip)
edge = lambda x, y, z, side: shade("#ffffff" if x > 8.4 else "#ccd4de", 1)
scalpel.box((7.3, 10, 7.8), (8.9, 13, 8.2), edge)
scalpel.box((7.3, 13, 7.8), (8.5, 14.5, 8.2), edge)
scalpel.box((7.3, 14.5, 7.8), (7.9, 16, 8.2), edge)
scalpel.write(gui=(15, -20, -45), size=1.15)

clamp = Item("clamp")  # like scissors with blunt jaws and a catch between the rings
for i, angle in enumerate((13, 2)):
    if i:
        clamp.frame()
    for side in (-1, 1):
        turn = ("z", side * angle, (8, 8, 8))
        z = 7.7 + 0.35 * side
        clamp.box((7.5 - 0.3 * side, 8, z - 0.4), (8.5 - 0.3 * side, 16, z + 0.4), metal, turn)
        x = 8 + side * 0.6
        clamp.box((x - 0.5, 1, z - 0.4), (x + 0.5, 8, z + 0.4), metal, turn)
        x = 8 + side * 1.6
        for a, b in (((x - 1.7, 0.6), (x + 1.7, 1.4)), ((x - 1.7, -2.6), (x + 1.7, -1.8)), ((x - 1.7, -1.8), (x - 0.9, 0.6)), ((x + 0.9, -1.8), (x + 1.7, 0.6))):
            clamp.box((*a, z - 0.4), (*b, z + 0.4), metal, turn)
    clamp.box((7.2, 7.2, 6.8), (8.8, 8.8, 8.8), plain("#6a7280"))
clamp.write(gui=(15, -20, -45), size=1.05)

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

# ---------------------------------------------------------------- blood bags: a pouch with a hanger and a tube

def pouch(full):
    def paint(x, y, z, side):
        if side == "south" and 5.5 <= x < 10.5 and 6 <= y < 11:  # the label
            return shade("#3fa7a0", 1) if (7.4 < x < 8.6 and 7 <= y < 10 or 8 <= y < 9 and 6.4 < x < 9.6) else shade("#f4f2ea", 0.97)
        rim = x < 4.8 or x > 11.2 or y > 13.4 or y < 3.7
        if full and not rim and y < 12.5:
            return shade("#8e1420", (1.35 if y > 11.8 else 1) * (0.92 + 0.14 * grain(x, y, z)))
        return shade("#dfe6e6", 0.88 + 0.12 * grain(x, y, z)) if rim else (214, 228, 230, 150)
    return paint
for name, full in (("blood_bag", True), ("empty_blood_bag", False)):
    bag = Item(name)
    tube = plain("#a3202c" if full else "#cfd8d8", 0.08)
    bag.box((4, 3, 7 if full else 7.5), (12, 14, 9.4 if full else 8.5), pouch(full))
    bag.box((6, 14, 7.8), (6.8, 15.6, 8.4), plain("#c9d0d0"))
    bag.box((9.2, 14, 7.8), (10, 15.6, 8.4), plain("#c9d0d0"))
    bag.box((6, 15.6, 7.8), (10, 16.2, 8.4), plain("#c9d0d0"))
    bag.box((7.6, 0.4, 7.8), (8.2, 3, 8.4), tube)
    bag.box((8.2, 0.4, 7.8), (12.4, 1, 8.4), tube)
    bag.box((12.4, 0.4, 7.8), (13, 7, 8.4), tube)
    bag.box((12.5, 7, 7.9), (12.9, 9.5, 8.3), steel)
    bag.write(gui=(12, -28, -8), size=1.05)

# ---------------------------------------------------------------- cold pack: warm, and white with frost

pack = Item("cold_pack")
for cold in range(2):
    if cold:
        pack.frame()
    def gel(x, y, z, side, cold=cold):
        seam = side in ("north", "south") and (x < 2.8 or x > 13.2 or y < 4.8 or y > 11.2)
        if side == "south" and (abs(x - 8) < 0.8 and abs(y - 8) < 2.2 or abs(y - 8) < 0.8 and abs(x - 8) < 2.2):
            return shade("#ffffff", 1)
        if cold and grain(x, y, z) > (0.45 if seam else 0.8):  # frost, thickest along the seam
            return shade("#dff1fb", 1)
        return shade("#86c4ec" if cold else "#3f8fc4", (0.8 if seam else 1) * (0.94 + 0.1 * grain(x, y, z)))
    pack.box((2, 4, 7), (14, 12, 9), gel)
    pack.box((3.4, 5.2, 6.4), (12.6, 10.8, 9.6), gel)
pack.write(gui=(22, -30, 0), slots=True)

# ---------------------------------------------------------------- smart watch: a strap to put an arm through; the pulse is written on it by WatchRenderer

watch = Item("smart_watch")
rubber = lambda x, y, z, side: shade("#454d59", (0.8 if side in ("east", "west", "north") and int(z + x) % 3 == 0 else 1) * (0.94 + 0.12 * grain(x, y, z)))
def blank(x, y, z, side):
    return shade("#15181c", 1) if side != "south" else rgb("#1b2229")
def face(x, y, z, side):  # a heart's trace in the lower half
    if side != "south":
        return shade("#15181c", 1)
    line = {7: 8.1, 8: 5.1}.get(int(x), 6.1)  # a pixel a unit, their middles at .1
    return rgb("#4be07c") if abs(y - line) < 0.4 or int(x) == 7 and 6 < y < 8 else rgb("#1b2229")
for front in (face, blank):  # the second is for the wrist, where the time is written on it, and for an empty battery
    if front is blank:
        watch.frame()
    watch.box((1.4, 5.7, 2.6), (2.3, 10.3, 13), rubber)
    watch.box((13.7, 5.7, 2.6), (14.6, 10.3, 13), rubber)
    watch.box((1.4, 5.7, 1.7), (14.6, 10.3, 2.6), rubber)
    watch.box((1.4, 5.7, 13), (14.6, 10.3, 13.9), rubber)
    watch.box((6.6, 5.2, 1.2), (9.4, 10.8, 2.9), plain("#aab2bc", 0.05))  # the buckle
    watch.box((4, 4, 13.4), (12, 12, 15), lambda x, y, z, side: shade("#c4cad2", (1.12 if side == "up" else 0.8 if side == "down" else 1) * (0.97 + 0.05 * grain(x, y, z))))
    watch.box((12, 7.4, 13.9), (12.6, 9.4, 14.7), plain("#3fa7a0", 0.05))
    watch.box((4.6, 4.6, 15), (11.4, 11.4, 15.2), front, glow=9)
watch.write(gui=(16, -24, 0), size=1.1, first=0.3)
bright, dark = ({"type": "minecraft:model", "model": f"malady:item/smart_watch{end}"} for end in ("", "_1"))
save("items/smart_watch", {"model": {"type": "minecraft:select", "property": "minecraft:component", "component": "malady:charge", "cases": [{"when": 0, "model": dark}],
                                     "fallback": {"type": "minecraft:select", "property": "minecraft:display_context", "cases": [{"when": "none", "model": dark}], "fallback": bright}}})

# ---------------------------------------------------------------- surgical mask: three pleats, a wire over the nose, loops for the ears

mask = Item("surgical_mask")
paper = lambda x, y, z, side: shade("#8fcbd0", (0.86 if side == "south" and int(y * 2) % 5 == 0 else 1.06 if side == "up" else 1) * (0.97 + 0.05 * grain(x, y, z)))
white = plain("#f1f5f5", 0.03)
mask.box((1.4, 4.6, 13.3), (14.6, 11, 13.9), paper)
mask.box((2.4, 5.2, 13.9), (13.6, 10.6, 14.5), paper)
mask.box((4, 5.8, 14.5), (12, 10.2, 15.2), paper)
mask.box((1.4, 11, 13.3), (14.6, 11.7, 14.2), white)
mask.box((5.6, 11.1, 14.2), (10.4, 11.6, 14.7), plain("#c9d0d8", 0.04))
mask.box((2, 4, 13.3), (14, 4.6, 14), white)
for x0, x1 in ((0.3, 0.8), (15.2, 15.7)):
    mask.box((x0, 10.2, 6.8), (x1, 10.7, 13.9), white)
    mask.box((x0, 5.4, 6.8), (x1, 5.9, 13.9), white)
    mask.box((x0, 5.9, 6.3), (x1, 10.2, 6.8), white)
    inner = (x1, 1.4) if x0 < 8 else (14.6, x0)
    for y in (5.4, 10.2):
        mask.box((inner[0], y, 13.4), (inner[1], y + 0.5, 13.9), white)
mask.write(gui=(14, -28, 0), size=1.05, first=0.35)

# ---------------------------------------------------------------- scarf: wound around the neck, one end over the chest; knitted like the wool clothes

def knitted(stripes=()):
    def paint(x, y, z, side):
        i, j = int(z if side in ("east", "west") else x), int(z if side in ("up", "down") else y)
        red = not any(a <= y < b for a, b in stripes)
        stitch = 0.84 if (i + 2 * (j % 2)) % 4 == 3 else 1
        return shade("#a63d32" if red else "#e9dfc8", stitch * (0.95 + 0.1 * grain(x, y, z)))
    return paint
wool, end = knitted(), knitted(((1, 2), (3, 5), (6, 7)))
scarf = Item("scarf", 128)
for y0, y1, r, turn in ((9.6, 13.2, 7.7, 3), (12.6, 16, 7.3, -4)):  # two windings, neither quite straight
    lean = ("z", turn, (8, (y0 + y1) / 2, 8))
    scarf.box((8 - r, y0, 8 + r - 2), (8 + r, y1, 8 + r), wool, lean)
    scarf.box((8 - r, y0, 8 - r), (8 + r, y1, 8 - r + 2), wool, lean)
    scarf.box((8 - r, y0, 10 - r), (10 - r, y1, 6 + r), wool, lean, sides="east west up down")
    scarf.box((6 + r, y0, 10 - r), (8 + r, y1, 6 + r), wool, lean, sides="east west up down")
scarf.box((2.2, 9, 12.6), (7.4, 14, 16.3), wool, ("z", 8, (5, 12, 14)))  # the knot
scarf.box((2.6, 0, 11), (7, 10, 14.2), end, ("z", 4, (5, 10, 13)))
scarf.box((5.4, 3, 11), (9.4, 10, 13.6), knitted(((4, 5), (6, 8))), ("z", -7, (7, 10, 13)))
for i in range(4):
    scarf.box((2.7 + 1.1 * i, -1.6, 12), (3.5 + 1.1 * i, 0, 13.2), plain("#e9dfc8", 0.08), ("z", 4, (5, 10, 13)))
scarf.write(gui=(18, -28, 0), size=0.92, first=0.4)

# ---------------------------------------------------------------- sunglasses

def lens(x, y, z, side):
    if side != "south":
        return shade("#15171c", 1)
    i = (x - 1.6) % 6.9
    streak = 1.9 if 1.2 < i - (y - 6) * 0.5 < 2.1 else 1.5 if 2.7 < i - (y - 6) * 0.5 < 3.2 else 1
    return shade((52, 40, 38) if y < 7.5 else (30, 28, 34), streak)
frame = lambda x, y, z, side: shade("#2b2422", (1.5 if side == "up" else 1) * (0.94 + 0.12 * grain(x, y, z)))
glasses = Item("sunglasses")
for x in (1.3, 8.7):
    glasses.box((x, 6, 14.6), (x + 6, 9.6, 15.2), lens)
    glasses.box((x - 0.4, 9.5, 14.4), (x + 6.4, 10.3, 15.5), frame)
    glasses.box((x + 0.3, 5.5, 14.5), (x + 5.7, 6, 15.4), frame)
    glasses.box((x - 0.4, 6, 14.5), (x, 9.5, 15.4), frame)
    glasses.box((x + 6, 6, 14.5), (x + 6.4, 9.5, 15.4), frame)
glasses.box((7.2, 8.3, 14.5), (8.8, 9.1, 15.3), frame)
for x in (0.2, 15.2):
    glasses.box((x, 8.7, 4.6), (x + 0.6, 9.7, 15.4), frame)
    glasses.box((x, 7.2, 4), (x + 0.6, 9.2, 5), frame)
    glasses.box((x - 0.05, 8.9, 13), (x + 0.65, 9.5, 14), plain("#c8a65a", 0.05))
glasses.write(gui=(14, -28, 0), size=1.05, first=0.35)

# ---------------------------------------------------------------- vessels for water: closed, and open at the mouth

hide = lambda x, y, z, side: shade("#8a5a34", (0.8 if side in ("south", "north") and abs(x - 8) < 0.6 else 1) * (0.7 if grain(x // 2, y // 2, z // 2) > 0.8 else 1) * (0.92 + 0.14 * grain(x, y, z)))
cork = lambda x, y, z, side: shade("#c79a5b", 0.85 + 0.3 * grain(x, y, z))
rope = lambda x, y, z, side: shade("#d8c9a2", 0.82 if int(x + y) % 2 else 1.02)
skin = Item("waterskin")
for opened in range(2):
    if opened:
        skin.frame()
    skin.box((4.4, 0, 5.4), (11.6, 1.2, 10.6), hide)
    skin.box((3, 1.2, 4.6), (13, 7, 11.4), hide)
    skin.box((3.8, 7, 5.2), (12.2, 9.4, 10.8), hide)
    skin.box((5.4, 9.4, 6), (10.6, 11.4, 10), hide)
    skin.box((6.4, 11.4, 6.6), (9.6, 12.6, 9.4), rope)
    skin.box((6.7, 12.6, 6.8), (9.3, 13.8, 9.2), hide)
    if not opened:
        skin.box((7.2, 13.8, 7.2), (8.8, 15.4, 8.8), cork)
    skin.box((11.6, 8, 7.5), (12.4, 13.4, 8.5), rope, ("z", 22, (12, 8, 8)))
    skin.box((9.6, 12.4, 7.5), (10.6, 13.2, 8.5), rope)
skin.write(gui=(18, -28, 0), size=1.0)

def tin(x, y, z, side):
    ring = side in ("south", "north") and 3.1 < math.hypot(x - 8, y - 6) < 3.9
    return shade("#c9744a", (0.78 if ring else 1.12 if side == "up" else 1) * (1.22 if side == "south" and 0 < x + y - 11 < 1.2 else 1) * (0.95 + 0.1 * grain(x, y, z)))
strap = lambda x, y, z, side: shade("#5a4334", 0.9 + 0.2 * grain(x, y, z))
can = Item("canteen")
for opened in range(2):
    if opened:
        can.frame()
    can.box((2, 3.2, 5.4), (14, 8.8, 10.6), tin)
    can.box((3.2, 1.6, 5.4), (12.8, 3.2, 10.6), tin)
    can.box((3.2, 8.8, 5.4), (12.8, 10.4, 10.6), tin)
    can.box((5, 0.2, 5.4), (11, 1.6, 10.6), tin)
    can.box((5, 10.4, 5.4), (11, 11.8, 10.6), tin)
    for x0, x1 in ((1.4, 2), (14, 14.6)):
        can.box((x0, 3, 7), (x1, 9, 9), strap)
    can.box((6.6, 11.8, 6.6), (9.4, 13, 9.4), plain("#a85c38"))
    if not opened:
        can.box((6.2, 13, 6.2), (9.8, 15, 9.8), lambda x, y, z, side: shade("#5b626c", 0.85 if int(x * 1.5 + z) % 2 and side != "up" else 1.1))
can.write(gui=(16, -28, 0), size=1.0)

iron = lambda x, y, z, side: shade("#c4c8ce", (0.78 if y < 1.5 or 8.6 < y < 9.4 else 1.1 if side == "up" else 1) * (0.94 + 0.1 * grain(x, y, z)))
def pail(item, level, colour="#3f86d8", x=8, z=8, y=0, handle=True):
    """An open bucket, 9 wide and 10 high."""
    item.box((x - 3.5, y, z - 3.5), (x + 3.5, y + 1, z + 3.5), iron)
    for x0, z0, x1, z1 in ((-4.5, 3.6, 4.5, 4.5), (-4.5, -4.5, 4.5, -3.6), (-4.5, -3.6, -3.6, 3.6), (3.6, -3.6, 4.5, 3.6)):
        item.box((x + x0, y + 1, z + z0), (x + x1, y + 10, z + z1), iron)
    if level:
        item.box((x - 3.6, y + 1, z - 3.6), (x + 3.6, y + 1.4 + level, z + 3.6), lambda px, py, pz, side: shade(colour, (1.35 if grain(px, 1, pz) > 0.86 else 1.12) + 0.05 * grain(px, py, pz)), sides="up")
    if handle:
        for side in (-1, 1):
            item.box((x + side * 4.9 - 0.4, y + 8, z - 0.4), (x + side * 4.9 + 0.4, y + 14, z + 0.4), plain("#7d8694"))
        item.box((x - 5.3, y + 13.4, z - 0.4), (x + 5.3, y + 14.2, z + 0.4), plain("#7d8694"))
bucket = Item("clean_water_bucket")
for i, level in enumerate((7.4, 7.4, 6, 4, 2)):
    if i:
        bucket.frame()
    pail(bucket, level)
bucket.write(gui=(32, -35, 0), size=1.0)

# ---------------------------------------------------------------- water filter: a cloth bag with layers in a ring of wood

def layers(x, y, z, side):
    colour, wild = ("#8c8f94", 0.5) if y > 9 else ("#2c2d31", 0.4) if y > 6.2 else ("#d6c48e", 0.16)
    return shade(colour, 1 - wild / 2 + wild * grain(x, y, z))
weave = cloth("#ddd3bd")
sieve = Item("water_filter")
sieve.round(5.4, 2, 11, 13, lambda x, y, z, side: shade(WOOD, 0.9 + 0.2 * grain(x, y, z)))
sieve.round(4.6, 1.6, 9, 13.05, layers)
sieve.round(4.6, 1.6, 6.2, 9, layers)
sieve.round(4.2, 1.6, 3.6, 6.2, layers)
sieve.round(3.4, 1.2, 1.6, 3.6, weave)
sieve.round(1.8, 0.6, 0.2, 1.6, weave)
for x in (3.2, 12):
    sieve.box((x, 3, 7.5), (x + 0.8, 11, 8.5), weave)
sieve.write(gui=(26, -32, 0), size=1.05)

# ---------------------------------------------------------------- the bucket over a campfire: a block, one below it is the fire

hung = Item("hanging_bucket", 128)
bark = lambda x, y, z, side: shade("#6b4a2c" if side not in ("east", "west") or abs(y - 12.6) > 1 else WOOD, (0.8 if grain(x * 2, y // 3, z * 2) > 0.7 else 1) * (0.92 + 0.14 * grain(x, y, z)))
for x in (-1, 15.6):
    hung.box((x, -16, 7.3), (x + 1.4, 12, 8.7), bark)
    for angle, z in ((24, 7.9), (-24, 8.1)):  # the fork
        hung.box((x + 0.1, 10.6, z - 0.6), (x + 1.3, 15, z + 0.6), bark, ("x", angle, (x, 11, z)))
hung.box((-2.4, 12, 7.4), (18.4, 13.2, 8.6), bark)
pail(hung, 0, y=-1.5)
hung.box((7.3, 11.6, 7.1), (8.7, 13.6, 8.9), plain("#7d8694"))
for colour in ("#6f8a5e", "#3f86d8"):
    for k in (1, 2, 3):
        hung.frame()
        level = 2.2 * k + 1.4
        hung.box((4.4, 0, 4.4), (11.6, level, 11.6), lambda px, py, pz, side, colour=colour: shade(colour, (1.35 if grain(px, 1, pz) > 0.86 else 1.1) + 0.05 * grain(px, py, pz)), sides="up")
for folder in ("textures/block", "models/block", "blockstates"):
    os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)
hung.image.save(f"{ASSETS}/textures/block/hanging_bucket.png", optimize=True)
names = ["base"] + [f"{kind}{k}" for kind in ("raw", "clean") for k in (1, 2, 3)]
for name, elements in zip(names, hung.frames):
    save(f"models/block/hanging_bucket_{name}", {"ambientocclusion": False, "textures": {"0": "malady:block/hanging_bucket", "particle": "minecraft:block/iron_block"}, "elements": elements})
parts = []
for axis, turned in (("x", {}), ("z", {"y": 90})):
    parts.append({"when": {"axis": axis}, "apply": {"model": "malady:block/hanging_bucket_base", **turned}})
    for k in (1, 2, 3):
        for kind, heat in (("raw", "0|1|2|3"), ("clean", "4")):
            parts.append({"when": {"axis": axis, "water": str(k), "heat": heat}, "apply": {"model": f"malady:block/hanging_bucket_{kind}{k}", **turned}})
save("blockstates/hanging_bucket", {"multipart": parts})
