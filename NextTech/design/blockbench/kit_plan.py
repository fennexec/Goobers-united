"""Helpers to write build plans (docs/MACHINE_KIT.md §3): pieces made of materials, with the spots where players work on them.

A Plan collects the shapes of its pieces, too: hoses, wires and seams that appear when the work at a spot is done are shapes of their own.
"""
from kit_mesh import Mesh

ITEMS = {"plate": "#c:plates/iron", "copper": "#c:plates/copper", "rod": "#c:rods/iron", "bolts": "nextech:bolts", "wire": "nextech:copper_wire", "coil": "nextech:wire_coil",
         "piston": "nextech:engine_piston", "hose": "nextech:rubber_hose", "board": "nextech:circuit_board", "cell": "nextech:solar_cell", "pipe": "nextech:metal_pipe",
         "glass": "minecraft:glass_pane", "bricks": "minecraft:bricks", "bars": "minecraft:iron_bars", "turbo": "nextech:turbocharger", "heavy_coil": "nextech:heavy_coil",
         "tank": "nextech:tank", "chain": "minecraft:iron_chain", "steel": "minecraft:flint_and_steel", "burner": "nextech_oil:heavy_burner", "hopper": "minecraft:hopper",
         "block": "minecraft:iron_block"}
ANVIL, METAL, TABLE, COPPER = "block.anvil.land", "block.metal.place", "block.smithing_table.use", "block.copper.place"


def rounded(place):
    return [round(float(v), 3) for v in place]


class Plan:
    def __init__(self, mod, name):
        self.mod, self.name, self.steps, self.shapes, self.alone = mod, name, [], {}, set()

    def model(self, name, mesh=None, alone=False):
        """A model of the plan; its mesh is written with the others. alone: what moves is not in the shadow of the rest."""
        full = f"{self.name}_{name}"
        if mesh is not None:
            self.shapes[full] = mesh
            if alone:
                self.alone.add(full)
        return {"model": f"{self.mod}:machine_part/{full}"}

    # ---- the work ----

    def bolts(self, side, *places):
        return "bolts", [{"at": rounded(p), "side": side} for p in places]

    def hammer(self, side, *places):
        return "hammer", [{"at": rounded(p), "side": side} for p in places]

    def hoses(self, side, r, texture, *lines, kind="pipes"):
        """Each line: the places of a hose from where it comes to its socket."""
        out = []
        for line in lines:
            name = f"line_{len([n for n in self.shapes if '_line_' in n]) + 1}"
            out.append({"at": rounded(line[-1]), "side": side, "from": rounded(line[0]), "model": self.model(name, Mesh().pipe(line, r, texture) or None)["model"]})
        return kind, out

    def wires(self, side, *lines, texture="copper"):
        return self.hoses(side, 0.35, texture, *lines, kind="wires")

    def joints(self, side, *lines, kind="pipes"):
        """As hoses, but the piece itself has the pipe: nothing is added."""
        return kind, [{"at": rounded(b), "side": side, "from": rounded(a)} for a, b in lines]

    def weld(self, side, *seams):
        out = []
        for a, b in seams:
            name = f"seam_{len([n for n in self.shapes if '_seam_' in n]) + 1}"
            low, high = [min(p, q) - 0.25 for p, q in zip(a, b)], [max(p, q) + 0.25 for p, q in zip(a, b)]
            out.append({"at": rounded(b), "side": side, "from": rounded(a), "model": self.model(name, Mesh().box(low, high, "pale", 0) or None)["model"]})
        return "weld", out

    # ---- steps ----

    def part(self, name, needs, still=None, moving=(), effects=(), stats=None, id=None):
        out = {"name": name, "needs": [{"item": ITEMS.get(k, k), "count": n} for k, n in needs.items()]}
        if id:
            out["id"] = id
        for key, value in (("models", still), ("moving", list(moving)), ("effects", list(effects)), ("stats", stats)):
            if value:
                out[key] = value
        return out

    def step(self, id, parts, work, way=(0, 12, 0), sound=METAL):
        """parts: one, or several versions, the simplest first."""
        kind, spots = work
        self.steps.append({"id": id, "parts": parts if isinstance(parts, list) else [parts], "from": list(way), "sound": "minecraft:" + sound, "fasten": kind, **({"spots": spots} if spots else {})})

    def piece(self, id, name, needs, mesh, work, way=(0, 12, 0), sound=METAL, **more):
        """A step with one version that stands still."""
        self.step(id, self.part(name, needs, [self.model(id, mesh)], **more), work, way, sound)

    def totals(self):
        out = {}
        for step in self.steps:
            for need in step["parts"][0]["needs"]:
                out[need["item"]] = out.get(need["item"], 0) + need["count"]
        return out
