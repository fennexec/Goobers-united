#!/usr/bin/env python3
"""Generates the generator's textures, block models, block state and Blockbench sources.

A dark engine block in a bright metal frame, as the battery. Front (north): a firebox window in a
metal door, with a moving flame while it burns, beside a four-segment amber fuel gauge. Back: the
fan and the power socket; sides: cooling fins; top: the exhaust grille. The gauge's segments are
models of their own, shown by the block state's `fuel` (0-4).

The twin (2 x 1 blocks) and quad (2 x 2) generators are drawn whole, in coordinates of the whole
machine, and cut into one model and one set of 16 x 16 textures per block (the block state's `part`).

    python3 design/blockbench/generate_generator.py
"""
import json
import math

from nextech_style import (AMBER, ASSETS, G0, G1, G2, G3, G4, HAZARD, K1, K2, K3, K4, LED_OFF, OK, SCREEN, SCREEN_GLARE, canvas, glow, part_uv,
                           box, led_at, parts, px, rect, solid, vents, write_device)

FRAMES = 12
FIRE = (3, 4, 10, 12)       # the window, front view (u right, v down)
GAUGE = (11, 14)            # the gauge's columns
SEGMENTS = [(10, 12), (8, 10), (6, 8), (4, 6)]  # rows of fuel 1..4, bottom to top


def frame_side():
    """The metal frame, seen from any side: lit from above, dark at the foot."""
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 1, 16, 2, K2)
    rect(img, 0, 14, 16, 15, K2)
    rect(img, 0, 15, 16, 16, K1)
    for y in range(2, 14):
        px(img, [(1, y), (14, y)], K2)
    px(img, [(0, 1), (15, 1), (0, 14), (15, 14)], G1)  # bolts
    return img


def body():
    img = canvas(G2)
    rect(img, 1, 2, 15, 3, G1)
    return img


def front():
    img = body()
    u1, v1, u2, v2 = FIRE
    rect(img, u1, v1, u2, v2, SCREEN)
    px(img, [(u1 + 1, v1 + 2), (u1 + 2, v1 + 1), (u1 + 1, v1 + 3), (u1 + 2, v1 + 2), (u1 + 3, v1 + 1)], SCREEN_GLARE)
    for u in range(u1 + 1, u2 - 1, 2):
        px(img, [(u, v2 - 1)], G3)  # the grate
    rect(img, GAUGE[0], 4, GAUGE[1], 12, G0)
    for a, b in SEGMENTS:
        rect(img, GAUGE[0], a, GAUGE[1], b - 1, LED_OFF)
    return img


def side():
    img = body()
    rect(img, 3, 4, 13, 13, G1)
    for u in range(3, 13, 2):   # cooling fins
        rect(img, u, 4, u + 1, 13, G3)
        px(img, [(u, 4)], K2)
    return img


def back():
    img = body()
    for y in range(4, 13):      # fan
        for x in range(3, 13):
            r = math.hypot(x - 7.5, y - 8)
            if r < 4.6:
                blade = int((math.atan2(y - 8, x - 7.5) + r * 0.35) / (math.pi / 3)) % 2
                img.putpixel((x, y), K2 if 3.7 < r else (G0 if blade else G3))
    rect(img, 7, 7, 9, 9, K3)
    return img


def top():
    img = canvas(K3)
    rect(img, 0, 0, 16, 1, K4)
    rect(img, 0, 0, 1, 16, K4)
    rect(img, 0, 15, 16, 16, K2)
    rect(img, 15, 0, 16, 16, K2)
    rect(img, 2, 2, 14, 14, G2)
    rect(img, 3, 3, 13, 8, G0)
    vents(img, 3, 3, 13, 8, 2, G3)
    for x, y in ((8, 9), (7, 10), (8, 10), (7, 11), (8, 11), (9, 11), (8, 12), (7, 13)):  # lightning mark
        img.putpixel((x, y), HAZARD)
    return img


def bottom():
    img = canvas(K1)
    rect(img, 2, 2, 14, 14, G1)
    return img


def fire():
    """The flame, one picture per frame below the other; every tongue loops within FRAMES."""
    out = canvas(SCREEN).resize((16, 16 * FRAMES))
    u1, v1, u2, v2 = FIRE
    ramp = [(120, 30, 8, 255), (200, 70, 12, 255), AMBER, (255, 214, 96, 255), (255, 246, 200, 255)]
    for f in range(FRAMES):
        t = 2 * math.pi * f / FRAMES
        for u in range(u1, u2):
            i = u - u1
            h = 4.6 - abs(i - 3) * 0.75 + 1.3 * math.sin(t + i * 1.9) + 0.8 * math.sin(2 * t + i * 2.7)
            for v in range(v1, v2):
                up = v2 - 1 - v
                heat = (h - up) / 1.3
                c = SCREEN if heat < -0.7 else (44, 18, 12, 255) if heat < 0 else ramp[min(4, int(heat))]
                out.putpixel((u, v + 16 * f), c)
    return out


IMAGES = {"generator_frame": frame_side(), "generator_front": front(), "generator_side": side(), "generator_back": back(),
          "generator_top": top(), "generator_bottom": bottom(), "generator_fire": fire(), "device_parts": parts()}

FRAME = {d: "frame" for d in ("north", "south", "east", "west")}


def shell():
    out = [
        box("foot", [0, 0, 0], [16, 2, 16], {**FRAME, "up": "frame", "down": "bottom"}),
        box("engine", [1, 2, 1], [15, 14, 15], {"north": "front", "south": "back", "east": "side", "west": "side"}),
        box("lid", [0, 14, 0], [16, 16, 16], {**FRAME, "up": "top", "down": "frame"}),
    ]
    for x in (0, 14):
        for z in (0, 14):
            out.append(box(f"post_{x}_{z}", [x, 2, z], [x + 2, 14, z + 2], FRAME))
    u1, v1, u2, v2 = FIRE       # the door's rim stands proud of the engine
    for name, a, b, c, d in (("rim_top", u1 - 1, v1 - 1, u2 + 1, v1), ("rim_bottom", u1 - 1, v2, u2 + 1, v2 + 1),
                             ("rim_left", u1 - 1, v1, u1, v2), ("rim_right", u2, v1, u2 + 1, v2)):
        out.append(metal(name, [16 - c, 16 - d, 0.3], [16 - a, 16 - b, 1]))
    out.append(metal("socket", [6, 3, 15], [10, 5, 15.7]))
    return out


def metal(name, frm, to):
    return solid(name, frm, to, "k3")


SHELL_TEXTURES = {"frame": "generator_frame", "front": "generator_front", "side": "generator_side", "back": "generator_back",
                  "top": "generator_top", "bottom": "generator_bottom", "device_parts": "device_parts"}
BURNING = [glow("fire", "north", 1, *FIRE, "fire", light=15), led_at("led_power", "ok", "north", 0, 12, 14.5, 13, 15.5)]


def segment(n):
    a, b = SEGMENTS[n - 1]
    return led_at(f"fuel_{n}", "amber", "north", 1, GAUGE[0], a, GAUGE[1], b - 1, light=10)


LIT = {**SHELL_TEXTURES, "fire": "generator_fire", "indicators": "indicators"}
MODELS = {
    "generator": dict(elements=shell(), textures=SHELL_TEXTURES, particle="generator_frame", ao=False),
    "generator_on": dict(elements=shell() + BURNING, textures=LIT, particle="generator_frame", ao=False),
    "generator_whole": dict(elements=shell() + BURNING + [segment(n) for n in (1, 2, 3)], textures=LIT, particle="generator_frame", ao=False),
    **{f"generator_fuel_{n}": dict(elements=[segment(n)], textures={"indicators": "indicators"}, particle="generator_frame", ao=False)
       for n in (1, 2, 3, 4)},
}


# ---------------------------------------------------------------------------------------------
# Twin and quad generators
# ---------------------------------------------------------------------------------------------
def big_frame(w, h):
    img = canvas(K3).resize((w, h))
    rect(img, 0, 0, w, 1, K4)
    rect(img, 0, 1, w, 2, K2)
    rect(img, 0, h - 2, w, h - 1, HAZARD)       # the foot carries a warning stripe
    for u in range(w):
        if u // 2 % 2:
            px(img, [(u, h - 2)], G1)
    rect(img, 0, h - 1, w, h, K1)
    for v in range(2, h - 2):
        px(img, [(1, v), (w - 2, v)], K2)
    px(img, [(0, 1), (w - 1, 1)], G1)
    return img


def big_body(w, h):
    img = canvas(G2).resize((w, h))
    rect(img, 1, 2, w - 1, 3, G1)
    return img


def fan(img, cu, cv, r):
    for v in range(img.height):
        for u in range(img.width):
            d = math.hypot(u - cu, v - cv)
            if d < r:
                blade = int((math.atan2(v - cv, u - cu) + d * 0.3) / (math.pi / 4)) % 2
                img.putpixel((u, v), K2 if d > r - 1 else K3 if d < r / 4 else G0 if blade else G3)


def furnace(img, window):
    u1, v1, u2, v2 = window
    rect(img, u1, v1, u2, v2, SCREEN)
    px(img, [(u1 + 1, v1 + 2), (u1 + 2, v1 + 1), (u1 + 1, v1 + 3), (u1 + 2, v1 + 2), (u1 + 3, v1 + 1)], SCREEN_GLARE)
    for u in range(u1 + 1, u2 - 1, 2):
        px(img, [(u, v2 - 1)], G3)


def gauge(img, big):
    (u1, u2), rows = big["gauge"], big["segments"]
    rect(img, u1 - 1, rows[-1][0] - 1, u2 + 1, rows[0][1] + 1, K1)
    for a, b in rows:
        rect(img, u1, a, u2, b, G0)
        rect(img, u1, a, u2, b - 1, LED_OFF)


def big_front(big):
    w, h = big["size"]
    img = big_body(w, h)
    furnace(img, big["window"])
    gauge(img, big)
    if h == 16:
        fan(img, 21, 7.5, 3.6)
        rect(img, 4, 13, 24, 14, G1)
    else:
        rect(img, 8, 4, 24, 9, G0)              # louvres over the furnace
        vents(img, 8, 4, 24, 9, 2, G4)
        for u in (3, 5):                        # two pipes from the furnace to the lid
            rect(img, u, 3, u + 2, 28, K2)
            rect(img, u, 3, u + 1, 28, K4)
        for v in (8, 17, 26):
            rect(img, 3, v, 7, v + 1, K1)
        rect(img, 8, 27, 24, 28, G1)
    return img


def big_side(h):
    img = big_body(16, h)
    rect(img, 3, 4, 13, h - 3, G1)
    for v in range(4, h - 3, 2):                # fins lie flat here, and stand on the single one
        rect(img, 3, v, 13, v + 1, G3)
        px(img, [(3, v)], K2)
    rect(img, 7, 4, 9, h - 3, K2)
    return img


def big_back(w, h):
    img = big_body(w, h)
    if h == 16:
        fan(img, 8, 7.5, 4.8)
        fan(img, 23, 7.5, 4.8)
    else:
        fan(img, 15.5, 15.5, 11.5)
    return img


def big_top(w):
    img = canvas(K3).resize((w, 16))
    rect(img, 0, 0, w, 1, K4)
    rect(img, 0, 15, w, 16, K2)
    rect(img, 2, 2, w - 2, 14, G2)
    for u in (4, w - 13):                       # one exhaust grille per engine
        rect(img, u, 4, u + 9, 12, G0)
        vents(img, u, 4, u + 9, 12, 2, G4)
    rect(img, w // 2 - 1, 3, w // 2 + 1, 13, HAZARD)
    for v in range(3, 13, 4):
        rect(img, w // 2 - 1, v, w // 2 + 1, v + 2, G1)
    return img


def big_bottom(w):
    img = canvas(K1).resize((w, 16))
    rect(img, 2, 2, w - 2, 14, G1)
    return img


def big_fire(w, h, window):
    """As fire(), for a window of any size: a list of frames."""
    u1, v1, u2, v2 = window
    tall, middle = v2 - v1, (u2 - u1 - 1) / 2
    ramp = [(120, 30, 8, 255), (200, 70, 12, 255), AMBER, (255, 214, 96, 255), (255, 246, 200, 255)]
    frames = []
    for f in range(FRAMES):
        img = canvas(SCREEN).resize((w, h))
        t = 2 * math.pi * f / FRAMES
        for u in range(u1, u2):
            i = u - u1
            top = tall * (0.72 - 0.38 * (abs(i - middle) / middle) ** 2 + 0.12 * math.sin(t + i * 1.3) + 0.08 * math.sin(2 * t + i * 2.3))
            for v in range(v1, v2):
                heat = (top - (v2 - 1 - v)) * 6 / tall
                img.putpixel((u, v), SCREEN if heat < -0.7 else (44, 18, 12, 255) if heat < 0 else ramp[min(4, int(heat))])
        frames.append(img)
    return frames


BIG = {
    "twin": dict(size=(32, 16), window=(4, 4, 16, 12), gauge=(26, 29), segments=[(10, 12), (8, 10), (6, 8), (4, 6)], led=(28, 14.5),
                 parts={"left": (0, 0), "right": (1, 0)}),
    "quad": dict(size=(32, 32), window=(9, 12, 23, 25), gauge=(26, 29), segments=[(20, 24), (16, 20), (12, 16), (8, 12)], led=(28, 30.5),
                 parts={"top_left": (0, 0), "top_right": (1, 0), "bottom_left": (0, 1), "bottom_right": (1, 1)}),
}


def big_elements(big):
    """(name, from, to, faces) in the whole machine's coordinates; a face is a picture's name or "#swatch"."""
    w, h = big["size"]
    around = {d: "frame" for d in ("north", "south", "east", "west")}
    out = [("foot", [0, 0, 0], [w, 2, 16], {**around, "up": "#k2", "down": "bottom"}),
           ("engine", [1, 2, 1], [w - 1, h - 2, 15], {"north": "front", "south": "back", "east": "side", "west": "side"}),
           ("lid", [0, h - 2, 0], [w, h, 16], {**around, "up": "top", "down": "#k2"})]
    for x in (0, w - 2):
        for z in (0, 14):
            out.append((f"post_{x}_{z}", [x, 2, z], [x + 2, h - 2, z + 2], around))
    metal_faces = {d: "#k3" for d in ("north", "south", "east", "west", "up", "down")}
    u1, v1, u2, v2 = big["window"]
    for name, a, b, c, d in (("rim_top", u1 - 1, v1 - 1, u2 + 1, v1), ("rim_bottom", u1 - 1, v2, u2 + 1, v2 + 1),
                             ("rim_left", u1 - 1, v1, u1, v2), ("rim_right", u2, v1, u2 + 1, v2)):
        out.append((name, [w - c, h - d, 0.3], [w - a, h - b, 1], metal_faces))
    if h == 32:                                 # the furnace door's bars
        for u in (13, 18):
            out.append((f"bar_{u}", [w - u - 1, h - v2, 0.5], [w - u, h - v1, 0.9], metal_faces))
    for x in (6, w - 10):
        out.append((f"socket_{x}", [x, 3, 15], [x + 4, 5, 15.7], metal_faces))
    return out


def cut(name, big):
    """The images and models of a big generator, one model per block."""
    w, h = big["size"]
    pictures = {"frame": big_frame(w, h), "front": big_front(big), "back": big_back(w, h), "top": big_top(w), "bottom": big_bottom(w),
                "side": big_side(h), "frame_end": big_frame(16, h)}
    images, seen, models = {}, {}, {}

    def tile(picture, col, row, frames=None):
        crop = (16 * col, 16 * row, 16 * col + 16, 16 * row + 16)
        if frames:
            img = canvas(SCREEN).resize((16, 16 * len(frames)))
            for i, f in enumerate(frames):
                img.paste(f.crop(crop), (0, 16 * i))
        else:
            img = pictures[picture].crop(crop)
        key = (img.size, img.tobytes())
        if key not in seen:                     # equal tiles are one file
            seen[key] = f"generator_{name}_{picture}_{'lr'[col] if w > 16 else ''}{'tb'[row] if h > 16 else ''}".rstrip("_")
            images[seen[key]] = img
        return seen[key]

    fire_frames = big_fire(w, h, big["window"])
    for part, (col, row) in big["parts"].items():
        ox, oy = w - 16 - 16 * col, h - 16 - 16 * row       # the block's corner: the front is seen from the north
        textures, elements = {"device_parts": "device_parts"}, []
        for label, frm, to, faces in big_elements(big):
            at = (ox, oy, 0)
            a = [max(frm[i], at[i]) - at[i] for i in range(3)]
            b = [min(to[i], at[i] + 16) - at[i] for i in range(3)]
            if any(a[i] >= b[i] for i in range(3)):
                continue
            hidden = {d for d, cutaway in (("west", frm[0] < ox), ("east", to[0] > ox + 16), ("down", frm[1] < oy), ("up", to[1] > oy + 16)) if cutaway}
            pics, swatches = {}, {}
            for d, picture in faces.items():
                if d in hidden:
                    continue
                if picture.startswith("#"):
                    swatches[d] = ("device_parts", part_uv(picture[1:]))
                    continue
                side = d in ("east", "west")
                picture = "frame_end" if side and picture == "frame" else picture
                c = 0 if side else col if d == "north" else ox // 16
                file = tile(picture, c, 0 if d in ("up", "down") else row)
                key = file.removeprefix(f"generator_{name}_")
                textures[key] = file
                pics[d] = key
            elements.append(box(label, a, b, pics, parts=swatches))
        base = f"generator_{name}_{part}"
        particle = "generator_frame"
        models[base] = dict(elements=elements, textures=textures, particle=particle, ao=False)
        lit, extra = dict(textures, indicators="indicators"), []
        u1, v1, u2, v2 = big["window"]
        a, b = max(u1 - 16 * col, 0), min(u2 - 16 * col, 16)
        c, d = max(v1 - 16 * row, 0), min(v2 - 16 * row, 16)
        if a < b and c < d:
            lit["fire"] = tile("fire", col, row, fire_frames)
            extra.append(glow("fire", "north", 1, a, c, b, d, "fire", light=15))
        u, v = big["led"]
        if u // 16 == col and int(v) // 16 == row:
            extra.append(led_at("led_power", "ok", "north", 0, u % 16, v % 16, u % 16 + 1, v % 16 + 1))
        models[base + "_on"] = dict(elements=elements + extra, textures=lit, particle=particle, ao=False)
    return images, models


def big_segments(name, big):
    """The gauge's lit segments: model name -> (the part they belong to, the model)."""
    out = {}
    u1, u2 = big["gauge"]
    for n, (a, b) in enumerate(big["segments"], 1):
        part = next(p for p, (col, row) in big["parts"].items() if col == u1 // 16 and row == a // 16)
        light = led_at(f"fuel_{n}", "amber", "north", 1, u1 % 16, a % 16, u1 % 16 + u2 - u1, a % 16 + b - a - 1, light=10)
        out[f"generator_{name}_fuel_{n}"] = (part, dict(elements=[light], textures={"indicators": "indicators"}, particle="generator_frame", ao=False))
    return out


def main():
    images, models, segments = dict(IMAGES), dict(MODELS), {}
    for name, big in BIG.items():
        more_images, more_models = cut(name, big)
        images.update(more_images)
        models.update(more_models)
        segments[name] = big_segments(name, big)
        models.update({k: m for k, (_, m) in segments[name].items()})
    write_device(images, models)
    for name in images:
        if "_fire" in name:
            (ASSETS / f"textures/block/{name}.png.mcmeta").write_text(
                json.dumps({"animation": {"frametime": 2, "interpolate": True}}, indent=2) + "\n")
    when = []
    for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        turn = {"y": y} if y else {}
        for active, name in (("false", "generator"), ("true", "generator_on")):
            when.append({"when": {"part": "single", "facing": facing, "active": active}, "apply": {"model": "nextech:block/" + name, **turn}})
        for n in (1, 2, 3, 4):
            when.append({"when": {"part": "single", "facing": facing, "fuel": "|".join(str(k) for k in range(n, 5))},
                          "apply": {"model": f"nextech:block/generator_fuel_{n}", **turn}})
        for name, big in BIG.items():
            for part in big["parts"]:
                for active, end in (("false", ""), ("true", "_on")):
                    when.append({"when": {"part": part, "facing": facing, "active": active},
                                  "apply": {"model": f"nextech:block/generator_{name}_{part}{end}", **turn}})
            for n, (model, (part, _)) in enumerate(segments[name].items(), 1):
                when.append({"when": {"part": part, "facing": facing, "fuel": "|".join(str(k) for k in range(n, 5))},
                              "apply": {"model": "nextech:block/" + model, **turn}})
    (ASSETS / "blockstates/generator.json").write_text(json.dumps({"multipart": when}, indent=2) + "\n")
    (ASSETS / "items/generator.json").write_text(
        json.dumps({"model": {"type": "minecraft:model", "model": "nextech:block/generator_whole"}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
