#!/usr/bin/env python3
"""Generates the mounted devices' hardware models (M12.3): router, network switch, access point,
terminal, circuit breaker and power switch, their item models, and the floor / wall / ceiling block
states of those six and the presence sensor (docs/VISUAL_STYLE.md §9, docs/NETWORK_SYSTEM.md §17.14).

Every device is drawn standing on the floor, facing north, inside its H3 collision box (the boxes in
the block classes; validate_assets.py reads them from the Java source and checks every element).
Textures are painted as each face is seen from outside (nextech_style.view_uv), so parts at
different depths sample one picture. Three models per look:
  floor   : as drawn;
  wall    : the floor model moved against the wall to the south (nextech_style.translated);
  ceiling : the floor model with its markings turned: the block state hangs the floor shape upside
            down (x = 180), which would show numbers and symbols upside down, so the ceiling model's
            textures draw them turned in place, and the switch's front band (with its socket) is laid
            out turned, so the six cells still read 0..5 from the left. Shape, ports and every other
            part are the floor model's. Devices without markings (the presence sensor) hang the floor
            model.
Block states rotate the models the way dev.nextech.core.device.DeviceOrientation turns ports, which
MountedModelRotationTest checks:
  floor   : y = yaw(facing)
  wall    : the wall model, y = yaw(facing)
  ceiling : the ceiling model, x = 180, y = yaw(facing) + 180

Port numbers: the router and the switch have six wired ports, port i on the face whose CableFace
ordinal is i (down 0, up 1, north/front 2, south/back 3, west 4, east 5; LevelCableWorld.wiredIndex
in the device frame). PORT_LABELS lists every printed number; validate_assets.py checks each one
against that rule and against the texture's pixels. The access point and the terminal have one
wired port, reachable on every face: their sockets carry no number.

    python3 design/blockbench/generate_mounted_devices.py
"""
import json
import math

from PIL import Image, ImageOps

from nextech_style import (AMBER, ASSETS, CYAN, CYAN_HI, FAULT, G0, G1, G2, G3, G4, HAZARD, INDICATOR_TEXTURE, K1, K2, K3,
                           K4, LED_OFF, OK, PALE, PARTS_TEXTURE, SCREEN, SCREEN_GLARE, SCREEN_LIT, box, canvas,
                           digit, glow, indicators, led_at, part_uv, parts, px, rect, socket, solid, translated, write_models,
                           write_textures)

YAW = {"north": 0, "east": 90, "south": 180, "west": 270}

# The H3 floor collision boxes ({x1, y1, z1, x2, y2, z2}, model pixels, facing north). The wall
# shape is the floor shape moved up 2 and back against the wall; validate_assets.py compares both
# with the Java source.
FLOOR_BOX = {
    "router": (2, 0, 4, 14, 12, 12),
    "network_switch": (2, 0, 5, 14, 12, 11),
    "access_point": (2, 0, 6, 14, 12, 10),
    "terminal": (2, 0, 5, 14, 12, 11),
    "circuit_breaker": (2, 0, 6, 14, 12, 10),
    "power_switch": (2, 0, 6, 14, 12, 10),
    "presence_sensor": (4, 0, 4, 12, 7, 12),
}


def wall_offset(device):
    b = FLOOR_BOX[device]
    return 0, 2, 16 - b[5]


# ---------------------------------------------------------------------------------------------
# Painting helpers (view coordinates: u right, v down, as the face is seen)
# ---------------------------------------------------------------------------------------------


def outline(img, u1, v1, u2, v2, c=K1):
    rect(img, u1, v1, u2, v1 + 1, c)
    rect(img, u1, v2 - 1, u2, v2, c)
    rect(img, u1, v1, u1 + 1, v2, c)
    rect(img, u2 - 1, v1, u2, v2, c)


def panel(img, u1, v1, u2, v2, body=G2, bevel=True, edge=K2):
    """A casing surface: calm and dark, in a bright metal edge that is lit from above."""
    rect(img, u1, v1, u2, v2, body)
    outline(img, u1, v1, u2, v2, edge)
    if bevel:
        rect(img, u1, v1, u2, v1 + 1, K3)


def blank():
    """A texture's background: areas no face samples stay a neutral casing tone."""
    return canvas(G2)


def mirrored(img):
    """The west view of a part whose east view is img (west u = z, east u = 16 - z)."""
    return ImageOps.mirror(img)


def turn_region(img, u1, v1, u2, v2):
    """Turns the area u1..u2 x v1..v2 half around in place (what x = 180 undoes on a ceiling)."""
    out = img.copy()
    out.paste(img.crop((u1, v1, u2, v2)).rotate(180), (u1, v1))
    return out


def vent_row(img, u1, u2, v, c=K1):
    for u in range(u1, u2, 2):
        img.putpixel((u, v), c)


PORT_LABELS = []  # (texture, u, v, digit, device, face, turned)


def label(img, tex, device, face_name, d, u, v, turned=False):
    digit(img, d, u, v, turned=turned)
    PORT_LABELS.append((tex, u, v, d, device, face_name, turned))


# Port order of a six-port device: CableFace ordinal (LevelCableWorld.wiredIndex).
PORT_OF_FACE = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}


def sfx(ceiling):
    return "_ceiling" if ceiling else ""


def plate_with_hole(name, z1, z2, area, hole, tex, inner="g0"):
    """A front plate (x1, y1, x2, y2 at depth z1..z2) around a socket opening hole (x1, y1, x2, y2):
    four pieces; the faces lining the opening are dark. The body behind shows through it."""
    x1, y1, x2, y2 = area
    hx1, hy1, hx2, hy2 = hole
    pi = (PARTS_TEXTURE, part_uv(inner))
    return [
        box(name + "_left", [x1, y1, z1], [hx1, y2, z2], tex, skip=("south",), parts={"east": pi}),
        box(name + "_right", [hx2, y1, z1], [x2, y2, z2], tex, skip=("south",), parts={"west": pi}),
        box(name + "_below", [hx1, y1, z1], [hx2, hy1, z2], tex, skip=("south", "east", "west"), parts={"up": pi}),
        box(name + "_above", [hx1, hy2, z1], [hx2, y2, z2], tex, skip=("south", "east", "west"), parts={"down": pi}),
    ]


# ---------------------------------------------------------------------------------------------
# Router: a 12 x 9 x 8 body in a front frame, a three-fin heatsink over the left of the top and two
# antennas rising along the back corners to the top of the box. Front: the port-2 socket is the
# main feature (a real 1 px opening in a light rim), its engraved number beside it and a 2 x 3 port
# map (one link light per port). The top carries port 1 beside the heatsink. Power light on top.
# ---------------------------------------------------------------------------------------------
ROUTER_MAP = [(10, 9), (12, 9), (10, 11), (12, 11), (10, 13), (12, 13)]  # port i -> (u, v) on the front
ROUTER_HOLE = (7, 10, 9, 12)   # u1, v1, u2, v2: the front socket's opening (x 7..9, y 4..6)
ROUTER_FINS = (2, 4, 6)        # fin x positions (1 px each), z 5..10


def router_textures(ceiling):
    t, s = {}, sfx(ceiling)
    f = blank()
    rect(f, 2, 7, 14, 16, K2)                    # frame face (z = 4): the metal rim
    rect(f, 2, 7, 14, 8, K3)                     # lit from above
    rect(f, 2, 15, 14, 16, K2)                   # its lower edge
    rect(f, 3, 8, 13, 15, G1)                    # recessed panel (z = 5)
    rect(f, 3, 8, 13, 9, G0)                     # its shadow under the frame
    label(f, "router_front" + s, "router", "north", PORT_OF_FACE["north"], 3, 9, turned=ceiling)
    socket(f, 7, 10, turned=ceiling)
    for u, v in ROUTER_MAP:
        f.putpixel((u, v), LED_OFF)
    t["router_front" + s] = f

    b = blank()
    panel(b, 2, 7, 14, 16)
    vent_row(b, 4, 12, 9)
    label(b, "router_back" + s, "router", "south", PORT_OF_FACE["south"], 3, 10, turned=ceiling)
    socket(b, 7, 11, turned=ceiling)
    rect(b, 10, 10, 13, 13, G1)                  # power inlet with the energy mark
    b.putpixel((11, 11), AMBER)
    t["router_back" + s] = b

    e = blank()                                  # east view: front at the right (u = 16 - z)
    panel(e, 5, 7, 12, 16)
    vent_row(e, 6, 11, 9)
    label(e, "router_east" + s, "router", "east", PORT_OF_FACE["east"], 5, 10, turned=ceiling)
    socket(e, 9, 12, turned=ceiling)
    t["router_east" + s] = e

    w = blank()                                  # west view: front at the left (u = z)
    panel(w, 4, 7, 11, 16)
    vent_row(w, 5, 10, 9)
    socket(w, 5, 12, turned=ceiling)
    label(w, "router_west" + s, "router", "west", PORT_OF_FACE["west"], 8, 10, turned=ceiling)
    t["router_west" + s] = w

    top = blank()                                # up view: u = x, v = z (front at the top)
    panel(top, 2, 4, 14, 11, bevel=False)
    rect(top, 2, 5, 8, 10, G1)                   # heatsink base under the fins
    # port 1, read from the front: the number turned (the viewer faces the top's front edge)
    label(top, "router_top" + s, "router", "up", PORT_OF_FACE["up"], 7, 5, turned=not ceiling)
    rect(top, 10, 6, 14, 10, K4)                 # socket: opening 2 x 2 in a light rim
    rect(top, 11, 7, 13, 9, G0)
    t["router_top" + s] = top

    bottom = blank()                             # down view: u = x, v = 16 - z
    panel(bottom, 2, 4, 14, 12, body=G1, bevel=False)
    for u, v in ((3, 5), (12, 5), (3, 10), (12, 10)):
        rect(bottom, u, v, u + 1, v + 1, G1)     # feet
    label(bottom, "router_bottom" + s, "router", "down", PORT_OF_FACE["down"], 5, 6, turned=not ceiling)
    socket(bottom, 9, 7, turned=ceiling)
    t["router_bottom" + s] = bottom
    return t


def router_elements(lit, ceiling):
    tex = {"north": "front", "south": "back", "east": "east", "west": "west", "up": "top", "down": "bottom"}
    fin = lambda n, x1: box(n, [x1, 9, 5], [x1 + 1, 11, 10], {}, skip=("down",), parts={
        "north": (PARTS_TEXTURE, part_uv("k4")), "south": (PARTS_TEXTURE, part_uv("k3")),
        "east": (PARTS_TEXTURE, part_uv("k3")), "west": (PARTS_TEXTURE, part_uv("k3")),
        "up": (PARTS_TEXTURE, part_uv("k4"))})
    u1, v1, u2, v2 = ROUTER_HOLE
    hole = (16 - u2, 16 - v2, 16 - u1, 16 - v1)
    out = [
        box("body", [2, 0, 6], [14, 9, 11], tex, skip=("north",)),
        box("body_front", [3, 1, 6], [13, 8, 6.01], tex, skip=("south", "east", "west", "up", "down")),  # seen through the socket
        box("frame_left", [2, 0, 4], [3, 9, 6], tex, skip=("south",)),
        box("frame_right", [13, 0, 4], [14, 9, 6], tex, skip=("south",)),
        box("frame_top", [3, 8, 4], [13, 9, 6], tex, skip=("south", "east", "west")),
        box("frame_bottom", [3, 0, 4], [13, 1, 6], tex, skip=("south", "east", "west")),
    ]
    out += plate_with_hole("panel", 5, 6, (3, 1, 13, 8), hole, tex)
    out += [fin(f"fin{i}", x) for i, x in enumerate(ROUTER_FINS)]
    out += [
        solid("antenna_left_base", [2, 2, 11], [3, 4, 12], "k2"),
        solid("antenna_left", [2, 4, 11], [3, 11, 12], "g1", skip=("down",)),
        solid("antenna_left_tip", [2, 11, 11], [3, 12, 12], "k4", skip=("down",)),
        solid("antenna_right_base", [13, 2, 11], [14, 4, 12], "k2"),
        solid("antenna_right", [13, 4, 11], [14, 11, 12], "g1", skip=("down",)),
        solid("antenna_right_tip", [13, 11, 11], [14, 12, 12], "k4", skip=("down",)),
    ]
    if lit:
        # on a ceiling the map is seen turned: port i takes the cell that then reads as i
        cells = ROUTER_MAP[::-1] if ceiling else ROUTER_MAP
        out += [led_at(f"led_port{i}", "teal", "north", 5, u, v, u + 1, v + 1) for i, (u, v) in enumerate(cells)]
        out.append(led_at("led_power", "ok", "up", 9, 12, 5, 13, 6))
    return out


# ---------------------------------------------------------------------------------------------
# Network switch: a full 12 x 12 slab, its front recessed behind four rack-ear tabs. Across the
# middle runs the port band: six cells in port order 0..5. Cell 2 is the front's own port, the only
# physical socket: a real 1 px deep opening in a light rim, its link light above it. The other five
# cells are link lights for the ports on the other faces: a tall light over a shallow window.
# ---------------------------------------------------------------------------------------------
SWITCH_CELLS = [(2, 3), (4, 5), (6, 8), (9, 10), (11, 12), (13, 14)]  # port i -> (u1, u2) on the front
SWITCH_HOLE = (6, 10, 8, 12)  # u1, v1, u2, v2 of the socket opening (cell 2)
BAND = (2, 8, 14, 13)          # the port band on the front
FRONT = (2, 4, 14, 16)         # the front face (y 0..12)


def turned_rect(r):
    """A front-face rectangle (u1, v1, u2, v2) turned half around about the front's centre."""
    u1, v1, u2, v2 = r
    cu, cv = FRONT[0] + FRONT[2], FRONT[1] + FRONT[3]
    return cu - u2, cv - v2, cu - u1, cv - v1


def switch_lights():
    """(name, colour, rect) of the front lights in the floor layout."""
    out = []
    for i, (u1, u2) in enumerate(SWITCH_CELLS):
        out.append((f"led_port{i}", "teal", (u1, 9, u2, 10) if i == PORT_OF_FACE["north"] else (u1, 9, u2, 11)))
    out.append(("led_power", "ok", (12, 6, 13, 7)))
    return out


def switch_textures(ceiling):
    t, s = {}, sfx(ceiling)
    f = blank()
    panel(f, *FRONT)                             # front (z = 6)
    rect(f, *BAND, G1)                           # port band, edge to edge
    rect(f, 2, 8, 14, 9, G0)                     # its shadow under the casing
    for i, (u1, u2) in enumerate(SWITCH_CELLS):
        if i == PORT_OF_FACE["north"]:
            rect(f, u1 - 0, 9, u2, 10, LED_OFF)  # its link light
            rect(f, u1, 10, u2, 12, G0)          # the opening (the body behind, z = 7)
            px(f, [(u1 - 1, 10), (u1 - 1, 11), (u2, 10), (u2, 11)], K4)  # the rim
            rect(f, u1 - 1, 12, u2 + 1, 13, K4)
        else:
            rect(f, u1, 9, u2, 11, LED_OFF)      # link light (2 px tall)
            rect(f, u1, 11, u2, 12, G0)          # shallow window
    vent_row(f, 4, 13, 14, K1)
    rect(f, 4, 5, 9, 7, K2)                      # label plate
    rect(f, 4, 5, 9, 6, K4)
    f.putpixel((12, 6), LED_OFF)                 # power light
    for u in (2, 13):                            # rack-ear tabs (z = 5) with their screws
        for v1 in (5, 12):
            rect(f, u, v1, u + 1, v1 + 3, K4)
            f.putpixel((u, v1 + 1), G1)
    if ceiling:
        f = turn_region(f, *FRONT)
    t["network_switch_front" + s] = f

    b = blank()
    panel(b, 2, 4, 14, 16)
    label(b, "network_switch_back" + s, "network_switch", "south", PORT_OF_FACE["south"], 4, 7, turned=ceiling)
    socket(b, 8, 9, turned=ceiling)
    rect(b, 10, 12, 13, 15, G1)                  # power inlet
    b.putpixel((11, 13), AMBER)
    vent_row(b, 4, 9, 13)
    t["network_switch_back" + s] = b

    e = blank()                                  # east: body z 7..11 -> u 5..9, plate z 6..7 -> u 9..10
    panel(e, 5, 4, 11, 16)
    label(e, "network_switch_east" + s, "network_switch", "east", PORT_OF_FACE["east"], 6, 5, turned=ceiling)
    socket(e, 6, 12, turned=ceiling)
    for v1 in (5, 12):
        rect(e, 10, v1, 11, v1 + 3, K4)
    t["network_switch_east" + s] = e

    w = blank()                                  # west: body z 7..11 -> u 7..11, plate u 6..7, ears u 5..6
    panel(w, 5, 4, 11, 16)
    label(w, "network_switch_west" + s, "network_switch", "west", PORT_OF_FACE["west"], 7, 5, turned=ceiling)
    socket(w, 8, 12, turned=ceiling)
    for v1 in (5, 12):
        rect(w, 5, v1, 6, v1 + 3, K4)
    t["network_switch_west" + s] = w

    top = blank()                                # up: u = x, v = z (6..11), ear tops v 5..6
    panel(top, 2, 6, 14, 11, bevel=False)
    label(top, "network_switch_top" + s, "network_switch", "up", PORT_OF_FACE["up"], 4, 6, turned=not ceiling)
    socket(top, 9, 7, turned=ceiling)
    rect(top, 2, 5, 3, 6, K4)
    rect(top, 13, 5, 14, 6, K4)
    t["network_switch_top" + s] = top

    bottom = blank()                             # down: u = x, v = 16 - z (5..10)
    panel(bottom, 2, 5, 14, 11, body=G1, bevel=False)
    label(bottom, "network_switch_bottom" + s, "network_switch", "down", PORT_OF_FACE["down"], 4, 5, turned=not ceiling)
    socket(bottom, 9, 7, turned=ceiling)
    rect(bottom, 2, 10, 3, 11, K4)
    rect(bottom, 13, 10, 14, 11, K4)
    t["network_switch_bottom" + s] = bottom
    return t


def switch_elements(lit, ceiling):
    tex = {"north": "front", "south": "back", "east": "east", "west": "west", "up": "top", "down": "bottom"}
    hole_view = turned_rect(SWITCH_HOLE) if ceiling else SWITCH_HOLE
    u1, v1, u2, v2 = hole_view
    hole = (16 - u2, 16 - v2, 16 - u1, 16 - v1)
    out = [box("body", [2, 0, 7], [14, 12, 11], tex)]
    out += plate_with_hole("plate", 6, 7, (2, 0, 14, 12), hole, tex)
    for side, x1 in (("left", 2), ("right", 13)):
        for part, y1 in (("low", 1), ("high", 8)):
            out.append(box(f"ear_{side}_{part}", [x1, y1, 5], [x1 + 1, y1 + 3, 6], tex, skip=("south",)))
    if lit:
        for name, colour, r in switch_lights():
            out.append(led_at(name, colour, "north", 6, *(turned_rect(r) if ceiling else r)))
    return out


# ---------------------------------------------------------------------------------------------
# Access point: an octagonal plate (three overlapping slabs), a low light dome and a small foot. The
# wireless mark is engraved in the dome: three arcs over the source, which is the dome's raised dark
# centre stud. A thin status ring runs inside the plate's edge (lit only when powered). The wired
# port is on the back.
# ---------------------------------------------------------------------------------------------
AP_RING = [(4, 5, 12, 6), (4, 14, 12, 15), (3, 6, 4, 14), (12, 6, 13, 14)]  # u1, v1, u2, v2 on the plate front
DOME = (4, 6, 12, 14)       # the dome, u/v on the front (x 4..12, y 2..10)
STUD = (7, 12, 9, 14)        # the source stud, raised in front of the dome (x 7..9, y 2..4)

# The wireless mark: two unbroken arcs over the source stud, on dark glass. Unbroken matters: earlier
# versions with split arcs read as a face. Metal when off, glowing when powered.
AP_ARCS = [(5, 7, 11, 8), (4, 8, 5, 9), (11, 8, 12, 9), (6, 10, 10, 11), (5, 11, 6, 12), (10, 11, 11, 12)]  # u1, v1, u2, v2


def octagon(img, body=G2):
    slabs = ((2, 6, 14, 14), (3, 5, 13, 15), (4, 4, 12, 16))
    for u1, v1, u2, v2 in slabs:
        rect(img, u1, v1, u2, v2, body)
    inside = lambda u, v: any(a <= u < c and b <= v < d for a, b, c, d in slabs)
    for u in range(16):
        for v in range(16):
            if inside(u, v) and not all(inside(u + du, v + dv) for du, dv in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                img.putpixel((u, v), K2)
    for u in range(4, 12):
        img.putpixel((u, 4), K3)                 # highlight along the top edge


def ap_textures(ceiling):
    t, s = {}, sfx(ceiling)
    f = blank()
    octagon(f)
    for r in AP_RING:
        rect(f, *r, LED_OFF)
    dome = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    rect(dome, *DOME, SCREEN)
    for a in AP_ARCS:
        rect(dome, *a, K3)
    rect(dome, *STUD, K4)                        # the stud's face
    if ceiling:
        dome = turn_region(dome, *DOME)
    f.alpha_composite(dome)
    rect(f, 5, 15, 11, 16, K2)                   # foot front
    t["access_point_front" + s] = f
    if not ceiling:
        b = blank()
        octagon(b)
        rect(b, 4, 6, 12, 7, K1)                 # mounting bracket slots
        rect(b, 4, 13, 12, 14, K1)
        socket(b, 7, 9)
        t["access_point_back"] = b
        edge = canvas(K2)                        # the plate's rim seen edge-on (2 px)
        t["access_point_edge"] = edge
    return t


def ap_elements(lit, ceiling):
    tex = {"north": "front", "south": "back", "east": "edge", "west": "edge", "up": "edge", "down": "edge"}
    light = {d: (PARTS_TEXTURE, part_uv("k3")) for d in ("east", "west", "up", "down")}
    dark = {d: (PARTS_TEXTURE, part_uv("g1")) for d in ("east", "west", "up", "down")}
    u1, v1, u2, v2 = DOME
    su1, sv1, su2, sv2 = turned_rect(STUD) if ceiling else STUD
    out = [
        box("plate_wide", [2, 2, 8], [14, 10, 10], tex),
        box("plate_mid", [3, 1, 8], [13, 11, 10], tex),
        box("plate_tall", [4, 0, 8], [12, 12, 10], tex),
        box("dome", [16 - u2, 16 - v2, 7], [16 - u1, 16 - v1, 8], {}, skip=("south",), parts={"north": ("front", list(DOME)), **light}),
        box("stud", [16 - su2, 16 - sv2, 6], [16 - su1, 16 - sv1, 7], {}, skip=("south",),
            parts={"north": ("front", [su1, sv1, su2, sv2]), **dark}),
        box("foot", [5, 0, 6], [11, 1, 8], {}, skip=("south",), parts={
            "north": ("front", [5, 15, 11, 16]), **{d: (PARTS_TEXTURE, part_uv("k2")) for d in ("east", "west", "up", "down")}}),
    ]
    if lit:
        out += [led_at(f"led_ring{i}", "teal", "north", 8, *r) for i, r in enumerate(AP_RING)]
        out += [led_at(f"led_arc{i}", "teal", "north", 7, *(turned_rect(a) if ceiling else a)) for i, a in enumerate(AP_ARCS)]
    return out


# ---------------------------------------------------------------------------------------------
# Terminal: a keyboard deck at the bottom, the screen housing set back above it. The screen keeps
# the three looks of before: dark (offline), the NexTech terminal UI (online) and the same with the
# signal bar (lit: the redstone pulse). Keys and a trackpad on the deck, power light on the bezel.
# ---------------------------------------------------------------------------------------------
SCREEN_AREA = (3, 5, 13, 12)  # u1, v1, u2, v2 on the housing front (z = 8)


def screen(signal):
    img = blank()
    u1, v1, u2, v2 = SCREEN_AREA
    rect(img, u1, v1, u2, v2, SCREEN_LIT)
    rect(img, u1, v1, u2, v1 + 1, CYAN)          # title bar
    img.putpixel((u2 - 1, v1), CYAN_HI)
    for v, words in ((v1 + 2, ((0, 3), (4, 8))), (v1 + 4, ((0, 2), (3, 5)))):  # two lines of words, a dark row between
        for a, b in words:
            rect(img, u1 + 1 + a, v, u1 + 1 + b, v + 1, CYAN)
    img.putpixel((u1 + 7, v1 + 4), CYAN_HI)      # prompt cursor
    if signal:
        rect(img, u1, v2 - 1, u2, v2, AMBER)     # the signal bar
    return img


def terminal_textures():
    t = {}
    f = blank()
    panel(f, 2, 4, 14, 14, body=G1)  # housing front (z = 8): a darker bezel around the glass
    u1, v1, u2, v2 = SCREEN_AREA
    rect(f, u1, v1, u2, v2, SCREEN)
    px(f, [(u1 + 1, v1 + 1), (u1 + 2, v1 + 1), (u1 + 1, v1 + 2)], SCREEN_GLARE)
    rect(f, u1 - 1, v2, u2 + 1, v2 + 1, K1)      # chin seam
    f.putpixel((12, 13), LED_OFF)                 # power light
    panel(f, 2, 14, 14, 16, bevel=False)          # deck front (z = 5)
    rect(f, 3, 13, 10, 14, K4)                    # keyboard plate edge (z = 6, x 6..13)
    t["terminal_front"] = f
    t["terminal_screen"] = screen(False)
    t["terminal_screen_signal"] = screen(True)

    top = blank()                                 # up: u = x, v = z
    panel(top, 2, 5, 14, 11, bevel=False)
    rect(top, 6, 6, 13, 8, K1)                    # keyboard: two rows of keys (x 6..13)
    for v in (6, 7):
        for u in range(6, 13):
            if (u + v) % 2 == 0:
                top.putpixel((u, v), K4)
    rect(top, 3, 6, 5, 8, K4)                     # trackpad (x 3..5: right of the keys, seen from the front)
    top.putpixel((4, 7), K3)
    rect(top, 2, 8, 14, 11, G2)                   # housing top
    outline(top, 2, 8, 14, 11, K2)
    vent_row(top, 4, 12, 9)
    t["terminal_top"] = top

    e = blank()                                   # east: deck z 5..11 -> u 5..11, housing z 8..11 -> u 5..8
    panel(e, 5, 14, 11, 16, bevel=False)
    panel(e, 5, 4, 8, 14, body=G1)
    rect(e, 8, 13, 10, 14, K4)                    # keyboard plate end (z 6..8)
    t["terminal_east"] = e
    t["terminal_west"] = mirrored(e)

    b = blank()
    panel(b, 2, 4, 14, 16)
    vent_row(b, 4, 12, 6)
    vent_row(b, 4, 12, 8)
    socket(b, 7, 10)
    rect(b, 2, 14, 14, 15, K1)
    t["terminal_back"] = b

    bottom = blank()
    panel(bottom, 2, 5, 14, 11, body=G1, bevel=False)
    for u, v in ((3, 6), (12, 6), (3, 9), (12, 9)):
        bottom.putpixel((u, v), G1)
    t["terminal_bottom"] = bottom
    return t


def terminal_elements(look):
    tex = {"north": "front", "south": "back", "east": "east", "west": "west", "up": "top", "down": "bottom"}
    out = [
        box("deck", [2, 0, 5], [14, 2, 11], tex),
        box("keyboard", [6, 2, 6], [13, 3, 8], tex, skip=("down",)),
        box("housing", [2, 2, 8], [14, 12, 11], tex, skip=("down",)),
    ]
    if look != "offline":
        u1, v1, u2, v2 = SCREEN_AREA
        out.append(glow("screen", "north", 8, u1, v1, u2, v2, "screen"))
        out.append(led_at("led_power", "ok", "north", 8, 12, 13, 13, 14))
    return out


# ---------------------------------------------------------------------------------------------
# Energy controls (third pass): a dark body in a bright metal rim, as the battery, and one part to
# grab. The moving part is its own list with a pivot, so a renderer can swing it (LEVER_PIVOTS);
# the block models leave it out (LeverRenderer draws `<device>_lever`), the item models show it at rest. A light behind glass repeats its position.
# ---------------------------------------------------------------------------------------------
LEVER_PIVOTS = {"circuit_breaker": [8, 6, 7], "power_switch": [8, 6, 7.5]}  # half a turn about x, outwards (LeverRenderer)


def rim(img, u1, v1, u2, v2):
    """Metal rim, 1 px: lit from above."""
    outline(img, u1, v1, u2, v2, K2)
    rect(img, u1, v1, u2, v1 + 1, K3)


def body_faces(prefix, u1, u2, z1, z2, front):
    """The six textures of an upright slab: dark sides with a metal front edge."""
    t = {prefix + "_front": front}
    e = blank()                                   # east: u = 16 - z, the front edge on the right
    rect(e, 16 - z2, 4, 16 - z1, 16, G2)
    rect(e, 16 - z1 - 1, 4, 16 - z1, 16, K2)
    rect(e, 16 - z2, 4, 16 - z1, 5, K3)
    t[prefix + "_east"], t[prefix + "_west"] = e, mirrored(e)
    b = blank()
    rect(b, u1, 4, u2, 16, G2)
    outline(b, u1, 4, u2, 16, G1)
    rect(b, 6, 7, 10, 13, G1)
    t[prefix + "_back"] = b
    top = blank()
    rect(top, u1, z1, u2, z2, G2)
    rect(top, u1, z1, u2, z1 + 1, K3)
    t[prefix + "_top"], t[prefix + "_bottom"] = top, ImageOps.flip(top)
    return t


SLAB = {"north": "front", "south": "back", "east": "east", "west": "west", "up": "top", "down": "bottom"}


def breaker_front(tripped):
    f = blank()
    rect(f, 4, 4, 12, 16, G2)
    rim(f, 4, 4, 12, 16)
    rect(f, 5, 5, 11, 7, SCREEN)                  # light window
    rect(f, 6, 7, 10, 14, G1)                     # lever slot plate
    rect(f, 7, 8, 9, 13, G0)
    for u in range(5, 11):                        # hazard foot
        for v in (14,):
            f.putpixel((u, v), HAZARD if (u // 2) % 2 == 0 else G0)
    px(f, [(5, 8), (10, 8), (5, 12), (10, 12)], K2)  # screws
    return f


def breaker_textures():
    return dict(body_faces("circuit_breaker", 4, 12, 7, 10, breaker_front(False)),
                circuit_breaker_front_tripped=breaker_front(True))


def breaker_lever():
    """Up (normal): a stem and a T grip."""
    return [solid("lever_stem", [7.25, 6, 6.25], [8.75, 8, 7.75], "k3"),
            solid("lever_grip", [6, 7.5, 6], [10, 9, 8], "amber"),
            solid("lever_shoulder", [6.5, 7, 6.25], [9.5, 7.5, 7.75], "k4", skip=("up",))]


def breaker_elements(tripped):
    colour = "fault" if tripped else "ok"
    return [
        box("enclosure", [4, 0, 8], [12, 12, 10], SLAB, skip=("north",)),
        box("rim_left", [4, 0, 7], [5, 12, 8], SLAB, skip=("south",)),
        box("rim_right", [11, 0, 7], [12, 12, 8], SLAB, skip=("south",)),
        box("rim_top", [5, 11, 7], [11, 12, 8], SLAB, skip=("south", "east", "west")),
        box("rim_bottom", [5, 0, 7], [11, 1, 8], SLAB, skip=("south", "east", "west")),
        box("panel", [5, 1, 7.6], [11, 11, 8], SLAB, skip=("south", "east", "west", "up", "down")),
        led_at("light", colour, "north", 7.6, 5.5, 5.4, 10.5, 6.6),
    ]


def switch_plate(closed):
    f = blank()
    rect(f, 2, 4, 14, 16, G2)
    rim(f, 2, 4, 14, 16)
    rect(f, 3, 5, 13, 6, G1)                      # shadow under the rim
    rect(f, 6, 5, 10, 15, G1)                     # the channel
    rect(f, 7, 6, 9, 14, SCREEN)
    px(f, [(3, 6), (12, 6), (3, 13), (12, 13)], K2)  # screws
    return f


def power_switch_textures():
    return dict(body_faces("power_switch", 2, 14, 8, 10, switch_plate(False)), power_switch_front_closed=switch_plate(True))


def switch_lever():
    """Up (closed): two arms from the bearings and the grip bar across."""
    return [solid("arm_left", [4, 5.5, 7], [5, 10, 8], "k4", skip=("up",)),
            solid("arm_right", [11, 5.5, 7], [12, 10, 8], "k4", skip=("up",)),
            solid("grip", [5, 9.5, 6.5], [11, 11, 8.5], "amber"),
            solid("grip_end_left", [4, 9.25, 6.5], [5, 11.25, 8.5], "k3"),
            solid("grip_end_right", [11, 9.25, 6.5], [12, 11.25, 8.5], "k3")]


def power_switch_elements(closed):
    out = [
        box("back", [2, 0, 9], [14, 12, 10], SLAB, skip=("north",)),
        box("rim_left", [2, 0, 8], [3, 12, 9], SLAB, skip=("south",)),
        box("rim_right", [13, 0, 8], [14, 12, 9], SLAB, skip=("south",)),
        box("rim_top", [3, 11, 8], [13, 12, 9], SLAB, skip=("south", "east", "west")),
        box("rim_bottom", [3, 0, 8], [13, 1, 9], SLAB, skip=("south", "east", "west")),
        box("panel", [3, 1, 8.6], [13, 11, 9], SLAB, skip=("south", "east", "west", "up", "down")),
        solid("bearing_left", [3.5, 5, 7.25], [5.5, 7, 8.6], "g3", skip=("south",)),
        solid("bearing_right", [10.5, 5, 7.25], [12.5, 7, 8.6], "g3", skip=("south",)),
    ]
    if closed:  # the line through the channel is whole; open: two dark ends with a gap
        out.append(led_at("line", "ok", "north", 8.6, 7.25, 6, 8.75, 14))
    else:
        out += [led_at("line_top", "off", "north", 8.6, 7.25, 6, 8.75, 8.5, light=0),
                led_at("line_bottom", "fault", "north", 8.6, 7.25, 11.5, 8.75, 14)]
    return out


# ---------------------------------------------------------------------------------------------
# Models, item models, block states
# ---------------------------------------------------------------------------------------------


def model(device, elements, textures, particle):
    """textures: key -> file. Adds the shared parts and indicator textures when used."""
    used = {f["texture"] for e in elements for f in e["faces"].values()}
    tex = {k: v for k, v in textures.items() if k in used}
    if PARTS_TEXTURE in used:
        tex[PARTS_TEXTURE] = PARTS_TEXTURE
    if INDICATOR_TEXTURE in used:
        tex[INDICATOR_TEXTURE] = INDICATOR_TEXTURE
    missing = used - set(tex)
    if missing:
        raise ValueError(f"{device}: faces use undefined textures {missing}")
    # no ambient occlusion: it darkens the inset faces of small models (as on the laptop, M12.1)
    return dict(elements=elements, textures=tex, particle=particle, ao=False)


def device_textures(prefix, keys, ceiling=False):
    return {k: f"{prefix}_{k}{sfx(ceiling)}" for k in keys}


CEILING_MARKED = ("router", "network_switch", "access_point")  # devices whose ceiling model turns markings


def build():
    images = {}
    for t in (router_textures(False), router_textures(True), switch_textures(False), switch_textures(True), ap_textures(False),
              ap_textures(True), terminal_textures(), breaker_textures(), power_switch_textures()):
        images.update(t)
    images[PARTS_TEXTURE] = parts()

    six = ("front", "back", "east", "west", "top", "bottom")
    r, rc = device_textures("router", six), device_textures("router", six, True)
    s, sc = device_textures("network_switch", six), device_textures("network_switch", six, True)
    a = device_textures("access_point", ("front", "back", "edge"))
    ac = dict(a, front="access_point_front_ceiling")
    tm = device_textures("terminal", ("front", "back", "east", "west", "top", "bottom", "screen"))
    cb = device_textures("circuit_breaker", six)
    ps = device_textures("power_switch", six)
    floor = {  # name -> (device, floor model, ceiling model or None)
        "router": ("router", model("router", router_elements(True, False), r, "router_east"),
                   model("router", router_elements(True, True), rc, "router_east")),
        "router_off": ("router", model("router", router_elements(False, False), r, "router_east"),
                       model("router", router_elements(False, True), rc, "router_east")),
        "network_switch": ("network_switch", model("network_switch", switch_elements(True, False), s, "network_switch_back"),
                           model("network_switch", switch_elements(True, True), sc, "network_switch_back")),
        "network_switch_off": ("network_switch", model("network_switch", switch_elements(False, False), s, "network_switch_back"),
                               model("network_switch", switch_elements(False, True), sc, "network_switch_back")),
        "access_point": ("access_point", model("access_point", ap_elements(True, False), a, "access_point_back"),
                         model("access_point", ap_elements(True, True), ac, "access_point_back")),
        "access_point_off": ("access_point", model("access_point", ap_elements(False, False), a, "access_point_back"),
                             model("access_point", ap_elements(False, True), ac, "access_point_back")),
        "terminal_off": ("terminal", model("terminal", terminal_elements("offline"), tm, "terminal_back"), None),
        "terminal": ("terminal", model("terminal", terminal_elements("online"), tm, "terminal_back"), None),
        "terminal_on": ("terminal", model("terminal", terminal_elements("signal"), dict(tm, screen="terminal_screen_signal"),
                                          "terminal_back"), None),
        "circuit_breaker": ("circuit_breaker", model("circuit_breaker", breaker_elements(False), cb, "circuit_breaker_back"), None),
        "circuit_breaker_tripped": ("circuit_breaker", model("circuit_breaker", breaker_elements(True),
                                                             dict(cb, front="circuit_breaker_front_tripped"), "circuit_breaker_back"), None),
        "power_switch": ("power_switch", model("power_switch", power_switch_elements(False), ps, "power_switch_back"), None),
        "power_switch_on": ("power_switch", model("power_switch", power_switch_elements(True),
                                                  dict(ps, front="power_switch_front_closed"), "power_switch_back"), None),
    }
    models = {}
    for name, (device, m, ceiling) in floor.items():
        models[name] = m
        models[name + "_wall"] = dict(m, elements=translated(m["elements"], *wall_offset(device)))
        if ceiling:
            models[name + "_ceiling"] = ceiling
    # the levers, drawn by LeverRenderer, and the whole devices for the items
    models["circuit_breaker_lever"] = model("circuit_breaker", breaker_lever(), {}, PARTS_TEXTURE)
    models["power_switch_lever"] = model("power_switch", switch_lever(), {}, PARTS_TEXTURE)
    models["circuit_breaker_whole"] = model("circuit_breaker", breaker_elements(False) + breaker_lever(), cb, "circuit_breaker_back")
    models["power_switch_whole"] = model("power_switch", power_switch_elements(True) + switch_lever(),
                                         dict(ps, front="power_switch_front_closed"), "power_switch_back")
    return images, models


# Item models (M12.3): the block model, centred and scaled for each display. The block models are
# smaller than a block and stand on its floor, so vanilla's block/block transforms would show them
# small and low (in the hand mostly off-screen, back first). Each display scales the model to about
# the apparent size a full block has there and moves its centre to the middle; inventory and world
# displays turn it as block/block does, the hands turn its front toward the player.
ITEM_MODELS = {  # item -> (block model it shows, device whose box it fills)
    "router": ("router", "router"), "network_switch": ("network_switch", "network_switch"),
    "access_point": ("access_point", "access_point"), "terminal": ("terminal", "terminal"),
    "circuit_breaker": ("circuit_breaker_whole", "circuit_breaker"), "power_switch": ("power_switch_whole", "power_switch"),
    "presence_sensor": ("presence_sensor_active", "presence_sensor"),
}
DISPLAYS = {  # display -> (rotation, the scale vanilla gives a full block, cap)
    "gui": ([30, 225, 0], 0.625, 1.0),
    "ground": ([0, 0, 0], 0.25, 0.4),
    "fixed": ([0, 0, 0], 0.5, 0.75),
    # in the hands the front faces the player (vanilla's block turn shows a device's back and side)
    "thirdperson_righthand": ([75, 225, 0], 0.375, 0.5),
    "thirdperson_lefthand": ([75, 45, 0], 0.375, 0.5),
    "firstperson_righthand": ([0, 225, 0], 0.4, 0.5),
    "firstperson_lefthand": ([0, 45, 0], 0.4, 0.5),
}
DISPLAY_LIFT = {"ground": 3.0, "thirdperson_righthand": 2.5, "thirdperson_lefthand": 2.5,  # vanilla's own offsets
                "firstperson_righthand": 3.0, "firstperson_lefthand": 3.0}  # raised into view


def _rotate(v, rot):
    """JOML rotationXYZ: v' = Rx Ry Rz v (degrees)."""
    x, y, z = v
    ax, ay, az = (math.radians(a) for a in rot)
    x, y = x * math.cos(az) - y * math.sin(az), x * math.sin(az) + y * math.cos(az)
    x, z = x * math.cos(ay) + z * math.sin(ay), -x * math.sin(ay) + z * math.cos(ay)
    y, z = y * math.cos(ax) - z * math.sin(ax), y * math.sin(ax) + z * math.cos(ax)
    return x, y, z


def item_model(block_model, device):
    x1, y1, z1, x2, y2, z2 = FLOOR_BOX[device]
    size = max(x2 - x1, y2 - y1, z2 - z1)
    centre = ((x1 + x2) / 2 - 8, (y1 + y2) / 2 - 8, (z1 + z2) / 2 - 8)
    display = {}
    for name, (rot, full, cap) in DISPLAYS.items():
        scale = round(min(full * 16 / size, cap), 3)
        moved = _rotate(tuple(scale * c for c in centre), rot)
        translation = [round(-m, 2) + 0.0 for m in moved]
        translation[1] = round(translation[1] + DISPLAY_LIFT.get(name, 0.0), 2)
        display[name] = {"rotation": rot, "translation": [t if t != 0 else 0 for t in translation], "scale": [scale] * 3}
    return {"parent": "nextech:block/" + block_model, "display": display}


def write_items():
    (ASSETS / "models/item").mkdir(parents=True, exist_ok=True)
    for item, (block_model, device) in ITEM_MODELS.items():
        (ASSETS / "models/item" / (item + ".json")).write_text(json.dumps(item_model(block_model, device), indent=2) + "\n")
        (ASSETS / "items" / (item + ".json")).write_text(json.dumps(
            {"model": {"type": "minecraft:model", "model": "nextech:item/" + item}}, indent=2) + "\n")


def variants(states, model_of, ceiling_models):
    """states: list of dicts of the non-mount properties; model_of(props) -> floor model name."""
    out = {}
    for props in states:
        for mount in ("floor", "wall", "ceiling"):
            for facing in ("north", "east", "south", "west"):
                key = dict(props, face=mount, facing=facing)
                model = model_of(props)
                if mount == "wall":
                    entry = {"model": "nextech:block/" + model + "_wall"}
                    y = YAW[facing]
                elif mount == "ceiling":
                    entry = {"model": "nextech:block/" + model + ("_ceiling" if ceiling_models else ""), "x": 180}
                    y = (YAW[facing] + 180) % 360
                else:
                    entry = {"model": "nextech:block/" + model}
                    y = YAW[facing]
                if y:
                    entry["y"] = y
                out[",".join(f"{k}={v}" for k, v in sorted(key.items()))] = entry
    return out


def blockstate(name, states, model_of, mounts):
    v = variants(states, model_of, name in CEILING_MARKED)
    v = {k: e for k, e in v.items() if any(f"face={m}" in k.split(",") for m in mounts)}
    (ASSETS / "blockstates" / (name + ".json")).write_text(json.dumps({"variants": v}, indent=2) + "\n")


ALL = ("floor", "wall", "ceiling")
FLOOR_WALL = ("floor", "wall")
B = (False, True)


def main():
    images, models = build()
    all_images = dict(images)
    all_images[INDICATOR_TEXTURE] = indicators()
    write_textures(all_images)
    write_models(models, all_images)
    write_items()

    lower = lambda b: str(b).lower()
    for name in ("router", "network_switch", "access_point"):
        blockstate(name, [{"powered": lower(p)} for p in B], lambda s, n=name: n if s["powered"] == "true" else n + "_off", ALL)
    blockstate("terminal", [{"lit": lower(l), "online": lower(o)} for l in B for o in B],
               lambda s: "terminal_off" if s["online"] == "false" else ("terminal_on" if s["lit"] == "true" else "terminal"), FLOOR_WALL)
    blockstate("circuit_breaker", [{"tripped": lower(t)} for t in B],
               lambda s: "circuit_breaker_tripped" if s["tripped"] == "true" else "circuit_breaker", FLOOR_WALL)
    blockstate("power_switch", [{"closed": lower(c)} for c in B], lambda s: "power_switch_on" if s["closed"] == "true" else "power_switch",
               FLOOR_WALL)
    blockstate("presence_sensor", [{"active": lower(a), "present": lower(p)} for a in B for p in B],
               lambda s: "presence_sensor" if s["active"] == "false" else (
                   "presence_sensor_detecting" if s["present"] == "true" else "presence_sensor_active"), ALL)
    print("wrote", len(images), "textures,", len(models), "models,", len(ITEM_MODELS), "item models and 7 block states")


if __name__ == "__main__":
    main()
