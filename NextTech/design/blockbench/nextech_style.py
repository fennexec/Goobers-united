"""Shared NexTech visual style for the asset generators (docs/VISUAL_STYLE.md).

Holds what the device generators really share: the palette, a few material painters, the
indicator-light texture, and the helpers that turn one element list into both the Java block
model (resources) and the Blockbench source (design/blockbench/block). Device shapes and
artwork stay in each generate_<device>.py.

Needs Pillow. Textures are 16 x 16 px per block face (16 texels per block unit).
"""
import base64
import io
import json
import uuid
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "nextech-mod/src/main/resources/assets/nextech"
DESIGN = ROOT / "design/blockbench"

# ---------------------------------------------------------------------------------------------
# Palette. One graphite ramp for every casing, a few accents, shared status colours.
# ---------------------------------------------------------------------------------------------
G0 = (20, 21, 24, 255)    # outer edge, deepest shadow
G1 = (33, 35, 39, 255)    # recesses, seams, vents
G2 = (48, 51, 56, 255)    # dark body (plastic)
G3 = (64, 67, 73, 255)    # body (metal)
G4 = (88, 92, 99, 255)    # highlight bevel
BRUSH = (71, 74, 80, 255)  # second tone of brushed metal (between G3 and G4)

# Shaped-device ramp (M12.3): small mounted devices are seen smaller and have more edge per face than
# full blocks, so their casings sit higher on the graphite scale. Recesses, sockets and holes keep the
# dark steps (G0, G1), so depth reads by contrast. Laptop, server and battery keep G2-G4.
K1 = (46, 49, 55, 255)    # edge line and engraved marks on a shaped casing
K2 = (78, 82, 90, 255)    # recessed panel / shadow row
K3 = (108, 113, 122, 255)  # casing body
K3B = (118, 123, 132, 255)  # second tone of the brushed casing
K4 = (152, 158, 168, 255)  # highlight bevel, socket rims, light parts
HAZARD = (236, 200, 52, 255)  # safety yellow (hazard stripes and warning marks only)
PORT_LABEL = (52, 118, 112, 255)  # printed port numbers: muted teal, apart from the metal socket rims and the lit teal

SCREEN = (12, 18, 22, 255)       # unlit glass
SCREEN_GLARE = (34, 44, 50, 255)
SCREEN_LIT = (14, 34, 44, 255)   # lit display background

# category accents
CYAN = (64, 200, 232, 255)       # compute: screens, laptop marks
CYAN_HI = (160, 236, 250, 255)
TEAL = (38, 200, 160, 255)       # network: port and link lights
AMBER = (255, 166, 36, 255)      # energy: gauges, terminals
AMBER_HI = (255, 210, 120, 255)
VIOLET = (150, 144, 236, 255)    # communication (app icons only)
VIOLET_HI = (200, 196, 252, 255)
PALE = (172, 178, 188, 255)      # neutral symbols (files, settings) on a graphite tile
PALE_HI = (214, 218, 225, 255)

# status colours (identical on every device)
OK = (72, 220, 96, 255)          # green: OK / powered
WARN = (255, 166, 36, 255)       # amber: warning or activity
FAULT = (232, 64, 52, 255)       # red: fault
LED_OFF = (46, 48, 52, 255)      # dark grey: unlit indicator

# ---------------------------------------------------------------------------------------------
# Texture painting
# ---------------------------------------------------------------------------------------------


def canvas(fill=G3, size=16):
    return Image.new("RGBA", (size, size), fill)


def rect(img, x1, y1, x2, y2, c):
    """Fills x1 <= x < x2, y1 <= y < y2."""
    for x in range(max(0, x1), min(img.width, x2)):
        for y in range(max(0, y1), min(img.height, y2)):
            img.putpixel((x, y), c)


def px(img, points, c):
    for p in points:
        img.putpixel(p, c)


def frame(img, edge=G0, bevel=G4, shadow=None):
    """The family frame: 1 px dark outer edge, 1 px highlight bevel under the top edge."""
    w, h = img.size
    rect(img, 0, 0, w, 1, edge)
    rect(img, 0, h - 1, w, h, edge)
    rect(img, 0, 0, 1, h, edge)
    rect(img, w - 1, 0, w, h, edge)
    rect(img, 1, 1, w - 1, 2, bevel)
    if shadow:
        rect(img, 1, h - 2, w - 1, h - 1, shadow)
    return img


def brushed(img, x1, y1, x2, y2, a=G3, b=BRUSH):
    """Brushed metal: two tones in horizontal streaks (deterministic, no noise library)."""
    for y in range(y1, y2):
        for x in range(x1, x2):
            streak = (x * 7 + y * 13 + (x // 3) * 5) % 11
            img.putpixel((x, y), b if (y % 2 == 0 and streak < 6) or streak == 0 else a)
    return img


def plastic(img, x1, y1, x2, y2, body=G2, highlight=G3):
    """Plastic: flat body with one highlight row along the top."""
    rect(img, x1, y1, x2, y2, body)
    rect(img, x1, y1, x2, y1 + 1, highlight)
    return img


def seam_h(img, y, x1=1, x2=15, c=G1, light=G4):
    """A recessed horizontal seam: dark line with a highlight just below it."""
    rect(img, x1, y, x2, y + 1, c)
    if light and y + 1 < img.height - 1:
        rect(img, x1, y + 1, x2, y + 2, light)


def seam_v(img, x, y1=1, y2=15, c=G1):
    rect(img, x, y1, x + 1, y2, c)


def vents(img, x1, y1, x2, y2, step=2, c=G1):
    """Horizontal vent slots every `step` rows."""
    for y in range(y1, y2, step):
        rect(img, x1, y, x2, y + 1, c)


# ---------------------------------------------------------------------------------------------
# Indicator lights: one shared 16x16 swatch texture, 4x4 px cells. LED elements map into a
# cell's centre (2x2 px) with light_emission, so they glow without a renderer.
# ---------------------------------------------------------------------------------------------
INDICATOR_TEXTURE = "indicators"
INDICATOR_CELLS = {
    "ok": (0, 0, OK), "warn": (4, 0, WARN), "fault": (8, 0, FAULT), "teal": (12, 0, TEAL),
    "cyan": (0, 4, CYAN), "amber": (4, 4, AMBER), "amber_hi": (8, 4, AMBER_HI), "off": (12, 4, LED_OFF),
}


def indicators():
    img = canvas(G0)
    for x, y, c in INDICATOR_CELLS.values():
        rect(img, x, y, x + 4, y + 4, c)
    return img


def led_uv(colour):
    x, y, _ = INDICATOR_CELLS[colour]
    return [x + 1, y + 1, x + 3, y + 3]


# ---------------------------------------------------------------------------------------------
# Elements and models
# ---------------------------------------------------------------------------------------------


def face(tex, uv, cull=None, rotation=0):
    out = {"texture": tex, "uv": uv}
    if cull:
        out["cullface"] = cull
    if rotation:
        out["rotation"] = rotation
    return out


def element(name, frm, to, faces, rotation=None, light=0, shade=True):
    """rotation: {"angle": a, "axis": "x|y|z", "origin": [..]} with a in -45..45, steps of 22.5."""
    return {"name": name, "from": list(frm), "to": list(to), "faces": faces, "rotation": rotation,
            "light": light, "shade": shade}


def cube_faces(textures, cull=True, uvs=None):
    """Full-block faces: textures maps direction -> texture key (missing: skipped)."""
    out = {}
    for d, tex in textures.items():
        out[d] = face(tex, (uvs or {}).get(d, [0, 0, 16, 16]), d if cull else None)
    return out


LED_DEPTH = 0.05  # indicator protrusion in px: enough to avoid z-fighting, invisible as depth


def led(name, colour, face_dir, x1, y1, x2, y2, light=15):
    """An emissive indicator on a full-block face, given in that face's texture pixels (x right,
    y down as painted). It sits LED_DEPTH outside the face, culled with that face."""
    d = LED_DEPTH
    tex_x1, tex_x2 = x1, x2
    if face_dir == "north":   # texture x runs east->west (16-x)
        frm, to = [16 - tex_x2, 16 - y2, -d], [16 - tex_x1, 16 - y1, 0]
    elif face_dir == "south":
        frm, to = [tex_x1, 16 - y2, 16], [tex_x2, 16 - y1, 16 + d]
    elif face_dir == "west":
        frm, to = [-d, 16 - y2, tex_x1], [0, 16 - y1, tex_x2]
    elif face_dir == "east":
        frm, to = [16, 16 - y2, 16 - tex_x2], [16 + d, 16 - y1, 16 - tex_x1]
    elif face_dir == "up":    # texture y runs north->south
        frm, to = [tex_x1, 16, y1], [tex_x2, 16 + d, y2]
    else:
        raise ValueError(face_dir)
    return element(name, frm, to, {face_dir: face(INDICATOR_TEXTURE, led_uv(colour), face_dir)},
                   light=light, shade=False)


def java_model(elements, textures, particle, ambient_occlusion=True):
    """textures: key -> texture file name (block/<file>)."""
    out = {"parent": "minecraft:block/block"}
    if not ambient_occlusion:
        out["ambientocclusion"] = False
    out["textures"] = {"particle": "nextech:block/" + particle}
    for key in sorted(textures):
        out["textures"][key] = "nextech:block/" + textures[key]
    out["elements"] = []
    for e in elements:
        je = {"name": e["name"], "from": e["from"], "to": e["to"]}
        if e["rotation"]:
            je["rotation"] = e["rotation"]
        if not e["shade"]:
            je["shade"] = False
        if e["light"]:
            je["light_emission"] = e["light"]
        je["faces"] = {}
        for d, f in e["faces"].items():
            jf = {"uv": f["uv"], "texture": "#" + f["texture"]}
            if "rotation" in f:
                jf["rotation"] = f["rotation"]
            if "cullface" in f:
                jf["cullface"] = f["cullface"]
            je["faces"][d] = jf
        out["elements"].append(je)
    return out


def _png_bytes(img):
    buf = io.BytesIO()
    img.save(buf, "PNG")
    return buf.getvalue()


_NS = uuid.UUID("5b0c2f63-7d4e-4f0a-9a54-6e6578546563")


def bbmodel(name, elements, textures, images, particle, ambient_occlusion=True):
    """A Blockbench (Java Block/Item) project equal to java_model(...). images: file -> Image."""
    keys = sorted(textures)
    index = {k: i for i, k in enumerate(keys)}
    elems = []
    for e in elements:
        rot = [0, 0, 0]
        origin = [8, 8, 8]
        if e["rotation"]:
            rot["xyz".index(e["rotation"]["axis"])] = e["rotation"]["angle"]
            origin = e["rotation"]["origin"]
        elems.append({
            "name": e["name"], "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
            "allow_mirror_modeling": True, "from": e["from"], "to": e["to"], "autouv": 0, "color": 0,
            "shade": e["shade"], "rotation": rot, "origin": origin, "light_emission": e["light"],
            "faces": {d: {"uv": f["uv"], "texture": index[f["texture"]], **({"rotation": f["rotation"]} if "rotation" in f else {}),
                          **({"cullface": f["cullface"]} if "cullface" in f else {})}
                      for d, f in e["faces"].items()},
            "type": "cube", "uuid": str(uuid.uuid5(_NS, name + "/" + e["name"])),
        })
    texs = []
    for k in keys:
        file = textures[k]
        img = images[file]
        texs.append({
            "path": "", "name": file + ".png", "folder": "block", "namespace": "nextech", "id": str(index[k]),
            "width": img.width, "height": img.height, "uv_width": 16, "uv_height": 16, "particle": file == particle,
            "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop",
            "frame_order": "", "frame_interpolate": False, "visible": True, "internal": True, "saved": True,
            "uuid": str(uuid.uuid5(_NS, "tex/" + file)),
            "source": "data:image/png;base64," + base64.b64encode(_png_bytes(img)).decode(),
        })
    return {
        "meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
        "name": name, "parent": "block/block", "ambientocclusion": ambient_occlusion, "front_gui_light": False,
        "visible_box": [1, 1, 0], "variable_placeholders": "", "variable_placeholder_buttons": [],
        "resolution": {"width": 16, "height": 16}, "elements": elems,
        "outliner": [el["uuid"] for el in elems], "textures": texs,
    }


# ---------------------------------------------------------------------------------------------
# Shaped (non-full) devices (M12.3). A texture is painted as the face is seen from outside
# ("view coordinates": u to the right, v down), and every element samples it where it lies, so
# parts at different depths stay aligned with one picture. view_uv() is that projection; it is
# Minecraft's default UV for each direction.
# ---------------------------------------------------------------------------------------------
DIRECTIONS = ("north", "south", "east", "west", "up", "down")


def view_uv(direction, frm, to):
    (x1, y1, z1), (x2, y2, z2) = frm, to
    return {
        "north": [16 - x2, 16 - y2, 16 - x1, 16 - y1],
        "south": [x1, 16 - y2, x2, 16 - y1],
        "east": [16 - z2, 16 - y2, 16 - z1, 16 - y1],
        "west": [z1, 16 - y2, z2, 16 - y1],
        "up": [x1, z1, x2, z2],
        "down": [x1, 16 - z2, x2, 16 - z1],
    }[direction]


def boundary_cull(direction, frm, to):
    """The cullface of a face that lies on the block's boundary, else None."""
    (x1, y1, z1), (x2, y2, z2) = frm, to
    on = {"north": z1 == 0, "south": z2 == 16, "west": x1 == 0, "east": x2 == 16, "down": y1 == 0, "up": y2 == 16}[direction]
    return direction if on else None


def box(name, frm, to, textures, skip=(), parts=None, rotation=None, light=0, shade=True):
    """A cuboid whose faces sample their direction's view texture (textures: direction -> key).
    parts: direction -> (key, uv) for faces drawn from an explicit area instead (small parts).
    skip: directions left out (hidden faces)."""
    faces = {}
    for d in DIRECTIONS:
        if d in skip:
            continue
        if parts and d in parts:
            key, uv = parts[d]
        elif d in textures:
            key, uv = textures[d], view_uv(d, frm, to)
        else:
            continue
        cull = boundary_cull(d, frm, to)
        faces[d] = face(key, uv, cull)
    return element(name, frm, to, faces, rotation=rotation, light=light, shade=shade)


def solid(name, frm, to, swatch, skip=(), rotation=None):
    """A small part in one flat colour of the shared parts texture (PART_CELLS)."""
    uv = part_uv(swatch)
    return box(name, frm, to, {}, skip=skip, parts={d: (PARTS_TEXTURE, uv) for d in DIRECTIONS}, rotation=rotation)


def led_at(name, colour, direction, plane, u1, v1, u2, v2, light=15):
    """An emissive indicator on a face at any depth: plane is the face's coordinate (z of a north or
    south face, x of east/west, y of up), u/v the area in that direction's view coordinates. It
    sits LED_DEPTH outside the face, so it stays inside a collision box the face is inside of."""
    d = LED_DEPTH
    if direction == "north":
        frm, to = [16 - u2, 16 - v2, plane - d], [16 - u1, 16 - v1, plane]
    elif direction == "south":
        frm, to = [u1, 16 - v2, plane], [u2, 16 - v1, plane + d]
    elif direction == "east":
        frm, to = [plane, 16 - v2, 16 - u2], [plane + d, 16 - v1, 16 - u1]
    elif direction == "west":
        frm, to = [plane - d, 16 - v2, u1], [plane, 16 - v1, u2]
    elif direction == "up":
        frm, to = [u1, plane, v1], [u2, plane + d, v2]
    else:
        raise ValueError(direction)
    return element(name, frm, to, {direction: face(INDICATOR_TEXTURE, led_uv(colour))}, light=light, shade=False)


def glow(name, direction, plane, u1, v1, u2, v2, key, light=12):
    """An emissive panel (a lit screen): like led_at, but showing the area u1..u2 x v1..v2 of the
    texture key, which is painted in the same view coordinates."""
    e = led_at(name, "off", direction, plane, u1, v1, u2, v2, light)
    e["faces"] = {direction: face(key, [u1, v1, u2, v2])}
    return e


# Small parts: one shared texture of flat 4x4 swatches (a face maps to a swatch's centre).
PARTS_TEXTURE = "device_parts"
PART_CELLS = {
    "g0": (0, 0, G0), "g1": (4, 0, G1), "g2": (8, 0, G2), "g3": (12, 0, G3),
    "g4": (0, 4, G4), "brush": (4, 4, BRUSH), "pale": (8, 4, PALE), "red": (12, 4, FAULT),
    "green": (0, 8, OK), "amber": (4, 8, AMBER), "teal": (8, 8, TEAL), "led_off": (12, 8, LED_OFF),
    "k2": (0, 12, K2), "k3": (4, 12, K3), "k4": (8, 12, K4), "hazard": (12, 12, HAZARD),
}


def parts():
    img = canvas(G0)
    for x, y, c in PART_CELLS.values():
        rect(img, x, y, x + 4, y + 4, c)
    return img


def part_uv(swatch):
    x, y, _ = PART_CELLS[swatch]
    return [x + 1, y + 1, x + 3, y + 3]


# Port numbers: a 3 x 5 pixel font for the digits 0-5 (device port indices).
DIGITS = {
    "0": ("111", "101", "101", "101", "111"),
    "1": ("010", "110", "010", "010", "111"),
    "2": ("111", "001", "111", "100", "111"),
    "3": ("111", "001", "111", "001", "111"),
    "4": ("101", "101", "111", "001", "001"),
    "5": ("111", "100", "111", "001", "111"),
}


def digit_pixels(d, x, y, turned=False):
    """The lit pixels of digit d with its top-left corner at (x, y); turned = upside down."""
    rows = DIGITS[str(d)]
    out = []
    for j, row in enumerate(rows):
        for i, bit in enumerate(row):
            if bit == "1":
                out.append((x + 2 - i, y + 4 - j) if turned else (x + i, y + j))
    return out


def digit(img, d, x, y, c=PORT_LABEL, turned=False):
    px(img, digit_pixels(d, x, y, turned), c)


def socket(img, x, y, turned=False):
    """A network socket: a 2 x 2 px hole at (x, y) in a light 4 x 4 rim, the latch notch under the hole
    (above it when turned: the face is shown upside down)."""
    rect(img, x - 1, y - 1, x + 3, y + 3, K4)
    rect(img, x, y, x + 2, y + 2, G0)
    img.putpixel((x + 1, y - 1 if turned else y + 2), G1)


# Wall models are derived from floor models, so the two cannot drift apart (validate_assets.py
# checks the result). Faces keep their UVs: the picture moves with the part.

def _recull(e):
    out = dict(e)
    out["faces"] = {}
    for d, f in e["faces"].items():
        f = {k: v for k, v in f.items() if k != "cullface"}
        cull = boundary_cull(d, e["from"], e["to"])
        if cull:
            f["cullface"] = cull
        out["faces"][d] = f
    return out


def translated(elements, dx, dy, dz):
    """The floor model moved (a wall model whose shape is the floor shape moved)."""
    out = []
    for e in elements:
        m = dict(e)
        m["from"] = [e["from"][0] + dx, e["from"][1] + dy, e["from"][2] + dz]
        m["to"] = [e["to"][0] + dx, e["to"][1] + dy, e["to"][2] + dz]
        if e["rotation"]:
            o = e["rotation"]["origin"]
            m["rotation"] = dict(e["rotation"], origin=[o[0] + dx, o[1] + dy, o[2] + dz])
        out.append(_recull(m))
    return out


TIP_FACE = {"up": "north", "down": "south", "north": "down", "south": "up", "east": "east", "west": "west"}


def tipped(elements):
    """The floor model tipped forward onto its front, its base against the wall to the south:
    (x, y, z) -> (x, z, 16 - y). Elements must not be rotated."""
    out = []
    for e in elements:
        if e["rotation"]:
            raise ValueError("tipped() takes unrotated elements: " + e["name"])
        (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
        m = dict(e)
        m["from"], m["to"] = [x1, z1, 16 - y2], [x2, z2, 16 - y1]
        m["faces"] = {TIP_FACE[d]: f for d, f in e["faces"].items()}
        out.append(_recull(m))
    return out


# ---------------------------------------------------------------------------------------------
# Output
# ---------------------------------------------------------------------------------------------


def write_textures(images):
    """Writes block textures to the resources and their working copies to design/."""
    (ASSETS / "textures/block").mkdir(parents=True, exist_ok=True)
    (DESIGN / "textures").mkdir(parents=True, exist_ok=True)
    for name, img in images.items():
        img.save(ASSETS / "textures/block" / (name + ".png"))
        img.save(DESIGN / "textures" / (name + ".png"))


def write_models(models, images):
    """models: name -> dict(elements=, textures=, particle=, ao=)."""
    (ASSETS / "models/block").mkdir(parents=True, exist_ok=True)
    (DESIGN / "block").mkdir(parents=True, exist_ok=True)
    for name, m in models.items():
        ao = m.get("ao", True)
        (ASSETS / "models/block" / (name + ".json")).write_text(
            json.dumps(java_model(m["elements"], m["textures"], m["particle"], ao), indent=2) + "\n")
        (DESIGN / "block" / (name + ".bbmodel")).write_text(
            json.dumps(bbmodel(name, m["elements"], m["textures"], images, m["particle"], ao)) + "\n")


def write_device(images, models):
    """Writes a device's textures (plus the shared indicator texture) and models."""
    all_images = dict(images)
    all_images[INDICATOR_TEXTURE] = indicators()
    write_textures(all_images)
    write_models(models, all_images)
    print("wrote", len(images), "textures and", len(models), "models (+ shared indicators)")
