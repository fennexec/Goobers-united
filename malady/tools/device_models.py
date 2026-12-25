"""Writes the blocks of Malady's devices: models, textures, blockstates and loot tables. Run in the malady folder: python3 tools/device_models.py

As in item_models.py the front is to the south. Each part is a model of its own: the blockstates put them together, and doors are moved by
dev.malady.client.device.DeviceRenderers."""
from modelling import *

DATA = "src/main/resources/data"
WHITE, GREY, DARK, STEEL, BLACK, RED, TEAL = "#e6e8ea", "#b4bac2", "#4b525c", "#a7b0bb", "#17191d", "#c23a32", "#3fa7a0"
TURN = {"south": 0, "west": 90, "north": 180, "east": 270}

def data(path, content):
    os.makedirs(os.path.dirname(f"{DATA}/{path}"), exist_ok=True)
    with open(f"{DATA}/{path}.json", "w") as out:
        json.dump(content, out, indent="\t")
        out.write("\n")

def edged(a, b, colour, rough=0.03, edge=0.86):
    """A panel: darker along its edges, lighter at the top."""
    def paint(x, y, z, side):
        at = {"up": (x, z), "down": (x, z), "north": (x, y), "south": (x, y), "east": (z, y), "west": (z, y)}[side]
        low, high = {"up": ((a[0], a[2]), (b[0], b[2])), "down": ((a[0], a[2]), (b[0], b[2]))}.get(side,
            ((a[0], a[1]), (b[0], b[1])) if side in ("north", "south") else ((a[2], a[1]), (b[2], b[1])))
        rim = any(at[k] - low[k] < 1 or high[k] - at[k] < 1 for k in (0, 1))
        top = side not in ("up", "down") and b[1] - y < 1
        return shade(colour, (1.06 if top else edge if rim else 1) + rough * (2 * grain(x, y, z) - 1))
    return paint

class Device(Item):
    def __init__(self, name):
        super().__init__(name, 128)
        self.names = ["base"]

    def part(self, name):
        self.names.append(name)
        return self.frame()

    def panel(self, a, b, colour, **more):
        self.box(a, b, edged(a, b, colour), **more)

    def finish(self, always, when, item, gui=0.62, lift=0, states=None):
        """always: parts that are always seen; when: [(condition, part)]; item: parts of the item; states: a whole blockstate instead of the first two"""
        for folder in ("textures/block", "models/block", "models/item", "items", "blockstates"):
            os.makedirs(f"{ASSETS}/{folder}", exist_ok=True)
        self.image.save(f"{ASSETS}/textures/block/{self.name}.png", optimize=True)
        textures = {"0": f"malady:block/{self.name}", "particle": f"malady:block/{self.name}_particle"}
        Image.new("RGBA", (16, 16), rgb(WHITE) + (255,)).save(f"{ASSETS}/textures/block/{self.name}_particle.png")
        parts = dict(zip(self.names, self.frames))
        for name, elements in parts.items():
            save(f"models/block/{self.name}_{name}", {"ambientocclusion": False, "textures": textures, "elements": elements})
        look = lambda facing, name: {"model": f"malady:block/{self.name}_{name}", **({"y": TURN[facing]} if TURN[facing] else {})}
        multipart = []
        for facing in TURN:
            for name in always:
                multipart.append({"when": {"facing": facing}, "apply": look(facing, name)})
            for condition, name in when:
                multipart.append({"when": {"facing": facing, **condition}, "apply": look(facing, name)})
        save(f"blockstates/{self.name}", {"multipart": states or multipart})
        show = lambda turn, move, scale: {"rotation": turn, "translation": move, "scale": [scale] * 3}
        display = {"gui": show([28, 35, 0], [0, lift, 0], gui), "ground": show([0, 0, 0], [0, 3, 0], 0.3), "fixed": show([0, 180, 0], [0, 0, 0], 0.5),
                   "on_shelf": show([0, 180, 0], [0, 0, 0], 0.9), "head": show([0, 180, 0], [0, 14, 0], 1),
                   "thirdperson_righthand": show([75, 45, 0], [0, 2.5, 0], 0.375), "thirdperson_lefthand": show([75, 45, 0], [0, 2.5, 0], 0.375),
                   "firstperson_righthand": show([0, -35, 0], [0, 0, 0], 0.4), "firstperson_lefthand": show([0, -35, 0], [0, 0, 0], 0.4)}
        save(f"models/item/{self.name}", {"gui_light": "side", "ambientocclusion": False, "textures": textures,
                                          "elements": [e for name in item for e in parts[name]], "display": display})
        save(f"items/{self.name}", {"model": {"type": "minecraft:model", "model": f"malady:item/{self.name}"}})
        data(f"malady/loot_table/blocks/{self.name}", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"malady:{self.name}"}],
                                                                                         "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
        DEVICES.append(f"malady:{self.name}")

DEVICES = []
flat = lambda colour: lambda x, y, z, side: rgb(colour)
def cross(cx, cy, size, on, under):
    """A teal cross on the front of a paint."""
    def paint(x, y, z, side):
        dx, dy = abs(x - cx), abs(y - cy)
        return shade(on, 1) if side == "south" and (dx < size / 3 and dy < size or dy < size / 3 and dx < size) else under(x, y, z, side)
    return paint
def lamp(x, y, z, w=1, h=1, off="#4a2a28", on="#59e07a"):
    """A small lamp in front, in the parts off and on. Gives the two paints to be used there."""
    return ((x, y, z), (x + w, y + h, z + 0.25)), flat(off), flat(on)

# ---------------------------------------------------------------- water purifier: murky water left, clean water right, a filter between

d = Device("water_purifier")
d.panel((1, 0, 1), (15, 3.5, 15), GREY)
d.box((2, 0.8, 15), (14, 2.8, 15.2), lambda x, y, z, side: shade(DARK, 0.95 + 0.1 * grain(x, y)), sides="south up down east west")
d.panel((1, 3.5, 1), (15, 13.5, 4), WHITE)
d.panel((1, 13.5, 1), (15, 16, 15), WHITE)
d.box((3, 14.2, 15), (5, 15.2, 15.1), flat("#7a8a5a"), sides="south")
d.box((11, 14.2, 15), (13, 15.2, 15.1), flat("#4a9ae0"), sides="south")
def cartridge(x, y, z, side):  # layers of gravel, coal and sand
    return shade(("#8c8f94", "#2c2d31", "#d6c48e")[int((y - 3.5) / 3.4) % 3], 0.88 + 0.24 * grain(x * 1.3, y * 1.3, z))
d.box((7, 3.5, 7), (9, 13.5, 11), cartridge, sides="north south east west")
for y in (3.5, 6.7, 10, 13):
    d.box((6.8, y, 6.8), (9.2, y + 0.5, 11.2), flat("#8a929c"))
d.box((10.4, 4.2, 14), (11.6, 5.2, 16), flat(STEEL))  # the tap
d.box((10.6, 3.4, 15), (11.4, 4.2, 15.8), flat(STEEL))
d.box((10.2, 5.2, 14.6), (11.8, 5.7, 15.2), flat(TEAL))
def tank(x, y, z, side):
    mark = side == "south" and int(y * 2) % 5 == 0 and (x % 7) < 2.4
    return (90, 110, 120, 190) if mark else (255, 255, 255, 95) if side == "south" and 0.9 < (x - 1.5) % 7.9 < 1.9 and y > 5 else (205, 228, 236, 48)
d.part("glass")
for x in (1.5, 9.4):
    d.box((x, 3.5, 5), (x + 5.1, 13.5, 14), tank, sides="north south east west")
for name, x, colour in (("raw", 1.5, "#77805a"), ("clean", 9.4, "#4d9fe8")):
    for k in range(1, 5):
        d.part(f"{name}{k}")
        def water(px, py, pz, side, colour=colour, k=k):
            speck = name == "raw" and grain(px * 2, py * 2, pz) > 0.93
            return shade(colour, 0.78 if speck else (1.2 if side == "up" else 0.82 + 0.03 * (py - 3)) + 0.05 * grain(px, py, pz))
        d.box((x + 0.3, 3.5, 5.3), (x + 4.8, 3.7 + 2.3 * k, 13.7), water, sides="north south east west up")
lit, off, on = lamp(3, 1.3, 15.2)
d.part("off").box(*lit, off)
d.part("on").box(*lit, on, glow=15)
d.finish(["base", "glass"], [({"raw": str(k)}, f"raw{k}") for k in range(1, 5)] + [({"clean": str(k)}, f"clean{k}") for k in range(1, 5)]
         + [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "raw2", "clean3", "off", "glass"])

# ---------------------------------------------------------------- sterilizer: a small steam chamber with a round window in the door

d = Device("sterilizer")
d.panel((1, 0, 1), (15, 2.5, 14), GREY)
d.panel((1, 12.5, 1), (15, 14, 14), WHITE)
d.panel((1, 2.5, 1), (2.5, 12.5, 14), WHITE)
d.panel((11.5, 2.5, 1), (15, 12.5, 14), WHITE)
d.panel((2.5, 2.5, 1), (11.5, 12.5, 2.5), WHITE)
inner = lambda x, y, z, side: shade("#7d858f", (0.62 + 0.03 * z) * (0.95 + 0.1 * grain(x, y, z)))
d.box((2.6, 2.51, 2.51), (11.4, 2.6, 13.9), inner, sides="up")
d.box((2.51, 2.5, 2.5), (2.6, 12.5, 13.9), inner, sides="east")
d.box((11.4, 2.5, 2.5), (11.49, 12.5, 13.9), inner, sides="west")
d.box((2.5, 2.5, 2.51), (11.5, 12.5, 2.6), inner, sides="south")
d.box((2.5, 12.4, 2.5), (11.5, 12.49, 13.9), inner, sides="down")
d.box((2.7, 5.4, 3), (11.3, 5.8, 13.5), lambda x, y, z, side: shade(STEEL, 0.7 if int(x) % 2 else 1.05))  # the tray
d.box((12, 9.5, 14), (14.4, 11.9, 14.3), lambda x, y, z, side: shade("#f4f2ea" if side == "south" else DARK, 1))  # the gauge
d.box((13, 10.4, 14.3), (13.3, 11.6, 14.4), flat(RED), ("z", -45, (13.15, 10.6, 14.3)))
d.box((12.2, 5.8, 14), (14.2, 7.8, 14.6), flat(DARK))  # a knob
d.box((13, 6.8, 14.6), (13.4, 7.8, 14.7), flat(WHITE), sides="south")
d.box((3, 14, 4), (4.5, 14.8, 5.5), flat(STEEL))  # the valve
d.box((12, 0.6, 14), (14, 1.9, 14.1), cross(13, 1.25, 0.9, TEAL, flat("#f4f2ea")), sides="south")
lit, off, on = lamp(12.8, 3.6, 14, on="#ffb347")
d.part("off").box(*lit, off)
d.part("on").box(*lit, on, glow=15)
d.box((2.7, 2.7, 2.7), (11.3, 3.1, 13.4), lambda x, y, z, side: shade("#ff9a3c", 0.85 + 0.3 * grain(x, y, z)), glow=12)
def door(x, y, z, side):
    r = math.hypot(x - 7, y - 7.5)
    if side in ("south", "north") and r < 3.1:
        return shade("#25323a", 1.5 if r < 2.4 and x - 7 + 8 - y in (0, 1) else 1.6 if abs(x - y + 1.5) < 0.6 and r < 2.4 else 1)
    return shade(STEEL, 0.72 if r < 4 and side == "south" else (1 if 3 < x < 11 and 3.5 < y < 11.5 else 0.88) * (0.97 + 0.06 * grain(x, y, z)))
d.part("door")
d.box((2.2, 2.7, 14), (11.7, 12.3, 15), door)
d.box((10.2, 5.5, 15), (11, 9.5, 15.8), flat(DARK))
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off", "door"])

# ---------------------------------------------------------------- medical fridge: a cold light behind a glass door

d = Device("medical_fridge")
d.panel((0, 0, 1), (16, 1.5, 14), DARK)
d.panel((0, 14.5, 1), (16, 16, 14), WHITE)
d.panel((0, 1.5, 1), (1.5, 14.5, 14), WHITE)
d.panel((14.5, 1.5, 1), (16, 14.5, 14), WHITE)
d.panel((1.5, 1.5, 1), (14.5, 14.5, 2.5), WHITE)
for shelf in (5.6, 9.9):
    d.box((1.6, shelf, 2.6), (14.4, shelf + 0.3, 13), lambda x, y, z, side: shade("#c9d6de", 0.75 if int(x) % 2 and side in ("up", "down") else 1.05))
def lining(light):
    return lambda x, y, z, side: shade("#dcebf2", light * (0.97 + 0.05 * grain(x, y, z)))
for name, light, glow in (("off", 0.5, 0), ("on", 1.0, 11)):
    d.part(name)
    paint = lining(light)
    d.box((1.6, 1.51, 2.6), (14.4, 1.6, 13.9), paint, sides="up", glow=glow)
    d.box((1.51, 1.5, 2.5), (1.6, 14.5, 13.9), paint, sides="east", glow=glow)
    d.box((14.4, 1.5, 2.5), (14.49, 14.5, 13.9), paint, sides="west", glow=glow)
    d.box((1.5, 1.5, 2.51), (14.5, 14.5, 2.6), paint, sides="south", glow=glow)
    d.box((3, 14.2, 11), (13, 14.49, 12.5), flat("#eefaff" if glow else "#7c868c"), sides="down north south east west", glow=15 if glow else 0)
d.part("door")
for a, b in (((0.2, 1.3, 14), (15.8, 3, 15.4)), ((0.2, 13, 14), (15.8, 15.8, 15.4)), ((0.2, 3, 14), (1.9, 13, 15.4)), ((14.1, 3, 14), (15.8, 13, 15.4))):
    d.panel(a, b, WHITE)
d.box((6.5, 13.2, 15.4), (9.5, 15.6, 15.5), cross(8, 14.4, 1.2, TEAL, flat(WHITE)), sides="south")
d.box((14.4, 6, 15.4), (15.2, 10.5, 16), flat(STEEL))
d.box((1.9, 3, 14.6), (14.1, 13, 14.9), lambda x, y, z, side: (255, 255, 255, 110) if (x + y) % 9 < 1.2 else (190, 222, 236, 42), sides="north south")
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off", "door"], gui=0.6)

# ---------------------------------------------------------------- patient monitor: what the screen shows is drawn by DeviceRenderers

d = Device("patient_monitor")
d.panel((4, 0, 5), (12, 1, 11), DARK)
d.box((7, 1, 7), (9, 3.5, 9), flat("#6a727d"))
d.panel((1, 3, 5.5), (15, 14, 9), WHITE)
frame = lambda x, y, z, side: shade("#d3d7db", 0.96 + 0.06 * grain(x, y, z))
for a, b in (((1, 3, 9), (15, 5, 10)), ((1, 13, 9), (15, 14, 10)), ((1, 5, 9), (2, 13, 10)), ((14, 5, 9), (15, 13, 10))):
    d.box(a, b, frame)
d.box((2, 5, 9), (14, 13, 9.2), lambda x, y, z, side: shade(BLACK, 1 + 0.5 * (grain(x, y) > 0.9)), sides="south")
for k, colour in enumerate((TEAL, "#8d959f", "#8d959f")):
    d.box((8.6 + 1.6 * k, 3.6, 10), (9.7 + 1.6 * k, 4.4, 10.3), flat(colour))
d.box((5, 14, 6.6), (5.8, 15.2, 7.6), flat(DARK))
d.box((10.2, 14, 6.6), (11, 15.2, 7.6), flat(DARK))
d.box((5, 15.2, 6.6), (11, 16, 7.6), flat(DARK))
d.box((15, 6, 6.5), (15.6, 7.2, 7.7), flat(TEAL))  # the lead to the patient
d.box((15.2, 1, 6.9), (15.5, 6, 7.2), flat("#5b636e"))
d.box((15.2, 0, 6.9), (15.5, 1, 11), flat("#5b636e"))
d.box((14.6, 0, 11), (16, 0.8, 12.6), flat("#d9dde1"))
lit, off, on = lamp(2.2, 3.6, 10)
d.part("off").box(*lit, off)
d.part("on").box(*lit, on, glow=15)
d.part("picture")  # of the item only
def trace(x, y, z, side):
    beat = {5: 9, 6: 9, 7: 11.6, 8: 6.6, 9: 9}.get(int(x), 9)
    return rgb("#4be07c") if int(y) == int(beat) and x > 2.5 and x < 13.5 else rgb("#58b7e8") if y < 6.5 and int(x) in (3, 4, 6, 7) else rgb(BLACK)
d.box((2, 5, 9.2), (14, 13, 9.25), trace, sides="south")
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off", "picture"], gui=0.68)

# ---------------------------------------------------------------- room heater: rods behind a grill

d = Device("room_heater")
for x in (2, 12):
    d.box((x, 0, 4.5), (x + 2, 1.2, 11.5), flat(DARK))
d.panel((1, 1.2, 4), (15, 3.2, 12), WHITE)
d.panel((1, 11, 4), (15, 14, 12), WHITE)
d.panel((1, 3.2, 4), (2.2, 11, 12), WHITE)
d.panel((13.8, 3.2, 4), (15, 11, 12), WHITE)
d.box((2.2, 3.2, 4), (13.8, 11, 5), edged((2.2, 3.2, 4), (13.8, 11, 5), WHITE), sides="north")
d.box((2.2, 3.2, 5), (13.8, 11, 6), lambda x, y, z, side: shade("#8f979f", 0.7 + 0.25 * (int(y) % 2)), sides="south")
for x in range(6):
    d.box((3 + 1.9 * x, 3.2, 11.2), (3.4 + 1.9 * x, 11, 11.6), flat("#70777f"))
for x in range(5):  # slits for the warm air
    d.box((2.6 + 2.3 * x, 14, 6), (4.2 + 2.3 * x, 14.05, 10), flat("#5a6169"), sides="up")
d.box((8.4, 11.6, 12), (14, 13.4, 12.2), flat(BLACK), sides="south up down east west")
d.box((2.2, 11.8, 12), (3.8, 13.2, 12.6), flat(DARK))
d.box((2.8, 12.6, 12.6), (3.2, 13.2, 12.7), flat(RED), sides="south")
for name, colour, glow in (("off", "#6b5a55", 0), ("on", "#ff7a2a", 15)):
    d.part(name)
    for y in (4.4, 6.7, 9):
        d.box((2.2, y, 7.6), (13.8, y + 0.9, 8.5), lambda x, y, z, side, colour=colour, glow=glow: shade(colour, (1.15 if glow and int(x) % 3 == 1 else 1) * (0.94 + 0.1 * grain(x, y))), glow=glow)
    if glow:
        d.box((2.2, 3.2, 6), (13.8, 11, 6.05), lambda x, y, z, side: shade("#c4582a", 0.7 + 0.35 * (1 - abs((y - 0.5) % 2.3 - 1.1) / 1.1)), sides="south", glow=8)
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off"], gui=0.68)

# ---------------------------------------------------------------- air conditioner: on the wall, a flap opens when it blows

d = Device("air_conditioner")
d.panel((0.5, 8, 0), (15.5, 15, 5), WHITE)
d.panel((0.5, 9, 5), (15.5, 14.4, 6), WHITE)
for y in (11.6, 12.6, 13.6):
    d.box((1.2, y, 6), (8.4, y + 0.3, 6.05), flat("#c2c8ce"), sides="south")
for x in range(6):
    d.box((1.4 + 2.3 * x, 15, 1), (2.8 + 2.3 * x, 15.05, 4), flat("#5a6169"), sides="up")
d.box((9.2, 11, 6), (14.8, 13.2, 6.15), flat(BLACK), sides="south up down east west")
d.box((1, 7.9, 1.6), (15, 8, 5), flat("#3a4149"), sides="down south north")
for x in range(7):
    d.box((1.8 + 2 * x, 7.7, 2.2), (2 + 2 * x, 8, 4.6), flat("#8b939c"))
d.part("off").panel((1, 7.6, 1.8), (15, 7.9, 5.6), GREY)
d.part("on").box((1, 7.6, 1.8), (15, 7.9, 5.6), edged((1, 7.6, 1.8), (15, 7.9, 5.6), GREY), ("x", 45, (8, 7.75, 1.8)))
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off"], gui=0.68, lift=-2)

# ---------------------------------------------------------------- central air unit: a large fan behind a guard; the fan is turned by CentralAirRenderer

d = Device("central_air")
d.panel((0, 0, 0), (16, 1, 16), DARK)
d.panel((0, 1, 0), (16, 11.8, 13), GREY, sides="north east west")
d.panel((0, 11.8, 0), (16, 16, 16), WHITE)
d.panel((0, 1, 13), (1.6, 11.8, 16), GREY)
d.panel((14.4, 1, 13), (16, 11.8, 16), GREY)
d.box((1.6, 1, 12.9), (14.4, 11.8, 13), lambda x, y, z, side: shade("#1d2126", 0.9 + 0.2 * grain(x, y)), sides="south")
def guard(x, y, z, side):  # rings of wire around the middle, with four spokes
    r = math.hypot(x - 8, y - 6.4)
    return shade("#c3cad2", 1) + (255,) if r > 5.5 else shade("#8b949f", 1) + (255,) if 3 < r < 3.8 else (0, 0, 0, 0)
d.box((1.6, 1, 15.5), (14.4, 11.8, 15.5), guard, sides="south")
d.box((4.6, 12.8, 16), (15.2, 15.2, 16.1), flat(BLACK), sides="south up down east west")
for side, a, b in (("west", (-0.02, 3, 3), (0, 11, 11)), ("east", (16, 3, 3), (16.02, 11, 11)), ("up", (3, 16, 3), (13, 16.02, 13)), ("north", (3, 3, -0.02), (13, 11, 0))):  # collars for the ducts
    def collar(x, y, z, face, side=side, a=a, b=b):
        at = {"west": (z, y), "east": (z, y), "up": (x, z), "north": (x, y)}[side]
        low, high = {"west": ((3, 3), (11, 11)), "east": ((3, 3), (11, 11)), "up": ((3, 3), (13, 13)), "north": ((3, 3), (13, 11))}[side]
        rim = min(at[0] - low[0], high[0] - at[0], at[1] - low[1], high[1] - at[1])
        return shade(STEEL, 1.1) if rim < 1 else shade("#59616b", 0.8 + 0.25 * (int(at[1]) % 2))
    d.box(a, b, collar, sides=side)
lit, off, on = lamp(1.4, 13.4, 16)
d.part("off").box(*lit, off)
d.part("on").box(*lit, on, glow=15)
d.part("fan")
blade = lambda x, y, z, side: shade("#7fb4c0", 0.85 + 0.12 * grain(x, y))
for k, (w, h) in enumerate(((1, 0), (0, 1), (-1, 0), (0, -1))):  # around 8, 6
    cx, cy = 8 + 2.9 * w, 6 + 2.9 * h
    d.box((cx - (2.2 if w else 1.1), cy - (2.2 if h else 1.1), 14.2), (cx + (2.2 if w else 1.1), cy + (2.2 if h else 1.1), 14.4), blade, ("x" if w else "y", 22.5 * (w or h), (cx, cy, 14.3)))
d.box((6.9, 4.9, 13.8), (9.1, 7.1, 14.9), lambda x, y, z, side: shade(TEAL, 0.95 + 0.1 * grain(x, y)))
d.finish(["base"], [({"lit": "false"}, "off"), ({"lit": "true"}, "on")], ["base", "off", "fan"], gui=0.6)

# ---------------------------------------------------------------- air duct: sheet metal with folded joints; the arm goes to the south

d = Device("air_duct")
def sheet(x, y, z, side):  # crossed folds, as sheets are stiffened
    u, v = {"up": (x, z), "down": (x, z), "north": (x, y), "south": (x, y), "east": (z, y), "west": (z, y)}[side]
    fold = min(abs(u - v), abs(u + v - 16)) < 0.6
    light = {"up": 1.08, "down": 0.86}.get(side, 0.98)
    return shade("#b9c1ca", light * (1.12 if fold else 1) * (0.97 + 0.06 * grain(x, y, z)))
sleeve = lambda x, y, z, side: shade("#aab3bd", {"up": 1.08, "down": 0.86}.get(side, 0.98) * (0.97 + 0.06 * grain(x, y, z)))
rim = lambda x, y, z, side: shade("#8b949f", {"up": 1.1, "down": 0.85}.get(side, 1) * (0.96 + 0.08 * grain(x, y, z)))
d.box((3, 3, 3), (13, 13, 13), sheet)
d.part("arm")
d.box((3, 3, 13), (13, 13, 16), sleeve, sides="up down east west")
d.box((2.6, 2.6, 15), (13.4, 13.4, 16), rim, sides="up down east west north")
d.part("wall")  # along z: a plate on either side of the wall
plate = edged((0, 0, 0), (16, 16, 16), "#c9d0d8")
d.box((0, 0, 0), (16, 16, 16), plate, sides="north south")
bolt = flat("#6d7681")
for x in (1, 14):
    for y in (1, 14):
        d.box((x, y, -0.2), (x + 1, y + 1, 16.2), bolt, sides="north south up down east west")
ARMS = {"south": {}, "west": {"y": 90}, "north": {"y": 180}, "east": {"y": 270}, "up": {"x": 90}, "down": {"x": 270}}
part = lambda name, turn: {"model": f"malady:block/{d.name}_{name}", **turn}
d.finish([], [], ["base"], states=[{"apply": part("base", {})}] + [{"when": {side: "true"}, "apply": part("arm", turn)} for side, turn in ARMS.items()]
         + [{"when": {"through": axis}, "apply": part("wall", turn)} for axis, turn in (("z", {}), ("x", {"y": 90}), ("y", {"x": 90}))])
straight = json.load(open(f"{ASSETS}/models/item/air_duct.json"))  # the item is a straight piece
straight["elements"] = [e for e in d.frames[0]] + d.frames[1]
for e in d.frames[1]:
    back = json.loads(json.dumps(e))
    back["from"][2], back["to"][2] = 16 - e["to"][2], 16 - e["from"][2]
    if "north" in back["faces"]:
        back["faces"]["south"] = back["faces"].pop("north")
    straight["elements"].append(back)
mouth = Item("mouth", 128)
mouth.image, mouth.faces, mouth.row, mouth.at, mouth.high = d.image, d.faces, d.row, d.at, d.high  # on the same texture
mouth.box((4, 4, 16), (12, 12, 16.05), lambda x, y, z, side: shade("#30363e", 0.7 + 0.05 * (y - 4)), sides="south")
mouth.box((2.6, 2.6, 15.95), (13.4, 13.4, 16), rim, sides="south")
d.image.save(f"{ASSETS}/textures/block/air_duct.png", optimize=True)
straight["elements"] += mouth.frames[0]
save("models/item/air_duct", straight)

# ---------------------------------------------------------------- air vent: a frame with slats that turn

d = Device("air_vent")
for a, b in (((1, 1, 0), (15, 2.8, 2.4)), ((1, 13.2, 0), (15, 15, 2.4)), ((1, 2.8, 0), (2.8, 13.2, 2.4)), ((13.2, 2.8, 0), (15, 13.2, 2.4))):
    d.panel(a, b, WHITE)
d.box((2.8, 2.8, 0), (13.2, 13.2, 0.3), lambda x, y, z, side: shade("#23272d", 0.9 + 0.2 * grain(x, y)), sides="south")
for x in (1.4, 13.8):
    d.box((x, 7.6, 2.4), (x + 0.8, 8.4, 2.6), flat("#7d8792"))
d.part("open")
for k in range(4):
    y = 4.1 + 2.6 * k
    d.box((2.8, y - 1.1, 1.2), (13.2, y + 1.1, 1.5), edged((2.8, y - 1.1, 1.2), (13.2, y + 1.1, 1.5), GREY), ("x", 45, (8, y, 1.35)))
d.part("closed")
for k in range(4):
    y = 4.1 + 2.6 * k
    d.box((2.8, y - 1.25, 1.2), (13.2, y + 1.25, 1.5), edged((2.8, y - 1.25, 1.2), (13.2, y + 1.25, 1.5), GREY))
d.finish([], [], ["base", "open"], gui=0.8, states=[{"when": {"facing": side, **when}, "apply": part(name, turn)} for side, turn in ARMS.items()
         for name, when in (("base", {}), ("open", {"open": "true"}), ("closed", {"open": "false"}))])

flat_item = json.load(open(f"{ASSETS}/models/item/air_vent.json"))  # in the middle of its slot, not at the wall
for e in flat_item["elements"]:
    for at in (e["from"], e["to"]) + ((e["rotation"]["origin"],) if "rotation" in e else ()):
        at[2] += 6.8
save("models/item/air_vent", flat_item)

data("minecraft/tags/block/mineable/pickaxe", {"values": DEVICES + ["malady:fireplace", "malady:chimney", "malady:mortar"]})

# ---------------------------------------------------------------- the icon of the Health app

icon = Image.new("RGBA", (16, 16))
for x in range(16):
    for y in range(16):
        if (x in (0, 15)) + (y in (0, 15)) > 1:
            continue
        colour = shade(TEAL, 1.12 - 0.02 * y)
        if min(x, 15 - x, y, 15 - y) == 0:
            colour = shade(TEAL, 0.75)
        if 6 <= x <= 9 and 3 <= y <= 12 or 6 <= y <= 9 and 3 <= x <= 12:
            colour = rgb("#f4f6f5")
        line = {3: 7, 4: 7, 5: 7, 6: 5, 7: 9, 8: 10, 9: 7, 10: 7, 11: 7, 12: 7}
        if line.get(x) == y or x in (6, 7) and y in (6, 8):
            colour = rgb("#c23a32")
        icon.putpixel((x, y), colour + (255,))
os.makedirs(f"{ASSETS}/textures/gui/sprites/app", exist_ok=True)
icon.save(f"{ASSETS}/textures/gui/sprites/app/health.png")

# ---------------------------------------------------------------- empty slots for what is worn: faint outlines, as those of Minecraft

SLOTS = {
    "head": """
................
................
................
.....######.....
....#......#....
....#......#....
....#......#....
....########....
....#......#....
.##############.
.#............#.
.##############.
................
................
................
................""",
    "eyes": """
................
................
................
................
................
.#####....#####.
#.....####.....#
#.....#..#.....#
#.....#..#.....#
#.....#..#.....#
.#####....#####.
................
................
................
................
................""",
    "face": """
................
................
................
................
#..############.
.#.#..........#.
..##.########.#.
...#..........#.
...#.########.#.
..##..........#.
.#..#.######.#..
#....#......#...
......######....
................
................
................""",
    "neck": """
................
..#..........#..
..#..........#..
..#..........#..
...#........#...
...#........#...
....#......#....
.....##..##.....
.......##.......
......####......
.....#....#.....
.....#....#.....
......#..#......
.......##.......
................
................""",
    "left_wrist": """
................
.....######.....
.....#....#.....
.....#....#.....
....########....
...#........#...
...#...#....#...
...#...#....##..
...#...###..##..
...#........#...
...#........#...
....########....
.....#....#.....
.....#....#.....
.....######.....
................""",
    "underwear": """
................
................
...##......##...
...##......##...
...##......##...
...###....###...
...#.######.#...
...#........#...
...#........#...
...#........#...
...#........#...
...#........#...
...#........#...
...##########...
................
................""",
    "outerwear": """
................
....########....
..###.#..#.###..
.#...#.##.#...#.
.#....#..#....#.
.#.#...##...#.#.
.#.#...#....#.#.
.#.#...#.#..#.#.
.#.#...#....#.#.
.#.#...#.#..#.#.
.###...#....###.
...#...#.#..#...
...#...#....#...
...##########...
................
................""",
}
SLOTS["right_wrist"] = "\n".join(row[::-1] for row in SLOTS["left_wrist"].split("\n"))
os.makedirs(f"{ASSETS}/textures/gui/sprites/wear", exist_ok=True)
for name, art in SLOTS.items():
    picture = Image.new("RGBA", (16, 16))
    for y, row in enumerate(art.strip("\n").split("\n")):
        for x, c in enumerate(row):
            if c == "#":
                picture.putpixel((x, y), rgb("#555555") + (255,))
    picture.save(f"{ASSETS}/textures/gui/sprites/wear/{name}.png")
