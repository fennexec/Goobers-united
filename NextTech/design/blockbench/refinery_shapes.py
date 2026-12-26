"""The shapes of the refinery (written by generate_oil.py): 64 x 80 x 32 pixels, facing north, x = 0 at the control block."""
from kit_mesh import Mesh
from kit_plan import ANVIL, COPPER, Plan, TABLE

COLUMN = (34, 16)    # x, z
CONDENSER = (55, 9)
FLARE = (42, 28)
FAN = 47.8           # how high the condenser's fan turns


def connection(turn, x, z, band=None):
    """A connection for a pipe in the middle of a block's side, as wide as a pipe and with its picture. x, z: the block's middle; turn: 0 east, 90 south, 180 west, 270 north."""
    m = Mesh()
    for face, at in (("up", 11), ("down", 5), ("north", 5), ("south", 11)):
        m.panel("metal_pipe", face, at, 3.5, 5, 6.6, 11, uv=(11, 5, 15, 11))
    m.box([6.5, 4, 4], [8, 12, 12], band or "steel", 0.3)  # in its fluid's colour
    m.panel("rubber", "east", 8.02, 6, 6, 10, 10)
    return m.turned(1, turn, (0, 0, 8)).moved((x, 0, z - 8))


def frame():
    m = Mesh()
    m.box([0, 0, 0], [64, 1, 32], "dark", 0.2)
    for z in (0.2, 28.8):
        m.box([0.2, 1, z], [63.8, 3, z + 3], "steel", 0.25, skip=("down",))
    for x in (0.2, 60.8):
        m.box([x, 1, 3.2], [x + 3, 3, 28.8], "steel", 0.25, skip=("down", "north", "south"), faces={"up": "hazard"})
    m.panel("plate", "up", 2, 3.2, 3.2, 60.8, 28.8)
    # where the cable comes in
    m.box([3, 3, 1], [13, 11, 6], "dark", 0.4)
    for x in (5, 8, 11):
        m.rod(2, 0, 1.2, (x, 6), 1, "copper", 0.2)
    m.panel("lit", "north", 0.95, 7, 8.6, 9, 9.6, uv=(10, 10, 14, 14))
    m.box([6.5, 11, 3], [9.5, 20, 5], "steel", 0.2, skip=("up", "down"))
    return m


def controls():
    m = Mesh()
    m.box([1.6, 20, 2], [14.4, 28, 6], "dark", 0.4)
    m.panel("panel", "north", 1.95, 2.4, 20.8, 13.6, 27.2, uv=(0, 0, 16, 8))
    m.panel("lit", "north", 1.9, 8.7, 22.4, 12.2, 25.6, uv=(2, 2, 7, 6))
    return m


def hearth():
    m = Mesh()
    m.box([3, 3, 9], [19, 8, 29], "dark", 0.3)
    m.box([5, 8, 11], [17, 9, 27], "red", 0.1, skip=("down",))
    return m


def firebox():
    m = Mesh()
    m.box([4, 8, 10], [18, 24, 28], "engine", 0.4, skip=("down",))
    for y in (8, 17, 23):
        m.box([3.5, y, 9.5], [18.5, y + 1.4, 28.5], "steel", 0.2)
    return m


def burner(heavy):
    m = Mesh()
    m.box([5.5, 9.4, 9], [16.5, 16.4, 10.2], "dark", 0.25, skip=("south",))  # the door, and the fire behind it
    m.panel("lit", "north", 8.95, 7, 10.8, 15, 15, uv=(9, 9, 15, 15))
    for x in (8.6, 10.7, 12.8):
        m.box([x, 10.8, 8.6], [x + 0.6, 15, 9], "dark", 0)
    if heavy:  # a second burner, with coils
        for y in (18.8, 20.2, 21.6):
            m.box([3.2, y, 9.2], [18.8, y + 0.9, 28.8], "copper", 0.2)
        m.box([4.5, 4, 7.4], [17.5, 7, 9], "red", 0.3, skip=("south",))
    return m


def chimney():
    m = Mesh()
    m.box([4.5, 24.4, 10.5], [17.5, 28, 27.5], "steel", 0.4, skip=("down",))
    m.box([7, 28, 14], [15, 31, 24], "dark", 0.3, skip=("down",))
    r = 2.8
    m.lathe(1, (11, 19), [(31, r, "steel"), (52, r, "dark"), (52, r + 0.6, "dark"), (56, r + 0.6, "dark_edge"), (56.4, r + 0.3, "dark"), (56.4, r - 0.5, "rubber"), (53, r - 0.5, "rubber"), (53, 0, None)])
    m.lathe(1, (11, 19), [(40, r, "pale"), (40, r + 0.4, "pale"), (42, r + 0.4, "pale"), (42, r, None)])
    return m


def column(part):
    """The tall column in three pieces: foot, middle, head."""
    m = Mesh()
    if part == 0:
        m.lathe(1, COLUMN, [(2, 9, "dark"), (6, 9, "dark_edge"), (6.4, 8.6, "dark"), (6.4, 7.6, "pale"), (28, 7.6, "pale"), (28, 0, None)])
    elif part == 1:
        m.lathe(1, COLUMN, [(28, 0, "pale"), (28, 7.6, "pale"), (52, 7.6, "pale"), (52, 0, None)])
    else:
        m.lathe(1, COLUMN, [(52, 0, "pale"), (52, 7.6, "pale"), (70, 7.6, "pale"), (70, 6, "steel"), (73, 6, "steel"), (73, 3.6, "steel"), (75.4, 3.6, "steel"), (75.4, 0, None)])
        m.lathe(1, COLUMN, [(58, 7.6, "hazard"), (58, 7.8, "hazard"), (61, 7.8, "hazard"), (61, 7.6, None)])
    for y in ((16, 28), (40, 52), (64,))[part]:  # one ring for each floor inside
        m.lathe(1, COLUMN, [(y, 7.6, "steel"), (y, 8.3, "steel"), (y + 2, 8.3, "steel"), (y + 2, 7.6, None)])
    return m


def platform():
    """Around the column, and the ladder up to it."""
    m = Mesh()
    m.box([23, 43, 4], [45, 44, 25.5], "plate", 0, edge="dark_edge")
    for a in (23, 44.2):
        for b in (4, 24.7):
            m.box([a, 44, b], [a + 0.8, 51, b + 0.8], "engine", 0.1, skip=("down",))
        for y in (47, 50.4):
            m.box([a + 0.1, y, 4.8], [a + 0.7, y + 0.6, 24.7], "engine", 0, skip=("north", "south"))
    for y in (47, 50.4):
        m.box([23.8, y, 4.1], [30.5, y + 0.6, 4.7], "engine", 0, skip=("west",)).box([37.5, y, 4.1], [44.2, y + 0.6, 4.7], "engine", 0, skip=("east",))
    for a in (31, 36.2):
        m.box([a, 10, 6], [a + 0.8, 51, 6.8], "steel", 0.1)
    for y in range(12, 50, 3):
        m.box([31.8, y, 6.1], [36.2, y + 0.6, 6.7], "pale", 0, skip=("west", "east"))
    return m


def condenser_stand():
    m = Mesh()
    for a in (47.4, 60.6):
        for b in (1.4, 14.6):
            m.box([a, 3, b], [a + 2, 34, b + 2], "steel", 0.2, skip=("up", "down"))
            m.box([a - 0.3, 2, b - 0.3], [a + 2.3, 3.4, b + 2.3], "dark", 0.15, skip=("down",))
    for b in (1.8, 15):
        m.box([49.4, 21, b], [60.6, 22.4, b + 1.2], "steel", 0.15, skip=("west", "east"))
    return m


def condenser_drum():
    """In it the vapour gathers as fluid."""
    m = Mesh()
    m.box([48.5, 11.5, 4], [61.5, 19.5, 14], "steel", 0.4)
    m.box([47.7, 13, 5.5], [48.5, 18, 12.5], "steel", 0.2, skip=("east",)).box([61.5, 13, 5.5], [62.3, 18, 12.5], "steel", 0.2, skip=("west",))
    for a in (50.5, 58):
        m.box([a, 11.1, 3.6], [a + 1.6, 19.9, 14.4], "dark", 0.15)
        m.box([a, 2, 6], [a + 1.6, 11.1, 12], "dark", 0.15, skip=("up", "down"))
    return m


def condenser():
    m = Mesh()
    m.box([47, 34, 1], [63, 46, 17], "dark", 0.4)
    for side, at in (("north", 0.95), ("south", 17.05)):
        m.panel("grille", side, at, 48.5, 35.4, 61.5, 44.6)
    for side, at in (("west", 46.95), ("east", 63.05)):
        m.panel("grille", side, at, 35.4, 2.5, 44.6, 15.5)
    m.lathe(1, CONDENSER, [(46, 7.2, "steel"), (49.4, 7.2, "steel_edge"), (49.7, 6.9, "steel"), (49.7, 6.4, "dark"), (46.1, 6.4, "rubber"), (46.1, 0, None)])  # the ring around the fan
    return m


def condenser_fan():
    m = Mesh()
    fan = Mesh()
    fan.group = "far"
    for i in range(6):
        fan.blade(0, (0, 0), 1.4, 6, 3.6, 48, 26, 60 * i, "pale", 0, 1)
    fan.rod(0, -0.8, 1, (0, 0), 1.5, "dark")
    fan.group = "near"
    for i in range(6):
        fan.blade(0, (0, 0), 1.4, 6, 3.6, 48, 26, 60 * i, "pale", 0.28, 3)
    fan.rod(0, -0.8, 1, (0, 0), 1.5, "dark")
    m.join(fan.turned(2, 90, (0, 0, 0)).moved((CONDENSER[0], FAN, CONDENSER[1])))
    return m


def flare(tip):
    m = Mesh()
    x, z = FLARE
    if tip:
        m.lathe(1, FLARE, [(46, 1.4, "dark"), (68, 1.4, "dark"), (68, 2, "dark"), (74, 2, "dark_edge"), (74.4, 1.7, "dark"), (74.4, 1.1, "rubber"), (71, 1.1, "rubber"), (71, 0, None)])
        m.box([x + 1.4, 60, z - 0.4], [x + 2.2, 73, z + 0.4], "copper", 0.1)  # the small pipe that keeps it burning
    else:
        m.box([x - 3, 2, z - 3 + 1], [x + 3, 4, z + 1.6], "dark", 0.25, skip=("down",))
        m.lathe(1, FLARE, [(4, 1.4, "dark"), (46, 1.4, "dark"), (46, 0, None)])
    for y in ((46,) if tip else (24,)):
        m.lathe(1, FLARE, [(y, 1.4, "red"), (y, 1.8, "red"), (y + 6, 1.8, "red"), (y + 6, 1.4, None)])
    return m


def crude_line():
    """From the left end past the front into the furnace, from there hot into the column."""
    m = Mesh()
    m.join(connection(0, 56, 8, "copper"))
    m.pipe([(60, 8, 8), (57, 8, 8), (57, 8, 4.8), (23.2, 8, 4.8), (23.2, 8, 14), (18.5, 8, 14)], 1.4, "copper")
    m.pipe([(17.5, 20, 21), (29, 20, 21)], 1.6, "copper")
    m.box([21, 18, 19], [23, 22, 23], "dark", 0.2)
    for x in (30, 44):
        m.box([x - 0.7, 6, 2.8], [x + 0.7, 10, 6.8], "dark", 0.15).box([x - 0.5, 2, 4], [x + 0.5, 6, 5.6], "dark", 0, skip=("up", "down"))
    m.box([36.4, 9.4, 4.2], [37.6, 11.6, 5.4], "pale", 0.1, skip=("down",))  # a valve
    m.pipe([(37, 11.6, 3), (38.8, 11.6, 3), (38.8, 11.6, 6.6), (35.2, 11.6, 6.6), (35.2, 11.6, 3), (37, 11.6, 3)], 0.45, "red")
    m.box([35.6, 11.3, 4.5], [38.4, 11.9, 5.1], "red", 0, skip=("east", "west"))
    return m


def vapour_line():
    """Over the top into the condenser, and back from its drum."""
    m = Mesh()
    m.pipe([(34, 74, 14.8), (34, 78, 14.8), (61, 78, 14.8), (61, 45.5, 14.8)], 1.2, "pale")
    m.pipe([(55, 34.4, 9), (55, 19, 9)], 1.2, "pale")
    m.pipe([(49, 16, 11), (39, 16, 11)], 1.2, "pale")
    m.pipe([(53.5, 17, 13.6), (53.5, 17, 28), (43, 17, 28)], 0.8, "steel")  # what is too much goes to the flare
    return m


# Each product from its floor. No two connections are side by side: the pipes on them would join.

def flange(m, x, y, z):
    m.box([x - 2.1, y, z - 2.1], [x + 2.1, y + 1.4, z + 2.1], "dark", 0.15)


def diesel_line():
    m = Mesh()
    m.pipe([(29, 34, 21), (29, 34, 27.6), (24, 34, 27.6), (24, 8, 27.6)], 1.4, "steel")
    m.join(connection(90, 24, 24, "engine"))
    flange(m, 24, 20, 27.6)
    return m


def petrol_line():
    m = Mesh()
    m.pipe([(39, 56, 20), (39, 56, 23.6), (56, 56, 23.6), (56, 8, 23.6), (56, 8, 27.6)], 1.4, "steel")
    m.join(connection(90, 56, 24, "red"))
    flange(m, 56, 40, 23.6)
    flange(m, 56, 22, 23.6)
    return m


def bitumen_line():
    m = Mesh()
    m.pipe([(30, 13.6, 21), (30, 13.6, 30.4), (1.5, 13.6, 30.4), (1.5, 13.6, 24), (1.5, 11, 24)], 1.2, "dark")
    m.join(connection(180, 8, 24, "rubber"))
    return m


def plan():
    p = Plan("nextech_oil", "refinery")
    x, z = COLUMN
    fan = dict(p.model("condenser_fan", condenser_fan(), True), axis="y", pivot=[CONDENSER[0], FAN, CONDENSER[1]], turns=1.8)
    smoke = [{"particle": {"type": "minecraft:large_smoke"}, "at": [11, 57, 19], "speed": [0, 0.04, 0], "every": 6}]
    flame = [{"particle": {"type": "minecraft:flame"}, "at": [FLARE[0], 76, FLARE[1]], "speed": [0, 0.05, 0], "every": 2}]

    def both(a, b):
        return a[0], a[1] + b[1]
    p.piece("hearth", "Hearth", {"plate": 4, "bricks": 4}, hearth(), p.bolts("north", (5, 5.5, 9), (17, 5.5, 9)), sound=ANVIL)
    p.piece("firebox", "Firebox", {"plate": 6, "bricks": 6}, firebox(), p.weld("north", ((4.6, 23.6, 9.6), (17.4, 23.6, 9.6)), ((4.6, 17.6, 9.6), (17.4, 17.6, 9.6))), sound=ANVIL)
    p.step("burner", [p.part("Burner", {"copper": 2, "bars": 2}, [p.model("burner", burner(False))], stats={"crude_oil": 20, "power": 256}),
                      p.part("Heavy Burner", {"burner": 1, "copper": 2}, [p.model("heavy_burner", burner(True))], stats={"crude_oil": 40, "power": 512}, id="heavy")],
           p.bolts("north", (6.4, 10.4, 9), (15.6, 10.4, 9), (6.4, 15.6, 9), (15.6, 15.6, 9)), way=(0, 0, -12))
    p.piece("chimney", "Chimney", {"plate": 4, "pipe": 1}, chimney(), p.weld("north", ((5, 25.2, 10.4), (17, 25.2, 10.4))), effects=smoke)
    p.piece("column_foot", "Column, Lower Part", {"plate": 6, "bolts": 4}, column(0), both(p.bolts("north", (x - 3, 4, z - 9), (x + 3, 4, z - 9)), p.bolts("south", (x - 3, 4, z + 9), (x + 3, 4, z + 9))), sound=ANVIL)
    p.piece("column_middle", "Column, Middle Part", {"plate": 6, "bolts": 2}, column(1), p.weld("north", ((x - 3, 30.2, z - 8.4), (x + 3, 30.2, z - 8.4))), sound=ANVIL)
    p.piece("column_head", "Column, Upper Part", {"plate": 5, "bolts": 2}, column(2), p.weld("north", ((x - 3, 54.2, z - 8.4), (x + 3, 54.2, z - 8.4))), sound=ANVIL)
    p.piece("platform", "Platform and Ladder", {"plate": 4, "rod": 6}, platform(), p.bolts("north", (31.4, 14, 6), (36.6, 14, 6), (31.4, 34, 6), (36.6, 34, 6)), way=(0, 0, -14))
    p.piece("condenser_stand", "Condenser Stand", {"rod": 6, "bolts": 4}, condenser_stand(), p.bolts("north", (48.4, 5, 1.4), (61.6, 5, 1.4), (48.4, 21.6, 1.4), (61.6, 21.6, 1.4)))
    p.piece("condenser_drum", "Condenser Drum", {"plate": 4}, condenser_drum(), p.weld("north", ((51.3, 18, 3.5), (58.8, 18, 3.5)), ((51.3, 13, 3.5), (58.8, 13, 3.5))), way=(0, 0, -14))
    p.piece("condenser", "Condenser", {"copper": 6, "bars": 4}, condenser(), p.hammer("north", (49, 35, 1), (61, 35, 1), (49, 45, 1), (61, 45, 1)), sound=ANVIL)
    p.step("condenser_fan", p.part("Condenser Fan", {"plate": 2, "coil": 1, "wire": 2}, moving=[fan]), p.joints("north", ((51, 33, 1.2), (51, 41, 0.8)), ((59, 33, 1.2), (59, 41, 0.8)), kind="wires"))
    p.piece("flare_mast", "Flare Mast", {"pipe": 3, "plate": 1}, flare(False), p.bolts("south", (FLARE[0] - 2, 3, FLARE[1] + 1.6), (FLARE[0] + 2, 3, FLARE[1] + 1.6)))
    p.piece("flare_tip", "Flare Tip", {"pipe": 2, "steel": 1}, flare(True), p.weld("south", ((FLARE[0] - 1.6, 46, FLARE[1] + 1.9), (FLARE[0] + 1.6, 46, FLARE[1] + 1.9))), effects=flame)
    p.piece("crude_line", "Crude Oil Pipe", {"pipe": 4, "copper": 2}, crude_line(), p.joints("north", ((52, 8, 3.4), (57, 8, 3.4)), ((28, 8, 3.4), (23.2, 8, 3.4))), way=(0, 0, -12), sound=COPPER)
    p.piece("vapour_line", "Vapour Pipe", {"pipe": 6}, vapour_line(), p.joints("north", ((55, 28, 7.8), (55, 21, 7.8)), ((45, 16, 9.8), (41, 16, 9.8))))
    p.piece("diesel_line", "Diesel Pipe", {"pipe": 3, "copper": 1}, diesel_line(), p.joints("south", ((24, 16, 29), (24, 9, 30)), ((27, 34, 29), (24, 30, 29))), way=(0, 0, 12), sound=COPPER)
    p.piece("petrol_line", "Petrol Pipe", {"pipe": 4, "copper": 1}, petrol_line(), p.joints("south", ((56, 16, 25), (56, 9, 30))), way=(0, 0, 12), sound=COPPER)
    p.piece("bitumen_line", "Bitumen Pipe", {"pipe": 3, "plate": 1}, bitumen_line(), p.joints("west", ((0.4, 13.6, 29), (0.4, 9, 24))), way=(-12, 0, 0), sound=COPPER)
    p.step("controls", p.part("Controls", {"board": 2, "wire": 3, "glass": 1}, [p.model("controls", controls())]), p.wires("north", *[[(a, 12, 2.6), (a, 12, 1.4), (a, 20, 1.4)] for a in (4, 12)], texture="rubber"), way=(0, 0, -12), sound=TABLE)
    return p
