#!/usr/bin/env python3
"""The older blocks as things that are built piece by piece in one machine frame (docs/MACHINE_KIT.md §6): melter, mixer, bottler, crusher,
electric furnace, solar panel, battery, generator. Their pieces are cut out of the models the finished blocks have, so that nothing jumps when
the last piece holds. Run the generators of those models first.
"""
import json


from generate_diesel import ASSETS, DATA, TEXTURES, write
from kit_mesh import Mesh, SIDES
from kit_plan import ANVIL, COPPER, Plan, TABLE

HEAD = "Written by design/blockbench/generate_sites.py"
# from outside: which corner is top left, top right, bottom right, bottom left (0 the low end of an axis, 1 the high one; x, y, z)
CORNERS = {"north": ((1, 1, 0), (0, 1, 0), (0, 0, 0), (1, 0, 0)), "south": ((0, 1, 1), (1, 1, 1), (1, 0, 1), (0, 0, 1)), "west": ((0, 1, 0), (0, 1, 1), (0, 0, 1), (0, 0, 0)),
           "east": ((1, 1, 1), (1, 1, 0), (1, 0, 0), (1, 0, 1)), "up": ((0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)), "down": ((0, 0, 1), (1, 0, 1), (1, 0, 0), (0, 0, 0))}


def cut(model, *names):
    """Some elements of a block model, by the beginning of their names."""
    data = json.loads((ASSETS / f"models/block/{model}.json").read_text())
    m = Mesh()
    found = [e for e in data["elements"] if any(e["name"].startswith(n) for n in names)]
    assert all(any(e["name"].startswith(n) for e in found) for n in names), f"{model} has not all of {names}"
    for e in found:
        one, low, high = Mesh(), e["from"], e["to"]
        for side, face in e["faces"].items():
            texture = face["texture"]
            while texture.startswith("#"):
                texture = data["textures"][texture[1:]]
            texture = "minecraft:block/glass" if texture.endswith("_glass") else texture  # these models are not see-through
            TEXTURES[texture] = texture
            u1, v1, u2, v2 = face.get("uv", (0, 0, 16, 16))
            uvs = [(u1, v1), (u2, v1), (u2, v2), (u1, v2)]
            turn = face.get("rotation", 0) // 90
            uvs = uvs[-turn:] + uvs[:-turn] if turn else uvs
            way = [0, 0, 0]
            way[SIDES[side][0]] = SIDES[side][1]
            one.flat(texture, [[(low, high)[c[i]][i] for i in range(3)] for c in CORNERS[side]], uvs, way)
        r = e.get("rotation")
        m.join(one.turned("xyz".index(r["axis"]), r["angle"], r["origin"]) if r else one)
    return m


def case(p, name, frame=("foot", "post_0", "post_1")):
    return {"frame": [p.model("frame", cut(name, *frame))]}


def walls(p, name, way=(0, 0, 10)):
    p.piece("walls", "Case Walls", {"plate": 1, "bolts": 1}, cut(name, "west", "east", "back"), ("bolts", p.bolts("west", (0, 4, 8), (0, 12, 8))[1] + p.bolts("east", (16, 4, 8), (16, 12, 8))[1]), way=way)


def lid(p, name, *elements):
    p.piece("lid", "Lid", {"plate": 1, "bolts": 2}, cut(name, *elements), p.bolts("up", (2, 16, 2), (14, 16, 2), (2, 16, 14), (14, 16, 14)))


def wiring(p, needs):
    """Last of all: the board under the front edge, with its wires."""
    m = Mesh().box([4, 0.4, -0.5], [12, 1.7, 0], "dark", 0.1, skip=("south",))
    m.panel("lit", "north", -0.52, 5, 0.7, 6, 1.4, uv=(10, 10, 14, 14))
    p.piece("controls", "Controls", {"board": 1, "wire": 2, **needs}, m, p.wires("north", [(7.4, 1, -0.6), (7.4, 1, -1.2), (2, 1, -1.2)], [(11, 1, -0.6), (11, 1, -1.2), (14, 1, -1.2)]), way=(0, 0, -10), sound=TABLE)


def melter():
    p = Plan("nextech", "melter_site")
    p.piece("coils", "Heating Coils", {"coil": 1}, cut("melter", "coil"), p.hammer("up", (5, 2.9, 4), (11, 2.9, 11.8)), way=(0, 0, -10), sound=COPPER)
    p.piece("pot", "Melting Pot", {"plate": 1, "bars": 1}, cut("melter", "pot_floor", "leg", "rim", "bar"), p.weld("up", ((4.4, 9.7, 4.35), (11.6, 9.7, 4.35)), ((4.4, 9.7, 11.65), (11.6, 9.7, 11.65))), way=(0, 0, -12))
    walls(p, "melter")
    lid(p, "melter", "lid")
    wiring(p, {"minecraft:redstone": 2})
    return p, "Turns items into fluids, with power.", case(p, "melter"), [
        {"text": "Put items in from above or by hand, lead a cable to it, and let a pipe take the fluid out."}]


def mixer():
    p = Plan("nextech", "mixer_site")
    p.piece("bearing", "Bearing", {"rod": 1}, cut("mixer", "bearing"), p.hammer("up", (8, 2.5, 8)))
    p.piece("paddle", "Paddle", {"plate": 1, "rod": 1}, cut("mixer_paddle", ""), p.weld("north", ((3.4, 4.3, 7.5), (12.6, 4.3, 7.5))))
    walls(p, "mixer")
    p.piece("front", "Window", {"glass": 2, "bolts": 1}, cut("mixer", "front"), p.bolts("north", (3, 3, 0.8), (13, 3, 0.8), (3, 13, 0.8), (13, 13, 0.8)), way=(0, 0, -10))
    lid(p, "mixer", "lid")
    wiring(p, {"minecraft:redstone": 2, "coil": 1})
    return p, "Stirs two fluids into another one, with power.", case(p, "mixer"), [{"text": "The two fluids go in at different sides, the new one comes out at the bottom or the back."}]


def bottler():
    p = Plan("nextech", "bottler_site")
    p.piece("tray", "Tray", {"plate": 1}, cut("bottler", "tray"), p.bolts("up", (4, 2.9, 4.4), (12, 2.9, 4.4)), way=(0, 0, -10))
    p.piece("tank", "Tank Floor and Nozzle", {"copper": 1, "pipe": 1}, cut("bottler", "band_floor", "neck", "nozzle"), p.weld("north", ((3.6, 10.3, 2.8), (12.4, 10.3, 2.8))), sound=COPPER)
    p.piece("band", "Front Band", {"glass": 1, "rod": 1}, cut("bottler", "band_n", "post_w", "post_e"), p.bolts("north", (3.6, 10.3, 2.4), (12.4, 10.3, 2.4)), way=(0, 0, -10))
    walls(p, "bottler")
    lid(p, "bottler", "lid")
    wiring(p, {"minecraft:redstone": 2, "hopper": 1})
    return p, "Makes items out of fluids, with power.", case(p, "bottler"), [{"text": "A pipe brings the fluid, a hopper takes the items away."}]


def crusher():
    p = Plan("nextech", "crusher_site")
    p.piece("motor", "Motor Block", {"coil": 1, "plate": 1}, cut("crusher", "motor", "socket"), p.bolts("north", (3, 4, 7), (13, 4, 7), (3, 12, 7), (13, 12, 7)), sound=ANVIL)
    p.piece("cheeks", "Side Walls", {"plate": 1, "bolts": 1}, cut("crusher", "cheek", "tray"), p.bolts("up", (3.6, 3, 1.8), (12.4, 3, 1.8)), way=(0, 0, -10))
    p.piece("lower", "Lower Roller", {"rod": 1, "plate": 1}, cut("crusher_whole", "lower"), p.hammer("north", (4, 5.7, 2), (12, 5.7, 2)), way=(0, 0, -12), sound=ANVIL)
    p.piece("upper", "Upper Roller", {"rod": 1, "plate": 1}, cut("crusher_whole", "upper"), p.hammer("north", (4, 10.3, 2), (12, 10.3, 2)), way=(0, 0, -12), sound=ANVIL)
    p.piece("lid", "Hopper Lid", {"plate": 1, "bolts": 2}, cut("crusher", "lid", "hole", "brow"), p.bolts("up", (2, 16, 2), (14, 16, 2), (2, 16, 14), (14, 16, 14)))
    wiring(p, {"minecraft:redstone": 2})
    return p, "Crushes ores into more dust, with power.", case(p, "crusher"), [{"text": "Items go in from above, dust comes out below."}]


def electric_furnace():
    p = Plan("nextech", "electric_furnace_site")
    p.piece("oven", "Oven", {"minecraft:cobblestone": 4}, cut("electric_furnace", "oven", "socket"), p.weld("north", ((2.4, 13.4, 0.9), (13.6, 13.4, 0.9)), ((2.4, 2.4, 0.9), (13.6, 2.4, 0.9))), sound=ANVIL)
    p.piece("coils", "Heating Coils", {"coil": 1}, cut("electric_furnace_on", "coils"), p.wires("north", [(4, 5, 0.9), (4, 5, 0.3), (4, 2.6, 0.3)], [(12, 5, 0.9), (12, 5, 0.3), (12, 2.6, 0.3)]), way=(0, 0, -10), sound=COPPER)
    p.piece("door", "Door", {"glass": 1, "bolts": 1}, cut("electric_furnace", "rim"), p.bolts("north", (2.5, 12.5, 0.4), (13.5, 12.5, 0.4), (2.5, 2.5, 0.4), (13.5, 2.5, 0.4)), way=(0, 0, -10))
    lid(p, "electric_furnace", "lid")
    wiring(p, {"minecraft:redstone": 1})
    return p, "Smelts like a furnace, with power instead of coal.", case(p, "electric_furnace"), [{"text": "Items go in from above, what is done comes out below."}]


def solar_panel():
    p = Plan("nextech", "solar_panel_site")
    frame = case(p, "solar_panel", ("foot",))
    p.piece("stand", "Stand", {"rod": 1, "bolts": 1}, Mesh().box([2, 2, 2.4], [14, 3, 3.6], "steel", 0.1).box([2, 2, 12.4], [14, 3, 13.6], "steel", 0.1), p.bolts("up", (3, 3, 3), (13, 3, 3), (3, 3, 13), (13, 3, 13)))
    p.piece("junction", "Junction Box", {"copper": 1, "wire": 1}, cut("solar_panel", "junction"), p.wires("up", [(6, 3.1, 8), (6, 3.5, 8), (3, 3.5, 8)], [(10, 3.1, 8), (10, 3.5, 8), (13, 3.5, 8)]), sound=TABLE)
    m = Mesh()
    for x in (1.2, 8.2):
        for z in (1.2, 8.2):
            m.box([x, 3, z], [x + 6.6, 3.6, z + 6.6], "pale", 0, faces={"up": "cell"}, edge="pale_edge")
    p.piece("cells", "Solar Cells", {"cell": 4}, m, p.wires("up", *[[(7, 3.7, z), (7, 4, z), (9, 4, z)] for z in (3, 13)], *[[(x, 3.7, 7), (x, 4, 7), (x, 4, 9)] for x in (3, 13)]), sound=COPPER)
    p.piece("glass", "Glass and Frame", {"glass": 1, "bolts": 2}, cut("solar_panel_whole", "glass", "frame"), p.bolts("up", (1, 5, 1), (15, 5, 1), (1, 5, 15), (15, 5, 15)), sound="block.glass.place")
    return p, "Makes power from sunlight.", frame, [{"text": "It needs the open sky above it. Panels beside each other look like one."}]


def battery():
    p = Plan("nextech", "battery_site")
    frame = case(p, "battery_item", ("beam_x_0", "beam_z_0", "beam_z_0", "bottom"))
    for x in (0, 14):
        for z in (0, 14):
            p.shapes["battery_site_frame"].box([x, 0, z], [x + 2, 2, z + 2], "dark", 0)
    m = Mesh()
    for x in (2.6, 6.3, 10):
        for z in (2.6, 8.3):
            m.box([x, 1, z], [x + 3.4, 11, z + 5.1], "engine", 0.2).box([x + 1, 11, z + 1.8], [x + 2.4, 11.8, z + 3.2], "copper", 0.1)
    p.piece("cells", "Battery Cells", {"copper": 2, "minecraft:redstone": 5}, m, p.hammer("up", (4.3, 11.8, 5), (8, 11.8, 5), (11.7, 11.8, 5)), sound=COPPER)
    p.piece("bus", "Bus Bars", {"copper": 1, "wire": 1}, Mesh().box([3, 11.8, 4.4], [13, 12.4, 5.8], "copper", 0.1).box([3, 11.8, 10.1], [13, 12.4, 11.5], "copper", 0.1),
            p.wires("up", [(4, 12.4, 5.8), (4, 13, 5.8), (4, 13, 10.4)], [(12, 12.4, 5.8), (12, 13, 5.8), (12, 13, 10.4)]), sound=COPPER)
    p.piece("posts", "Case", {"rod": 2, "bolts": 2}, cut("battery_item", "post", "beam_x_14", "beam_z_14"), p.bolts("up", (1, 16, 1), (15, 16, 1), (1, 16, 15), (15, 16, 15)))
    p.piece("lid", "Lid and Terminals", {"plate": 1}, cut("battery_item", "lid", "terminal", "inlay"), p.weld("up", ((3, 15.1, 2.6), (13, 15.1, 2.6)), ((3, 15.1, 13.4), (13, 15.1, 13.4))))
    return p, "Stores power.", frame, [{"text": "Batteries beside each other become one large one."}]


def generator():
    p = Plan("nextech", "generator_site")
    p.piece("engine", "Firebox and Boiler", {"plate": 1, "minecraft:cobblestone": 4}, cut("generator", "engine"), p.weld("north", ((2.4, 13.4, 0.9), (13.6, 13.4, 0.9)), ((2.4, 2.4, 0.9), (13.6, 2.4, 0.9))), sound=ANVIL)
    p.piece("door", "Fire Door", {"bars": 1}, cut("generator", "rim"), p.bolts("north", (5.5, 12.5, 0.3), (13.5, 12.5, 0.3), (5.5, 3.5, 0.3), (13.5, 3.5, 0.3)), way=(0, 0, -10))
    p.piece("coil", "Dynamo", {"coil": 1}, Mesh().box([2.2, 5, 0.2], [4.4, 11, 1], "windings", 0.1, edge="dark_edge"), p.hammer("north", (3.3, 6.4, 0.2), (3.3, 9.6, 0.2)), way=(0, 0, -10), sound=COPPER)
    p.piece("socket", "Socket", {"wire": 2}, cut("generator", "socket"), p.wires("south", [(4, 8, 15), (4, 8, 16.4), (4, 4, 16.4), (6, 4, 16.4)], [(12, 8, 15), (12, 8, 16.4), (12, 4, 16.4), (10, 4, 16.4)]), way=(0, 0, 10), sound=TABLE)
    lid(p, "generator", "lid")
    return p, "Burns coal and other fuel into power.", case(p, "generator"), [{"text": "Up to four of them side by side become one large generator."}]


def main():
    for make in (melter, mixer, bottler, crusher, electric_furnace, solar_panel, battery, generator):
        plan, text, frame, notes = make()
        for name, mesh in plan.shapes.items():
            mesh.write(ASSETS / f"models/machine_part/{name}.obj", TEXTURES, HEAD)
        write(DATA / f"nextech/build_plan/{plan.name}.json", {"text": text, **frame, "steps": plan.steps, "notes": notes})
        write(ASSETS / f"blockstates/{plan.name}.json", {"variants": {"": {"fabric:type": "nextech:machine_kit", "particle": "nextech:block/kit_steel"}}})
        print(plan.name, "takes:", plan.totals())


if __name__ == "__main__":
    main()
