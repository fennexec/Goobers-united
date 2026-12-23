#!/usr/bin/env python3
"""Generates the Network Analyzer: a handheld meter with a lit trace, a dial and a stub antenna.

Held it is a model (screen toward the player); in the inventory, on the ground and in frames a sprite
of the same front, which stays sharp at 16 px.

    python3 design/blockbench/generate_network_analyzer.py
"""
import json

from nextech_style import (AMBER, ASSETS, FAULT, G0, G1, G2, G3, K1, K2, K3, K4, OK, SCREEN_LIT, TEAL, box, canvas, glow, led_at,
                           parts, px, rect, solid, write_device)

TRACE = [(5, 5), (6, 5), (7, 4), (7, 3), (8, 5), (8, 6), (9, 5), (10, 5)]  # a pulse


def front():
    """The meter's front in view coordinates: body 4..12 x 2..15."""
    img = canvas(G2)
    rect(img, 4, 2, 12, 3, G3)
    rect(img, 5, 3, 11, 8, SCREEN_LIT)
    px(img, TRACE, TEAL)
    rect(img, 5, 9, 11, 14, G1)
    rect(img, 7, 10, 9, 12, K3)      # dial
    px(img, [(7, 10)], K4)
    px(img, [(5, 10), (5, 12)], K2)
    px(img, [(10, 10)], AMBER)
    px(img, [(10, 12)], FAULT)
    return img


def shell():
    img = canvas(G2)
    for y in range(5, 14, 2):
        rect(img, 0, y, 16, y + 1, G1)  # grip
    rect(img, 0, 2, 16, 3, G3)
    return img


def sprite():
    img = canvas((0, 0, 0, 0))
    rect(img, 3, 1, 13, 16, G0)
    px(img, [(3, 1), (12, 1), (3, 15), (12, 15)], (0, 0, 0, 0))
    rect(img, 4, 2, 12, 15, K2)
    rect(img, 4, 2, 12, 3, K4)
    rect(img, 5, 3, 11, 8, SCREEN_LIT)
    px(img, TRACE, TEAL)
    rect(img, 4, 8, 12, 9, K1)
    rect(img, 6, 10, 9, 13, K1)      # dial
    px(img, [(7, 10), (7, 11)], K4)
    px(img, [(10, 10)], OK)
    px(img, [(10, 12)], AMBER)
    px(img, [(5, 10), (5, 12)], K3)
    rect(img, 11, 0, 13, 1, TEAL)    # antenna tip
    return img


def meter():
    side = {"east": "shell", "west": "shell", "north": "shell", "up": "shell", "down": "shell"}
    out = [
        box("body", [4, 1, 6.5], [12, 14, 9], {"south": "front", **side}),
        # bumpers around the screen and at the foot
        solid("rim_top", [3.5, 13, 6.2], [12.5, 14.5, 9.5], "k3"),
        solid("rim_left", [3.5, 8, 6.2], [4.8, 13, 9.5], "k3"),
        solid("rim_right", [11.2, 8, 6.2], [12.5, 13, 9.5], "k3"),
        solid("rim_mid", [3.5, 7.2, 6.2], [12.5, 8, 9.5], "k2"),
        solid("foot", [3.5, 0.5, 6.2], [12.5, 1.8, 9.5], "k3"),
        solid("dial", [7, 4, 9], [9, 6, 9.7], "k4"),
        solid("antenna", [10.5, 14.5, 7], [11.5, 16.5, 8], "g1"),
        solid("antenna_tip", [10.4, 16.5, 6.9], [11.6, 17.3, 8.1], "teal"),
        glow("screen", "south", 9, 5, 3, 11, 8, "front", light=15),
        led_at("led", "ok", "south", 9, 10, 10, 11, 11),
    ]
    return out


DISPLAY = {
    "firstperson_righthand": {"rotation": [-8, -14, 4], "translation": [-1.5, 3.4, 0], "scale": [0.62, 0.62, 0.62]},
    "firstperson_lefthand": {"rotation": [-8, 14, -4], "translation": [-1.5, 3.4, 0], "scale": [0.62, 0.62, 0.62]},
    "thirdperson_righthand": {"rotation": [70, 180, 0], "translation": [0, 3, 1], "scale": [0.5, 0.5, 0.5]},
    "thirdperson_lefthand": {"rotation": [70, 180, 0], "translation": [0, 3, 1], "scale": [0.5, 0.5, 0.5]},
}


def main():
    images = {"network_analyzer_front": front(), "network_analyzer_shell": shell(), "device_parts": parts()}
    write_device(images, {"network_analyzer": dict(elements=meter(), particle="network_analyzer_shell", ao=False, textures={
        "front": "network_analyzer_front", "shell": "network_analyzer_shell", "device_parts": "device_parts", "indicators": "indicators"})})
    path = ASSETS / "models/block/network_analyzer.json"
    model = json.loads(path.read_text())
    model["display"] = DISPLAY
    path.write_text(json.dumps(model, indent=2) + "\n")
    sprite().save(ASSETS / "textures/item/network_analyzer.png")
    (ASSETS / "models/item/network_analyzer.json").write_text(
        json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": "nextech:item/network_analyzer"}}, indent=2) + "\n")
    flat = {"type": "minecraft:model", "model": "nextech:item/network_analyzer"}
    (ASSETS / "items/network_analyzer.json").write_text(json.dumps({"model": {
        "type": "minecraft:select", "property": "minecraft:display_context",
        "cases": [{"when": ["gui", "ground", "fixed", "on_shelf"], "model": flat}],
        "fallback": {"type": "minecraft:model", "model": "nextech:block/network_analyzer"}}}, indent=2) + "\n")


if __name__ == "__main__":
    main()
