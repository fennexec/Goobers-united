#!/usr/bin/env python3
"""Generates the presence sensor's textures, block models and Blockbench sources (M12.3).

A stepped dome on the nextech_style graphite casing: base plate, body, and the lens in two tiers
with concentric faceted rings. A status light on the body's front shows which way the sensor faces:
dark when off, green when active (powered and watching) and amber while someone is there (activity;
red stays for faults). The lens is the same in all three looks; the light is emissive and exists
only in the active and detecting models. Inside the H3 collision box 4..12 x 0..7 x 4..12. The wall
model is the floor model tipped onto the wall (nextech_style.tipped): the lens points out of the
wall. Block states: generate_mounted_devices.py.

    python3 design/blockbench/generate_presence_sensor.py
"""
from nextech_style import (G2, G0, G1, INDICATOR_TEXTURE, K1, K2, K3, K4, LED_OFF, SCREEN, SCREEN_GLARE, box, canvas,
                           led_at, rect, tipped, write_device)

LED_AREA = (6, 12, 10, 14)  # u1, v1, u2, v2 on the body's front (y 2..4): a 4 x 2 light
LENS_MID = (26, 38, 46, 255)  # between SCREEN and SCREEN_GLARE: the lens's facet tone


def front():
    img = canvas(G2)
    rect(img, 4, 15, 12, 16, K2)       # base plate edge (y 0..1)
    rect(img, 7, 15, 9, 16, G0)        # notch marking the front
    rect(img, 5, 12, 11, 15, G2)  # body (y 1..4)
    rect(img, 5, 14, 11, 15, G1)
    rect(img, 5, 12, 6, 15, K1)        # body edges
    rect(img, 10, 12, 11, 15, K1)
    rect(img, 6, 12, 10, 14, G1)       # light window (the light sits in it)
    rect(img, *LED_AREA, LED_OFF)
    lens_side(img)
    return img


def side():
    img = canvas(G2)
    rect(img, 4, 15, 12, 16, K2)
    rect(img, 5, 12, 11, 15, G2)
    rect(img, 5, 12, 11, 13, K3)
    rect(img, 5, 14, 11, 15, G1)
    rect(img, 7, 13, 9, 14, K1)        # a vent slot
    lens_side(img)
    return img


def lens_side(img):
    rect(img, 6, 10, 10, 12, SCREEN)   # lower tier (y 4..6)
    rect(img, 6, 10, 10, 11, LENS_MID)
    rect(img, 7, 9, 9, 10, SCREEN_GLARE)  # upper tier (y 6..7)


def top():
    """Concentric rings seen from above: base rim, body rim, faceted lens, glare."""
    img = canvas(G2)
    rect(img, 4, 4, 12, 12, K2)
    rect(img, 5, 5, 11, 11, G2)
    rect(img, 5, 5, 11, 6, K3)
    rect(img, 6, 6, 10, 10, SCREEN)
    for u in range(6, 10):             # facets: a ring of lighter cells around the centre
        for v in range(6, 10):
            if (u in (6, 9)) != (v in (6, 9)):
                img.putpixel((u, v), LENS_MID)
    rect(img, 7, 7, 9, 9, SCREEN_GLARE)
    img.putpixel((7, 7), K4)           # glare
    return img


def bottom():
    img = canvas(G1)
    rect(img, 4, 4, 12, 12, G2)
    for u, v in ((5, 5), (10, 5), (5, 10), (10, 10)):
        img.putpixel((u, v), G0)
    return img


IMAGES = {
    "presence_sensor_front": front(),
    "presence_sensor_side": side(),
    "presence_sensor_top": top(),
    "presence_sensor_bottom": bottom(),
}
TEXTURES = {"front": "presence_sensor_front", "side": "presence_sensor_side", "top": "presence_sensor_top",
            "bottom": "presence_sensor_bottom"}
TEX = {"north": "front", "south": "side", "east": "side", "west": "side", "up": "top", "down": "bottom"}


def elements(light):
    out = [
        box("base", [4, 0, 4], [12, 1, 12], TEX),
        box("body", [5, 1, 5], [11, 4, 11], TEX, skip=("down",)),
        box("lens_lower", [6, 4, 6], [10, 6, 10], TEX, skip=("down",)),
        box("lens_upper", [7, 6, 7], [9, 7, 9], TEX, skip=("down",)),
    ]
    if light:
        out.append(led_at("led_status", light, "north", 5, *LED_AREA))
    return out


def model(light):
    tex = dict(TEXTURES)
    if light:
        tex["indicators"] = INDICATOR_TEXTURE
    return dict(elements=elements(light), textures=tex, particle="presence_sensor_side", ao=False)


FLOOR = {"presence_sensor": model(None), "presence_sensor_active": model("ok"), "presence_sensor_detecting": model("warn")}
MODELS = dict(FLOOR)
MODELS.update({name + "_wall": dict(m, elements=tipped(m["elements"])) for name, m in FLOOR.items()})

if __name__ == "__main__":
    write_device(IMAGES, MODELS)
