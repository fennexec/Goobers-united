#!/usr/bin/env python3
"""Generates the solar panel's textures, block models, block state and Blockbench sources.

Dark cells under glass in a slim metal frame on low feet. Panels side by side become one surface:
the frame is four models of their own, each shown only where no panel lies beside it (the block
state's north/east/south/west), and the cells tile across blocks. In daylight a glint runs over the glass.

On stairs (the block state's slope) the panel lies at 45 degrees on the noses of the steps: from half a
block below its own place to half a block above it, so the panels of a roof meet in one plane. The models
rise to the north and the block state turns them.

    python3 design/blockbench/generate_solar_panel.py
"""
import json
import math

from nextech_style import ASSETS, G0, G1, G2, box, canvas, parts, rect, solid, write_device

FRAMES = 32
CELL = (15, 24, 50, 255)
CELL_HI = (22, 36, 74, 255)
WIRE = (62, 76, 108, 255)
GAP = (7, 9, 16, 255)


def cells():
    """Two by two cells with cut corners; half a gap at each edge, so the pattern goes on next door."""
    img = canvas(CELL)
    for ox in (0, 8):
        for oy in (0, 8):
            for x in range(8):
                for y in range(8):
                    c = CELL_HI if x + y < 6 else CELL
                    if x in (2, 5):
                        c = WIRE
                    if x == 7 or y == 7 or (x, y) in ((0, 0), (6, 0), (0, 6), (6, 6)):
                        c = GAP
                    img.putpixel((ox + x, oy + y), c)
    return img


def lit():
    """A soft diagonal glint that crosses the glass, then rests; it tiles over neighbouring panels."""
    base = cells()
    out = canvas(CELL).resize((16, 16 * FRAMES))
    for f in range(FRAMES):
        for x in range(16):
            for y in range(16):
                r, g, b, a = base.getpixel((x, y))
                r, g, b = r + 6, g + 12, b + 24     # brighter in the sun
                strength = 0
                if f < 16:
                    d = (x + y - f) % 16
                    d = min(d, 16 - d)
                    fade = min(f, 15 - f) / 7.5
                    strength = max(0, 1 - d / 2.5) * min(1, fade) * 0.55
                out.putpixel((x, y + 16 * f), tuple(round(v + (t - v) * strength) for v, t in ((r, 150), (g, 205), (b, 255))) + (255,))
    return out


def under():
    img = canvas(G1)
    rect(img, 0, 11, 16, 13, G2)
    return img


IMAGES = {"solar_panel_top": cells(), "solar_panel_top_active": lit(), "solar_panel_base": under(), "device_parts": parts()}


def panel(top):
    side = {d: "base" for d in ("north", "south", "east", "west", "down")}
    out = [box("glass", [0, 3, 0], [16, 4.5, 16], {**side, "up": top}), solid("junction", [5, 0, 5], [11, 3, 11], "g2")]
    for x in (2, 12):
        for z in (2, 12):
            out.append(solid(f"foot_{x}_{z}", [x, 0, z], [x + 2, 3, z + 2], "k2"))
    return out


EDGES = {"north": ([0, 2.5, 0], [16, 5, 1]), "south": ([0, 2.5, 15], [16, 5, 16]),
         "west": ([0, 2.5, 0], [1, 5, 16]), "east": ([15, 2.5, 0], [16, 5, 16])}


def edges(*sides):
    return [solid("frame_" + s, *EDGES[s], "k3") for s in sides]


# the slanted panel, drawn flat about the middle nose and then tipped up at its north end
REACH = round(8 * math.sqrt(2), 3)
Z1, Z2 = 8 - REACH, 8 + REACH
TIP = {"angle": 45, "axis": "x", "origin": [8, 0, 8]}


def slanted(top):
    # no side faces: a frame or the next panel always covers them, and tipped faces in one plane would flicker
    out = [box("glass", [0, 2, Z1], [16, 3.5, Z2], {}, parts={"down": ("base", [0, 0, 16, 16]), "up": (top, [0, 0, 16, 16])}, rotation=TIP),
           solid("batten_middle", [0, 0, 6.5], [16, 2, 9.5], "k2", rotation=TIP),
           solid("batten_top", [0, 0, Z1], [16, 2, Z1 + 1.5], "k2", rotation=TIP),
           solid("batten_foot", [0, 0, Z2 - 1.5], [16, 2, Z2], "k2", rotation=TIP)]
    return out


SLANTED_EDGES = {"north": ([0, 2, Z1], [16, 4, Z1 + 1]), "south": ([0, 2, Z2 - 1], [16, 4, Z2]),
                 "west": ([0, 2, Z1], [1, 4, Z2]), "east": ([15, 2, Z1], [16, 4, Z2])}
SIDES = ("north", "east", "south", "west")

PARTS = {"device_parts": "device_parts", "base": "solar_panel_base"}
MODELS = {
    "solar_panel": dict(elements=panel("top"), textures={**PARTS, "top": "solar_panel_top"}, particle="solar_panel_top", ao=False),
    "solar_panel_active": dict(elements=panel("top"), textures={**PARTS, "top": "solar_panel_top_active"}, particle="solar_panel_top", ao=False),
    "solar_panel_whole": dict(elements=panel("top") + edges(*EDGES), textures={**PARTS, "top": "solar_panel_top_active"},
                              particle="solar_panel_top", ao=False),
    **{"solar_panel_edge_" + s: dict(elements=edges(s), textures={"device_parts": "device_parts"}, particle="solar_panel_top", ao=False)
       for s in EDGES},
    "solar_panel_slope": dict(elements=slanted("top"), textures={**PARTS, "top": "solar_panel_top"}, particle="solar_panel_top", ao=False),
    "solar_panel_slope_active": dict(elements=slanted("top"), textures={**PARTS, "top": "solar_panel_top_active"}, particle="solar_panel_top",
                                     ao=False),
    **{"solar_panel_slope_edge_" + s: dict(elements=[solid("frame_" + s, *SLANTED_EDGES[s], "k3", rotation=TIP)],
                                           textures={"device_parts": "device_parts"}, particle="solar_panel_top", ao=False) for s in SIDES},
}


def main():
    write_device(IMAGES, MODELS)
    (ASSETS / "textures/block/solar_panel_top_active.png.mcmeta").write_text(
        json.dumps({"animation": {"frametime": 3, "interpolate": True}}, indent=2) + "\n")
    when = [{"when": {"slope": "flat", "active": a}, "apply": {"model": "nextech:block/" + m}}
             for a, m in (("false", "solar_panel"), ("true", "solar_panel_active"))]
    when += [{"when": {"slope": "flat", s: "false"}, "apply": {"model": "nextech:block/solar_panel_edge_" + s}} for s in EDGES]
    for i, rise in enumerate(SIDES):
        turn = {"y": 90 * i} if i else {}
        when += [{"when": {"slope": rise, "active": a}, "apply": {"model": "nextech:block/" + m, **turn}}
                 for a, m in (("false", "solar_panel_slope"), ("true", "solar_panel_slope_active"))]
        when += [{"when": {"slope": rise, SIDES[(k + i) % 4]: "false"},
                  "apply": {"model": "nextech:block/solar_panel_slope_edge_" + s, **turn}} for k, s in enumerate(SIDES)]
    (ASSETS / "blockstates/solar_panel.json").write_text(json.dumps({"multipart": when}, indent=2) + "\n")
    (ASSETS / "items/solar_panel.json").write_text(
        json.dumps({"model": {"type": "minecraft:model", "model": "nextech:block/solar_panel_whole"}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
