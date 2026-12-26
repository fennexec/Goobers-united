#!/usr/bin/env python3
"""The building ideas of the build menu (docs/MACHINE_KIT.md §3): blocks step by step, their front to the north.

BuildIdeaGameTests places every one of them like a player and checks that the states written here are what comes out.
"""
import json

from nextech_style import ROOT

OUT = ROOT / "nextech-mod/src/main/resources/data/nextech/nextech/build_idea"


def state(name, **properties):
    out = {"Name": name if ":" in name else "nextech:" + name}
    if properties:
        out["Properties"] = {k: v if isinstance(v, str) else str(v).lower() for k, v in properties.items()}
    return out


def placed(what, *at):
    return {"state": what, "at": [list(p) for p in at]}


def step(title, text, *blocks):
    return {"title": title, **({"text": text} if text else {}), "blocks": list(blocks)}


def note(text, cell=None):
    return {"text": text, **({"cell": list(cell)} if cell else {})}


def quad_generator():
    parts = {(1, 0, 0): "bottom_left", (0, 0, 0): "bottom_right", (1, 1, 0): "top_left", (0, 1, 0): "top_right"}

    def two(y):
        return [placed(state("generator", facing="north", part=parts[x, y, 0]), (x, y, 0)) for x in (1, 0)]
    return {
        "title": "Quad Generator", "text": "Four Generators become one: up to 800 FE/t from coal and other furnace fuel.",
        "steps": [step("Place two Generators side by side", "Both face the same way. Two alone are a Twin Generator already.", *two(0)),
                  step("Place two more on top", "", *two(1))],
        "notes": [note("Fill in fuel, open the screen and press Pull while the needle is in the green, five times."),
                  note("Use Reinforced Cable: Copper Cable carries only 256 FE/t.")]}


def magma_cream():
    return {
        "title": "Magma Cream Tower", "text": "Slime balls and lava go in, Magma Cream comes out. Each machine gives to the one below, without pipes.",
        "steps": [step("Place a Bottler and a Barrel behind it", "The Bottler gives out at its back.", placed(state("bottler", facing="north"), (1, 0, 0)), placed(state("minecraft:barrel", facing="south"), (1, 0, 1))),
                  step("Place a Mixer on the Bottler", "", placed(state("mixer", facing="north"), (1, 1, 0))),
                  step("Place a Melter on the Mixer", "", placed(state("melter", facing="north"), (1, 2, 0))),
                  step("Place a Hopper on the Melter", "The slime balls go in here.", placed(state("minecraft:hopper", facing="down"), (1, 3, 0))),
                  step("Place three Generators on one side", "One beside each machine: a machine takes power from a Generator it touches, without a cable.", placed(state("generator", facing="north"), (0, 0, 0), (0, 1, 0), (0, 2, 0))),
                  step("Place a Tank beside the Mixer, on any block", "It feeds the Mixer by itself.", placed(state("minecraft:stone_bricks"), (2, 0, 0)), placed(state("tank"), (2, 1, 0)))],
        "notes": [note("Fill the Tank with lava, from buckets or with a pump.", (2, 1, 0)), note("Put coal into the Generators and slime balls into the Hopper.", (1, 3, 0)),
                  note("The Magma Cream lands in the Barrel.", (1, 0, 1))]}


def solar_roof():
    wide = range(3)

    def panels(slope, y, z):  # the lower and the upper row of a slope join
        return [placed(state("solar_panel", slope=slope, east=x < 2, west=x > 0, south=z in (0, 2), north=z in (1, 3)), (x, y, z)) for x in wide]

    def stairs(facing, y, z):
        return placed(state("minecraft:stone_brick_stairs", facing=facing), *[(x, y, z) for x in wide])
    return {
        "title": "Solar Roof", "text": "Solar Panels on stairs lie slanted. They give as much as flat ones and look like a roof.",
        "steps": [step("Build a roof of stairs", "Any stairs will do.", stairs("south", 0, 0), placed(state("minecraft:stone_bricks"), *[(x, 0, z) for z in (1, 2) for x in wide]), stairs("north", 0, 3),
                       stairs("south", 1, 1), stairs("north", 1, 2)),
                  step("Place Solar Panels on the stairs", "They turn with the stairs by themselves.", *panels("south", 1, 0), *panels("south", 2, 1), *panels("north", 2, 2), *panels("north", 1, 3))],
        "notes": [note("Lead a cable to the panels. The Cable Tool hides it in the stairs."), note("A Battery keeps power for the night.")]}


def main():
    for name, idea in {"quad_generator": quad_generator(), "magma_cream_tower": magma_cream(), "solar_roof": solar_roof()}.items():
        OUT.mkdir(parents=True, exist_ok=True)
        (OUT / f"{name}.json").write_text(json.dumps(idea, indent=2) + "\n")


if __name__ == "__main__":
    main()
