#!/usr/bin/env python3
"""The coil sprites of the three cable items (the cables themselves are never drawn as models)."""
from nextech_style import *

# jacket: highlight, body, shadow; mark: the coloured trace that tells the kinds apart
KINDS = {
    "copper": dict(item="copper_cable", ramp=[(240, 158, 98, 255), (206, 114, 58, 255), (150, 74, 34, 255)], mark=(255, 206, 150, 255)),
    "reinforced": dict(item="reinforced_cable", ramp=[K4, K2, K1], mark=AMBER),
    "network": dict(item="network_cable", ramp=[(66, 150, 148, 255), (32, 98, 104, 255), (18, 60, 68, 255)], mark=TEAL),
}


COIL = [
    "................",
    ".....aaaaaa.....",
    "...aabbbbbbaa...",
    "..abbmccccmbba..",
    "..abcaaaaaacba..",
    ".abmaa....aamba.",
    ".abca......acba.",
    ".abca......acba.",
    ".abca......acba.",
    ".abca......acba.",
    ".abmaa....aamba.",
    "..abcaaaaaacba..",
    "..abbmccccmbbaa.",
    "...aabbbbbbaabba",
    ".....aaaaaa..app",
    "..............pp",
]


def coil(kind):
    light, body, dark = kind["ramp"]
    key = {"a": dark, "b": body, "c": light, "m": kind["mark"], "p": K4}
    img = canvas((0, 0, 0, 0))
    for y, row in enumerate(COIL):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x, y), key[c])
    return img


def main():
    for kind in KINDS.values():
        coil(kind).save(ASSETS / f"textures/item/{kind['item']}.png")
        model = {"parent": "minecraft:item/generated", "textures": {"layer0": "nextech:item/" + kind["item"]}}
        (ASSETS / f"models/item/{kind['item']}.json").write_text(json.dumps(model, indent=2) + "\n")
        (ASSETS / f"items/{kind['item']}.json").write_text(
            json.dumps({"model": {"type": "minecraft:model", "model": "nextech:item/" + kind["item"]}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
