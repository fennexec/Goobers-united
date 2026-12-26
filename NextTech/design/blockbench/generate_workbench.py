#!/usr/bin/env python3
"""The workbench: its table, its upgrades, its build plan and what is made on it (docs/WORKBENCH.md).

Measured in the whole machine, as in the build plan: 32 x 32 x 16 pixels, facing north, x = 0 at the control block's end, which is on the right
for who stands before it. The table's top is at 14; the places where things are worked at are in WorkbenchBlockEntity.spot too.
"""
from generate_diesel import ASSETS, DATA, TEXTURES, shadowed, write
from kit_mesh import Mesh
from kit_plan import ANVIL, COPPER, ITEMS, Plan, TABLE

HEAD = "Written by design/blockbench/generate_workbench.py"
TEXTURES |= {"wood": "minecraft:block/spruce_planks", "dark_wood": "minecraft:block/dark_oak_planks"}
TOP = 14


# ---- the table ----

def legs():
    m = Mesh()
    for x in (0.8, 28.8):
        for z in (0.8, 12.8):
            m.box([x, 0, z], [x + 2.4, 12, z + 2.4], "steel", 0.3, skip=("up",))
            m.box([x - 0.4, 0, z - 0.4], [x + 2.8, 1, z + 2.8], "dark", 0.2, skip=("down",))
    for z in (1.4, 13.4):
        m.box([3.2, 9.6, z], [28.8, 11.4, z + 1.2], "steel", 0.2, skip=("west", "east"))
    for x in (1.4, 29.4):
        m.box([x, 9.6, 3.2], [x + 1.2, 11.4, 12.8], "steel", 0.2, skip=("north", "south"))
        m.box([x, 2, 3.2], [x + 1.2, 3.2, 12.8], "steel", 0.2, skip=("north", "south"))
    return m


def shelf():
    return Mesh().box([1.4, 2.6, 1.6], [30.6, 3.4, 14.4], "plate", 0.1, edge="dark_edge")


def top():
    m = Mesh().box([0, 12, 0.6], [32, TOP, 16], "wood", 0.2, edge="brass_edge")
    m.box([-0.0, 11.8, 0], [32, TOP + 0.1, 0.8], "steel", 0.2)
    for x in (4, 12, 20, 28):
        m.bolt(2, -1, 0, (x, 12.9), 0.45, 0.25, "pale")
    return m


def back():
    """A board with tools on it."""
    m = Mesh().box([1, TOP, 14.4], [31, 30, 15.4], "dark_wood", 0.1, edge="rubber_edge", skip=("down",))
    m.box([0.4, TOP, 14], [1.6, 30.6, 15.8], "steel", 0.2, skip=("down",)).box([30.4, TOP, 14], [31.6, 30.6, 15.8], "steel", 0.2, skip=("down",))
    m.box([0.4, 30, 14], [31.6, 31.2, 15.8], "steel", 0.2)
    # a wrench, a hammer, two drivers
    m.box([20.2, 18.4, 13.9], [21.2, 25.4, 14.4], "pale", 0.1, skip=("south",)).box([19.4, 25, 13.8], [20.3, 27.4, 14.4], "pale", 0.1, skip=("south",))
    m.box([21.1, 25, 13.8], [22, 27.4, 14.4], "pale", 0.1, skip=("south",)).box([19.4, 24.2, 13.8], [22, 25.2, 14.4], "pale", 0.1, skip=("south",))
    m.box([16.6, 18, 13.7], [17.6, 25, 14.4], "engine", 0.1, skip=("south",)).box([15, 24.8, 13.2], [19, 26.8, 14.4], "steel", 0.2, skip=("south",))
    for x, t in ((13.4, "red"), (11.6, "engine")):
        m.box([x - 0.5, 23.4, 13.5], [x + 0.5, 26.6, 14.4], t, 0.15, skip=("south",)).box([x - 0.2, 19.6, 13.9], [x + 0.2, 23.4, 14.3], "pale", 0)
    return m


def cabinet(x1, x2, colour, rows, columns):
    m = Mesh().box([x1, 3.4, 2.4], [x2, 11.8, 13.4], colour, 0.25)
    w, h = (x2 - x1 - 0.8) / columns, 7.6 / rows
    for i in range(columns):
        for j in range(rows):
            a, b = x1 + 0.4 + w * i + 0.2, 3.8 + h * j + 0.2
            m.box([a, b, 1.9], [a + w - 0.4, b + h - 0.4, 2.5], colour, 0.15, skip=("south",))
            m.box([a + w / 2 - 1.1, b + h / 2 - 0.5, 1.5], [a + w / 2 + 0.7, b + h / 2 + 0.1, 1.95], "pale", 0.1, skip=("south",))
    return m


def lamp():
    m = Mesh().box([10, 28.8, 6.4], [22, 30.2, 10], "dark", 0.25)
    m.panel("lit", "down", 28.78, 10.8, 7.1, 21.2, 9.3, uv=(10, 10, 14, 14))
    for x in (11.4, 20.6):
        m.box([x - 0.5, 29.2, 10], [x + 0.5, 30.1, 14.2], "steel", 0.1, skip=("north", "south"))
    return m


# ---- upgrades ----

def press():
    m = Mesh().box([1.8, TOP, 1.8], [10.2, TOP + 0.8, 13.4], "dark", 0.2, skip=("down",))
    m.box([3.6, TOP + 0.8, 3.2], [8.4, TOP + 1, 7.8], "pale", 0.05, skip=("down",))
    m.box([2.6, TOP + 0.8, 10.4], [9.4, 28.4, 13.6], "engine", 0.35, skip=("down",))
    m.box([2.4, 23.4, 2.6], [9.6, 28.8, 10.6], "engine", 0.35)
    m.box([3.4, 28.8, 3.6], [8.6, 29.6, 9.4], "steel", 0.2, skip=("down",))
    m.box([4.2, 22.8, 3.8], [7.8, 23.4, 7.4], "steel", 0.1, skip=("up",))
    m.panel("hazard", "north", 2.58, 3.2, 23.9, 8.8, 25.1, uv=(0, 0, 14, 3))
    for x in (3.4, 8.6):
        m.bolt(2, -1, 2.6, (x, 27.4), 0.45, 0.3, "pale")
    return m


def ram():
    """Rests with its foot at 18.4 and goes 2.5 up and down."""
    return Mesh().box([5, 19.4, 4.6], [7, 26.6, 6.6], "pale", 0.1).box([3.9, 18.2, 3.5], [8.1, 19.6, 7.7], "steel", 0.25)


def winder():
    m = Mesh().box([22.6, TOP, 2], [31, TOP + 0.7, 13], "dark", 0.2, skip=("down",))
    for x in (22.8, 29.8):
        m.box([x, TOP + 0.7, 3.8], [x + 1, 20.4, 6.2], "red", 0.2, skip=("down",))
    m.box([22.8, TOP + 0.7, 9.4], [23.6, 20.8, 11.4], "red", 0.2, skip=("down",)).box([30, TOP + 0.7, 9.4], [30.8, 20.8, 11.4], "red", 0.2, skip=("down",))
    m.lathe(0, (18.6, 10.4), [(24, 0, "dark"), (24, 3.2, "dark"), (24.8, 3.2, "dark"), (24.8, 2.6, "windings"), (28.8, 2.6, "windings"), (28.8, 3.2, "dark"), (29.6, 3.2, "dark"), (29.6, 0, None)])
    return m


def spindle():
    m = Mesh().rod(0, 22.2, 31.4, (19, 5), 0.45, "pale", 0.1)
    for x in (24, 29.2):
        m.lathe(0, (19, 5), [(x, 0, "brass"), (x, 1.5, "brass"), (x + 0.6, 1.5, "brass"), (x + 0.6, 0, None)])
    return m.box([31.2, 18.6, 4.6], [31.8, 21.6, 5.4], "steel", 0.1).box([31, 21, 4.5], [32, 22, 5.5], "engine", 0.1)


def soldering():
    m = Mesh().box([11.6, TOP, 2.2], [20.4, TOP + 0.25, 9.2], "rubber", 0, skip=("down",))
    m.box([13.6, TOP, 10.4], [18.4, TOP + 2.4, 13.4], "steel", 0.25, skip=("down",))
    m.panel("lit", "north", 10.38, 14.2, TOP + 0.8, 15.2, TOP + 1.6, uv=(10, 10, 14, 14))
    m.box([16.4, TOP + 0.7, 10], [17.6, TOP + 1.8, 10.4], "red", 0.1, skip=("south",))
    m.box([15.6, TOP + 2.4, 11.4], [16.4, 20, 12.2], "pale", 0.1, skip=("down",))
    m.lathe(0, (TOP + 1.3, 11.4), [(11.2, 0, "dark"), (11.2, 1.2, "pale"), (12.8, 1.2, "dark"), (12.8, 0, None)])  # a reel of solder
    return m


def iron():
    """Swings about its post at x 16, z 11.8; its tip is over the mat."""
    m = Mesh().box([15.4, 19.6, 11.2], [16.6, 21, 12.4], "steel", 0.15).box([15.6, 20, 6], [16.4, 20.7, 11.2], "steel", 0.1, skip=("south",))
    m.box([15.4, 17.6, 5], [16.6, 21.2, 6.2], "red", 0.2).box([15.75, 15.7, 5.35], [16.25, 17.6, 5.85], "copper", 0.05, skip=("up",))
    return m


def motor():
    m = Mesh().box([2.4, 3.4, 4], [10, 4.4, 12.6], "dark", 0.2, skip=("down",))
    m.lathe(0, (7.6, 8.2), [(4, 0, "dark"), (4, 3.2, "dark"), (4.8, 3.2, "dark"), (4.8, 2.9, "windings"), (8.4, 2.9, "windings"), (8.4, 3.2, "dark"), (9.6, 3.2, "dark"), (9.6, 0, None)])
    return m.box([5, 10.6, 6.6], [8.4, 11.9, 9.8], "steel", 0.2).rod(0, 3.4, 4, (7.6, 8.2), 0.8, "pale", 0.1)


def flywheel():
    m = Mesh().lathe(0, (7.6, 8.2), [(2.6, 0, "pale"), (2.6, 2.6, "pale"), (3.5, 2.6, "pale"), (3.5, 0, None)])
    return m.box([2.4, 9.2, 7.8], [2.7, 9.9, 8.6], "red", 0)


def plan():
    p = Plan("nextech", "workbench")
    p.piece("shelf", "Shelf", {"plate": 2}, shelf(), p.hammer("up", (6, 3.4, 5), (26, 3.4, 5)), way=(0, 0, -12), sound=ANVIL)
    p.piece("top", "Worktop", {"#minecraft:planks": 4, "plate": 1, "bolts": 2}, top(), p.bolts("up", (2, TOP, 3), (30, TOP, 3), (2, TOP, 13), (30, TOP, 13)))
    p.piece("cabinet", "Cabinet", {"minecraft:chest": 1, "plate": 1}, cabinet(21.6, 28.6, "engine", 2, 1), p.hammer("north", (25.1, 5.6, 1.9), (25.1, 9.4, 1.9)), way=(0, 0, -12), sound=TABLE)
    p.piece("back", "Tool Board", {"#minecraft:planks": 3, "rod": 2, "bolts": 1}, back(), p.bolts("north", (3, 28.6, 14.4), (29, 28.6, 14.4)), sound=TABLE)
    p.piece("lamp", "Work Lamp", {"minecraft:glowstone_dust": 1, "wire": 2}, lamp(), p.wires("north", [(16, 30.6, 14), (16, 30.6, 11), (16, 29.6, 11), (16, 29.6, 10)]), sound=COPPER)

    def upgrade(id, name, needs, mesh, work, moving=(), stats=None, way=(0, 12, 0), sound=ANVIL):
        p.step(id, p.part(name, needs, [p.model(id, mesh)], moving, stats=stats), work, way, sound)
        p.steps[-1]["optional"] = True

    def moves(name, mesh, axis, pivot, **how):
        return [{**p.model(name, mesh, alone=True), "axis": axis, "pivot": list(pivot), **how}]
    upgrade("press", "Press", {"piston": 2, "minecraft:iron_block": 1, "plate": 3, "bolts": 2}, press(), p.bolts("up", (2.8, TOP + 0.8, 9), (9.2, TOP + 0.8, 9), (4, 29.6, 5), (8, 29.6, 5)),
            moves("press_ram", ram(), "y", (6, 0, 5.6), turns=1, slide=[0, -2.5, 0]))
    upgrade("winder", "Coil Winder", {"rod": 3, "copper": 2, "plate": 2, "bolts": 1}, winder(), p.bolts("up", (23.8, TOP + 0.7, 8), (29.8, TOP + 0.7, 8)), moves("winder_spindle", spindle(), "x", (0, 19, 5), turns=1))
    upgrade("soldering", "Soldering Station", {"minecraft:redstone": 4, "wire": 4, "rod": 1, "plate": 1}, soldering(),
            p.wires("north", [(14.4, TOP + 0.6, 13), (14.4, TOP + 0.6, 10.2)], [(18.8, TOP + 0.6, 13), (18.8, TOP + 0.6, 10.2)]), moves("soldering_iron", iron(), "y", (16, 0, 11.8), turns=1, swing=16), sound=COPPER)
    upgrade("motor", "Motor", {"coil": 2, "minecraft:redstone": 4, "plate": 2, "bolts": 1}, motor(), p.bolts("north", (3.4, 3.9, 4), (9, 3.9, 4)), moves("motor_wheel", flywheel(), "x", (0, 7.6, 8.2), turns=1.5),
            stats={"power": 40}, way=(0, 0, -12))
    upgrade("drawers", "Parts Drawers", {"minecraft:chest": 1, "plate": 2, "bolts": 1}, cabinet(11.2, 20.4, "red", 3, 3), p.bolts("north", (11.7, 11.5, 2.4), (19.9, 11.5, 2.4)), way=(0, 0, -12), sound=TABLE)
    return p


# ---- what is made on it ----

ITEMS |= {"ingot": "minecraft:iron_ingot", "nugget": "minecraft:iron_nugget", "copper_ingot": "minecraft:copper_ingot", "gold": "minecraft:gold_ingot", "redstone": "minecraft:redstone",
          "diamond": "minecraft:diamond", "cable": "nextech:reinforced_cable"}


def recipes():
    def make(result, count, needs, work, station="", required=False, batch=8):
        write(DATA / f"recipe/workbench/{result}.json", {"type": "nextech:workbench", "needs": [{"item": ITEMS.get(k, k), "count": n} for k, n in needs.items()],
              "result": {"id": f"nextech:{result}", "count": count}, **({"station": station} if station else {}), **({"required": True} if required else {}), "work": work, "batch": batch})
    make("iron_plate", 1, {"ingot": 1}, 20, "press")
    make("copper_plate", 1, {"copper_ingot": 1}, 20, "press")
    make("iron_rod", 2, {"ingot": 1}, 20, "press")
    make("bolts", 8, {"rod": 1, "nugget": 1}, 25, "press")
    make("copper_wire", 4, {"copper": 1}, 25, "winder")
    make("wire_coil", 1, {"rod": 1, "wire": 8}, 40, "winder")
    make("engine_piston", 2, {"plate": 3, "rod": 1}, 45, "press", batch=4)
    make("rubber_hose", 4, {"minecraft:dried_kelp": 6, "#c:slime_balls": 2, "nugget": 1}, 40, batch=4)
    make("machine_frame", 4, {"ingot": 3, "nugget": 4}, 45, batch=2)
    make("machine_panel", 4, {"ingot": 2, "nugget": 2}, 30, "press")
    make("vented_panel", 2, {"nextech:machine_panel": 2, "bars": 2}, 30, "press")
    make("circuit_board", 2, {"wire": 2, "redstone": 1, "minecraft:gold_nugget": 2, "copper": 1}, 60, "soldering", True, 4)
    make("solar_cell", 8, {"glass": 3, "minecraft:lapis_lazuli": 2, "redstone": 1}, 60, "soldering", True, 4)
    make("turbocharger", 1, {"gold": 4, "pipe": 2, "diamond": 2, "piston": 1}, 120, "press", True, 1)
    make("heavy_coil", 1, {"cable": 4, "diamond": 2, "coil": 3}, 120, "winder", True, 1)


def main():
    p, base = plan(), legs()
    shapes = {"workbench_frame": base, **p.shapes}
    for name, mesh in shapes.items():
        if "_line_" not in name:
            mesh = shadowed(mesh, [] if name in p.alone or mesh is base else [base])
        mesh.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, HEAD)
    write(DATA / "nextech/build_plan/workbench.json", {
        "text": "Makes the parts of machines, and whatever goes into them, in one go.", "frame": [{"model": "nextech:machine_part/workbench_frame"}], "steps": p.steps,
        "notes": [{"text": "Use it with an empty hand, choose what to make, and hold the use key on it to work. What a part needs is made, too."},
                  {"text": "Its upgrades are in its screen: click one to mount it. Some parts need one."},
                  {"text": "With a Motor it works by itself. Hoppers fill its slots and take out what is finished."}]})
    write(ASSETS / "blockstates/workbench.json", {"variants": {"": {"fabric:type": "nextech:machine_kit", "particle": "nextech:block/kit_steel"}}})
    recipes()
    print("faces:", ", ".join(f"{n} {len(m.faces)}" for n, m in shapes.items()))


if __name__ == "__main__":
    main()
