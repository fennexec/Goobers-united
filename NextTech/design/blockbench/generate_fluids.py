#!/usr/bin/env python3
"""Pipes, tank, pump, melter, mixer and bottler, the picture of stored fluids, and the buckets (docs/FLUID_SYSTEM.md).

Glass pipe and tank are frames with windows; what is in them is drawn by PipeRenderer and TankRenderer. The three machines are
one case: a chamber open to the front, teal ports where things go in (left, right, top), amber ports where they come out (back,
bottom). What happens in the chamber is drawn by FluidMachineRenderer.

    python3 design/blockbench/generate_fluids.py
"""
import json
import math

import generate_generator as gen
from generate_machines import FRAME, posts
from nextech_style import (AMBER, ASSETS, G0, G1, G2, K1, K2, K3, K3B, K4, TEAL,
                           box, canvas, led_at, parts, px, rect, solid, write_device)

CLEAR = (0, 0, 0, 0)
GLARE = (214, 232, 240, 255)
FLUID_FRAMES = 16


# ---- pipe ----

def pipe():
    """Seen from any side: a ring in the middle (the core) and two rails to each edge (the arms), ending in a collar."""
    img = canvas(CLEAR)
    for a in range(16):
        for b, c in ((5, K4), (10, K2)):
            img.putpixel((a, b), c)
            img.putpixel((b, a), c)
    for a in range(5, 11):
        for b, c in ((5, K4), (10, K2)):
            img.putpixel((a, b), c)
            img.putpixel((b, a), c)
    for a in range(5, 11):  # collars
        for e in (0, 15):
            img.putpixel((a, e), K3)
            img.putpixel((e, a), K3)
    px(img, [(5, 5), (10, 5), (5, 10), (10, 10)], K1)
    px(img, [(7, 3), (3, 7), (12, 7), (7, 12)], GLARE)
    return img


def metal_pipe():
    """The same picture, closed: a tube with a light line and a collar at each end."""
    img = canvas(K3)
    for a in range(16):
        for b, c in ((5, K4), (6, K3B), (7, K4), (8, K3), (9, K2), (10, K1)):
            img.putpixel((a, b), c)
    for a in list(range(5)) + list(range(11, 16)):
        for b, c in ((5, K4), (6, K3B), (7, K4), (8, K3), (9, K2), (10, K1)):
            img.putpixel((b, a), c)
    rect(img, 5, 5, 11, 11, K2)
    rect(img, 6, 6, 10, 10, K3)
    px(img, [(6, 6), (7, 6), (8, 6), (6, 7)], K4)
    px(img, [(5, 5), (10, 5), (5, 10), (10, 10)], K1)
    for a in range(5, 11):
        for e in (0, 15):
            img.putpixel((a, e), K2)
            img.putpixel((e, a), K2)
    return img


def pipe_core():
    return [box("core", [5, 5, 5], [11, 11, 11], {d: "pipe" for d in ("north", "south", "east", "west", "up", "down")})]


def pipe_arm():
    return [box("arm", [5, 5, 0], [11, 11, 5], {d: "pipe" for d in ("east", "west", "up", "down")})]


def pipe_item():
    sides = {d: "pipe" for d in ("north", "south", "east", "west", "up", "down")}
    return [box("core", [5, 5, 5], [11, 11, 11], sides), box("west", [0, 5, 5], [5, 11, 11], sides), box("east", [11, 5, 5], [16, 11, 11], sides)]


# ---- tank ----

def tank_side():
    img = canvas(CLEAR)
    for i in range(16):
        px(img, [(i, 0), (0, i)], K4)
        px(img, [(i, 15), (15, i)], K2)
    px(img, [(0, 0), (15, 0), (0, 15), (15, 15)], K1)
    for v in (4, 8, 12):  # quarters
        rect(img, 1, v, 4 if v == 8 else 3, v + 1, K3)
    px(img, [(12, 2), (13, 2), (13, 3), (11, 3), (12, 13)], GLARE)
    return img


def tank_top():
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 0, 1, 16, K4)
    rect(img, 0, 15, 16, 16, K2)
    rect(img, 15, 0, 16, 16, K2)
    rect(img, 4, 4, 12, 12, K1)
    rect(img, 5, 5, 11, 11, K2)
    rect(img, 6, 6, 10, 10, G1)
    px(img, [(2, 2), (13, 2), (2, 13), (13, 13)], K1)
    return img


def tank():
    sides = {d: "side" for d in ("north", "south", "east", "west")}
    return [box("tank", [0, 0, 0], [16, 16, 16], {**sides, "up": "top", "down": "top"})]


# ---- pump: takes in below, necks where something is joined ----

def pump_side():
    img = canvas(K3)
    rect(img, 4, 3, 12, 4, K4)
    rect(img, 4, 4, 12, 13, G2)
    rect(img, 4, 13, 12, 14, K2)
    for u in range(5, 11):
        for v in range(6, 11):
            img.putpixel((u, v), G0)
    for u in range(5, 11):  # a wave behind a window
        img.putpixel((u, 8 + (0, -1, -1, 0, 1, 1)[u - 5]), TEAL)
    return img


def grate():
    img = canvas(K2)
    rect(img, 4, 4, 12, 12, G0)
    for u in range(5, 12, 2):
        rect(img, u, 4, u + 1, 12, K3)
    return img


def pump(active):
    out = [
        box("foot", [3, 0, 3], [13, 2, 13], {**FRAME, "up": "frame", "down": "grate"}),
        box("body", [4, 2, 4], [12, 12, 12], {**{d: "pump" for d in ("north", "south", "east", "west")}, "up": "frame"}),
        solid("cap", [5, 12, 5], [11, 13, 11], "k3"),
    ]
    if active:
        out += [led_at("led_" + d, "ok", d, p, 10, 12, 11, 13) for d, p in (("north", 4), ("south", 12), ("west", 4), ("east", 12))]
    return out


def pump_neck():
    """To the north; the other sides are this one turned."""
    walls = {d: "pipe" for d in ("east", "west", "up", "down", "north")}
    return [box("neck", [5, 5, 0], [11, 11, 4], walls)]


def pump_neck_up():
    return [box("neck", [5, 13, 5], [11, 16, 11], {d: "pipe" for d in ("north", "south", "east", "west", "up")})]


# ---- melter, mixer, bottler ----

def port(img, ring):
    rect(img, 3, 3, 13, 13, K1)
    rect(img, 4, 4, 12, 12, ring)
    rect(img, 5, 5, 11, 11, G0)
    px(img, [(4, 4), (11, 4), (4, 11), (11, 11)], K1)
    return img


def case_side(ring):
    img = gen.body()
    return port(img, ring)


def case_top():
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 0, 1, 16, K4)
    rect(img, 0, 15, 16, 16, K2)
    rect(img, 15, 0, 16, 16, K2)
    rect(img, 3, 3, 13, 13, TEAL)
    rect(img, 4, 4, 12, 12, G0)
    return img


def case_bottom():
    return port(canvas(K2), AMBER)


def case_inside():
    img = canvas(G1)
    for y in range(1, 16, 4):
        rect(img, 0, y, 16, y + 1, G2)
    return img


def glass():
    """A pane over the whole face, only its shine."""
    img = canvas(CLEAR)
    px(img, [(11, 3), (12, 3), (12, 4), (10, 3), (12, 5), (3, 12), (3, 11)], GLARE)
    return img


def case(active):
    """The chamber: x and y from 2 to 14, z from 1 to 14, open to the north."""
    out = [
        box("foot", [0, 0, 0], [16, 2, 16], {**FRAME, "up": "inside", "down": "bottom"}),
        box("west", [0, 2, 2], [2, 14, 14], {"west": "in", "east": "inside"}),
        box("east", [14, 2, 2], [16, 14, 14], {"east": "in", "west": "inside"}),
        box("back", [2, 2, 14], [14, 14, 16], {"south": "out", "north": "inside"}),
    ] + posts()
    for name, f, t in (("lid_n", [0, 14, 0], [16, 16, 4]), ("lid_s", [0, 14, 12], [16, 16, 16]), ("lid_w", [0, 14, 4], [4, 16, 12]), ("lid_e", [12, 14, 4], [16, 16, 12])):
        out.append(box(name, f, t, {**FRAME, "up": "top", "down": "inside"}))
    if active:
        out.append(led_at("led", "ok", "north", 0, 12, 14.5, 13, 15.5))
    return out


def pane(name, frm, to, sides):
    return box(name, frm, to, {d: "glass" for d in sides})


def mixer(active):
    return case(active) + [pane("front", [2, 2, 0.8], [14, 14, 0.8], ("north",)),
                           solid("bearing", [6, 2, 6], [10, 2.5, 10], "k3")]


def mixer_paddle():
    """Turns about the block's middle."""
    return [solid("shaft", [7.3, 2.5, 7.3], [8.7, 14.5, 8.7], "k4"),
            solid("low", [3, 3.2, 7.6], [13, 5.4, 8.4], "k3"),
            solid("high", [7.6, 7.5, 3], [8.4, 9.7, 13], "k3")]


def melter(active):
    out = case(active)
    out += [solid(f"coil_{i}", [3.5, 2, z], [12.5, 2.9, z + 1.2], "k2") for i, z in enumerate((3.4, 6, 8.6, 11.2))]
    if active:
        out += [led_at(f"glow_{i}", "amber" if i % 2 else "amber_hi", "up", 2.9, 3.6, z + 0.1, 12.4, z + 1.1) for i, z in enumerate((3.4, 6, 8.6, 11.2))]
        out += [led_at(f"glow_front_{i}", "amber", "north", z, 3.6, 13.2, 12.4, 13.9) for i, z in enumerate((3.4,))]
    # a glass pot in a metal rim
    out += [solid("pot_floor", [4, 4, 4], [12, 4.6, 12], "k3"), solid("leg_w", [4, 2, 7.5], [4.6, 4, 8.5], "k2"), solid("leg_e", [11.4, 2, 7.5], [12, 4, 8.5], "k2"),
            solid("rim_n", [4, 9, 4], [12, 9.7, 4.7], "k4"), solid("rim_s", [4, 9, 11.3], [12, 9.7, 12], "k4"),
            solid("rim_w", [4, 9, 4.7], [4.7, 9.7, 11.3], "k4"), solid("rim_e", [11.3, 9, 4.7], [12, 9.7, 11.3], "k4")]
    out += [solid(f"bar_{x}_{z}", [x, 4.6, z], [x + 0.6, 9, z + 0.6], "k3") for x in (4, 11.4) for z in (4, 11.4)]
    return out


def bottler(active):
    out = case(active)
    # above, a reservoir held by a metal band, and its nozzle
    out += [solid("band_n", [3, 10, 2.4], [13, 10.6, 3], "k4"), solid("band_floor", [3, 10, 3], [13, 10.6, 13], "k3"),
            solid("post_w", [3, 10.6, 2.4], [3.6, 14, 3], "k3"), solid("post_e", [12.4, 10.6, 2.4], [13, 14, 3], "k3"),
            solid("neck", [6.6, 9.2, 6.6], [9.4, 10, 9.4], "k3"), solid("nozzle", [7.2, 8.4, 7.2], [8.8, 9.2, 8.8], "k4")]
    # below, the tray
    out += [solid("tray", [3, 2.4, 3], [13, 2.9, 13], "k2"), solid("tray_n", [3, 2.9, 3], [13, 3.6, 3.6], "k4"), solid("tray_s", [3, 2.9, 12.4], [13, 3.6, 13], "k4"),
            solid("tray_w", [3, 2.9, 3.6], [3.6, 3.6, 12.4], "k4"), solid("tray_e", [12.4, 2.9, 3.6], [13, 3.6, 12.4], "k4"),
            solid("tray_foot", [6, 2, 6], [10, 2.4, 10], "g3")]
    return out


# ---- the picture of a stored fluid: grey, coloured by the game ----

def stored_fluid():
    out = canvas(CLEAR).resize((16, 16 * FLUID_FRAMES))
    for f in range(FLUID_FRAMES):
        t = 2 * math.pi * f / FLUID_FRAMES
        for y in range(16):
            for x in range(16):
                u, v = 2 * math.pi * x / 16, 2 * math.pi * y / 16
                wave = math.sin(u + 1.6 * math.sin(v + t)) + math.sin(v - u + 1.3 * math.cos(u - t))
                shade = round(206 + 22 * wave / 2)
                out.putpixel((x, y + 16 * f), (shade, shade, shade, 240))
    return out


# ---- buckets ----

# the fluid in vanilla's bucket: where water and lava are in theirs, running over the edge a little; grey, coloured per bucket
BUCKET_FLUID = ["................", "................", ".....dddddd.....", "...dmhhllhlmd...", "...mlhlhhlhlm...", "....dmlhmhhm....", ".....ddmdlm.....", ".........m.m....",
                "...........d....", ".........d......"]


def bucket_fluid():
    img = canvas(CLEAR)
    shades = {"d": 150, "m": 192, "l": 222, "h": 255}
    for y, row in enumerate(BUCKET_FLUID):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), (shades[c],) * 3 + (255,))
    return img


def main():
    images = {"generator_frame": gen.frame_side(), "device_parts": parts(),
              "glass_pipe": pipe(), "metal_pipe": metal_pipe(), "tank_side": tank_side(), "tank_top": tank_top(), "pump_side": pump_side(), "pump_grate": grate(),
              "stored_fluid": stored_fluid(), "fluid_case_in": case_side(TEAL), "fluid_case_out": case_side(AMBER), "fluid_case_top": case_top(),
              "fluid_case_bottom": case_bottom(), "fluid_case_inside": case_inside(), "fluid_case_glass": glass()}
    models = {"tank": dict(elements=tank(), textures={"side": "tank_side", "top": "tank_top"}, particle="tank_top", ao=False)}
    for kind in ("glass_pipe", "metal_pipe"):
        for part, elements in (("core", pipe_core()), ("arm", pipe_arm()), ("item", pipe_item())):
            models[f"{kind}_{part}"] = dict(elements=elements, textures={"pipe": kind}, particle="metal_pipe", ao=False)
    p = {"frame": "generator_frame", "pump": "pump_side", "grate": "pump_grate", "device_parts": "device_parts"}
    models["pump"] = dict(elements=pump(False), textures=p, particle="generator_frame", ao=False)
    models["pump_on"] = dict(elements=pump(True), textures={**p, "indicators": "indicators"}, particle="generator_frame", ao=False)
    models["pump_neck"] = dict(elements=pump_neck(), textures={"pipe": "metal_pipe"}, particle="metal_pipe", ao=False)
    models["pump_neck_up"] = dict(elements=pump_neck_up(), textures={"pipe": "metal_pipe"}, particle="metal_pipe", ao=False)
    walls = {"frame": "generator_frame", "in": "fluid_case_in", "out": "fluid_case_out", "top": "fluid_case_top", "bottom": "fluid_case_bottom",
             "inside": "fluid_case_inside", "device_parts": "device_parts"}
    for name, build, more in (("melter", melter, {}), ("mixer", mixer, {"glass": "fluid_case_glass"}), ("bottler", bottler, {})):
        models[name] = dict(elements=build(False), textures={**walls, **more}, particle="generator_frame", ao=False)
        models[name + "_on"] = dict(elements=build(True), textures={**walls, **more, "indicators": "indicators"}, particle="generator_frame", ao=False)
    models["mixer_paddle"] = dict(elements=mixer_paddle(), textures={"device_parts": "device_parts"}, particle="device_parts", ao=False)
    write_device(images, models)
    (ASSETS / "textures/block/stored_fluid.png.mcmeta").write_text(json.dumps({"animation": {"frametime": 3, "interpolate": True}}, indent=2) + "\n")

    def state(name, content):
        (ASSETS / f"blockstates/{name}.json").write_text(json.dumps(content, indent=2) + "\n")

    def item(name, model):
        (ASSETS / f"items/{name}.json").write_text(json.dumps({"model": {"type": "minecraft:model", "model": model}}, indent=2) + "\n")
    turns = {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270}, "up": {"x": 270}, "down": {"x": 90}}
    for kind in ("glass_pipe", "metal_pipe"):
        state(kind, {"multipart": [{"apply": {"model": f"nextech:block/{kind}_core"}}] + [
            {"when": {d: "true"}, "apply": {"model": f"nextech:block/{kind}_arm", **t}} for d, t in turns.items()]})
        item(kind, f"nextech:block/{kind}_item")
    state("tank", {"variants": {"": {"model": "nextech:block/tank"}}})
    state("pump", {"multipart": [{"when": {"active": a}, "apply": {"model": "nextech:block/pump" + m}} for a, m in (("false", ""), ("true", "_on"))] + [
        {"when": {d: "true"}, "apply": {"model": "nextech:block/pump_neck_up"} if d == "up" else {"model": "nextech:block/pump_neck", **t}} for d, t in turns.items() if d != "down"]})
    for name in ("melter", "mixer", "bottler"):
        state(name, {"variants": {f"active={a},facing={d}": {"model": f"nextech:block/{name}{m}", **({"y": y} if y else {})}
                                  for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)) for a, m in (("false", ""), ("true", "_on"))}})
        item(name, f"nextech:block/{name}_on")
    item("tank", "nextech:block/tank")
    item("pump", "nextech:block/pump_on")
    # one bucket model for every stored fluid: vanilla's own bucket, and the fluid over it in its colour
    bucket_fluid().save(ASSETS / "textures/item/bucket_fluid.png")
    (ASSETS / "models/item/fluid_bucket.json").write_text(json.dumps({"parent": "minecraft:item/generated",
                                                                      "textures": {"layer0": "minecraft:item/bucket", "layer1": "nextech:item/bucket_fluid"}}, indent=2) + "\n")
    for name, colour in (("liquid_slime", 0x74C05C), ("magma_cream", 0xC98A26)):  # as in FluidContent
        (ASSETS / f"items/{name}_bucket.json").write_text(json.dumps({"model": {"type": "minecraft:model", "model": "nextech:item/fluid_bucket", "tints": [
            {"type": "minecraft:constant", "value": 0xFFFFFF}, {"type": "minecraft:constant", "value": colour}]}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
