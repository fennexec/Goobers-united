#!/usr/bin/env python3
"""Checks NexTech's client assets (docs/ASSET_PIPELINE.md). Exit code 1 on any error.

    python3 design/blockbench/validate_assets.py          # check the resources as they are
    python3 design/blockbench/validate_assets.py --regen  # also re-run every generator and
                                                         # report files whose output changed

Checks:
- every model a blockstate or item definition names exists, and every parent/texture it uses;
- every "#key" texture variable a face uses is defined in the model or its parents;
- no unused model or texture under assets/nextech (unused = not reachable from a blockstate,
  an item definition, or another used model);
- names are snake_case, textures are PNG with a width of 16 and a height that is a multiple of 16
  (taller only with a .mcmeta animation);
- element coordinates lie within -16..32, rotations are 0 or +-22.5/45 about one axis,
  light_emission is 0..15;
- every generated texture's working copy in design/blockbench/textures equals the resource;
- every .bbmodel in design/blockbench/block belongs to an existing model or block;
- app icons (check_app_icons): AppIcons ids and textures/gui/sprites/app match one to one, every NexTech
  app's icon() is an AppIcons sprite, and no client code draws items as icons outside DesktopEntry.
- mounted devices (check_mounted, M12.3): every element of every model a mounted device's block state
  uses lies inside that mount's collision box, read from the DeviceMounting declarations in the Java
  source (floor and ceiling: the floor box; wall: the wall box); every wall model is its floor model
  moved (or, where the wall box is the floor box tipped onto the wall, tipped) with identical faces and
  UVs; every printed port number (generate_mounted_devices.PORT_LABELS) is the port the face really
  has (NetworkKind's wired interfaces, CableFace order, LevelCableWorld.wiredIndex) and is drawn in the
  texture; the port maps on the router and switch fronts have one cell per wired port, and the switch's
  physical socket cell is the front's own port. A `_ceiling` model (markings turned for hanging) has the
  floor model's elements, each either unchanged, moved to another element's place (a port map read the
  other way), or turned half around about the front's centre within the front 2 px (the switch's port
  band); its textures are the floor's or their `_ceiling` copies, and every port number in a `_ceiling`
  texture is turned the other way from the same number in the floor texture.
- shapes of machine parts, .obj (check_shape): textures exist, corners are there, size and number of faces;
- battery (check_battery): the block state names exactly the sprites BatteryModel.java takes.
"""
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "nextech-mod/src/main/resources/assets/nextech"
DESIGN = ROOT / "design/blockbench"
NAME = re.compile(r"^[a-z0-9_]+$")

SHAPE_FACES = 2000  # of one part: each costs memory for every machine that is seen

errors = []


def err(msg):
    errors.append(msg)


def model_path(ref):
    ns, path = ref.split(":", 1) if ":" in ref else ("minecraft", ref)
    return ns, path


def load_json(p):
    try:
        return json.loads(p.read_text())
    except (OSError, ValueError) as e:
        err(f"{p.relative_to(ROOT)}: unreadable JSON ({e})")
        return None


def models_in(node, out):
    """Collects "model" references from blockstates and item definitions (any nesting)."""
    if isinstance(node, dict):
        for k, v in node.items():
            if k in ("model", "base") and isinstance(v, str):
                out.add(v)
            else:
                models_in(v, out)
    elif isinstance(node, list):
        for v in node:
            models_in(v, out)


def check_elements(name, model):
    for e in model.get("elements", []):
        for c in e.get("from", []) + e.get("to", []):
            if not -16 <= c <= 32:
                err(f"model {name}: element {e.get('name', '?')} coordinate {c} outside -16..32")
        rot = e.get("rotation")
        if rot and rot.get("angle", 0) not in (0, 22.5, -22.5, 45, -45):
            err(f"model {name}: element rotation {rot.get('angle')} is not a 22.5-degree step")
        light = e.get("light_emission", 0)
        if not 0 <= light <= 15:
            err(f"model {name}: light_emission {light} outside 0..15")


def check_shape(name, path, used_textures):
    """A shape of a machine (Shape.java reads it): its textures, that every face has places and directions, that it is not too large."""
    count, faces = {"v": 0, "vt": 0, "vn": 0}, 0
    for number, line in enumerate(path.read_text().splitlines(), 1):
        word = line.split()
        if not word or word[0].startswith("#"):
            continue
        if word[0] in count:
            count[word[0]] += 1
            if word[0] == "v" and not all(-1 <= float(c) <= 6 for c in word[1:4]):
                err(f"shape {name}: line {number}: a place outside the largest machine")
        elif word[0] == "usemtl":
            tns, tpath = model_path(word[1].removesuffix("#glow"))
            if tns == "nextech":
                used_textures.add(tpath)
                if not (ASSETS / "textures" / (tpath + ".png")).exists():
                    err(f"shape {name}: missing texture {word[1]}")
        elif word[0] == "f":
            faces += 1
            for corner in word[1:]:
                a, b, c = (int(i) for i in corner.split("/"))
                if a > count["v"] or b > count["vt"] or c > count["vn"]:
                    err(f"shape {name}: line {number}: a corner that is not there")
    groups = [g for g in path.read_text().split("\ng ")[1:]]
    if len(groups) == 16 and all(g.startswith("p") for g in groups):  # a panel: one of its groups is seen at a time
        faces = max(g.count("\nf ") for g in groups)
    if not 0 < faces <= SHAPE_FACES:
        err(f"shape {name}: {faces} faces, at most {SHAPE_FACES}")


def main():
    used_models, used_textures = set(), set()
    roots = set()
    for kind in ("blockstates", "items"):
        for p in sorted((ASSETS / kind).glob("*.json")):
            if not NAME.match(p.stem):
                err(f"{kind}/{p.name}: not snake_case")
            data = load_json(p)
            if data is not None and custom_textures(data) is not None:
                if "nextech:machine_frame" in p.read_text():
                    roots.add(("nextech:machine_part/machine_frame", f"{kind}/{p.name}"))  # drawn by KitModels
                for tex in custom_textures(data).values():
                    tpath = model_path(tex)[1]
                    used_textures.add(tpath)
                    if not (ASSETS / "textures" / (tpath + ".png")).exists():
                        err(f"{kind}/{p.name}: missing texture {tex}")
            elif data is not None:
                refs = set()
                models_in(data, refs)
                if not refs:
                    err(f"{kind}/{p.name}: names no model")
                roots |= {(r, f"{kind}/{p.name}") for r in refs}

    # models the client draws itself (moving parts)
    source = ROOT / "nextech-mod/src/client/java/dev/nextech/client/MovingParts.java"
    roots |= {("nextech:block/" + n, source.name) for n in re.findall(r'= part\("(\w+)"\)', source.read_text())}

    roots |= {("nextech:machine_part/" + n, "KitModels") for n in ("wrench", "hammer", "torch", "hose", "wire", "seam", *(f"{w}_{s}" for w in ("bolt", "ring") for s in ("up", "down", "north", "south", "west", "east")))}  # tools and spots of who assembles

    # models of the machine kit: named by the build plans (KitModels loads the whole folder)
    for p in sorted((ROOT / "nextech-mod/src/main/resources/data/nextech/nextech/build_plan").glob("*.json")):
        refs = set()
        models_in(load_json(p), refs)
        roots |= {(r, f"build_plan/{p.name}") for r in refs}

    # walk models and parents
    pending = list(roots)
    variables = {}
    while pending:
        ref, source = pending.pop()
        ns, path = model_path(ref)
        if ns != "nextech":
            continue  # vanilla parents (block/block, cube_all, ...) come with the game
        if ref in used_models:
            continue
        p = ASSETS / "models" / (path + ".json")
        if path.startswith("machine_part/") and p.with_suffix(".obj").exists():
            used_models.add(ref)
            check_shape(ref, p.with_suffix(".obj"), used_textures)
            continue
        if not p.exists():
            err(f"{source}: missing model {ref}")
            continue
        used_models.add(ref)
        m = load_json(p)
        if m is None:
            continue
        check_elements(ref, m)
        for key, tex in m.get("textures", {}).items():
            if not tex.startswith("#"):
                tns, tpath = model_path(tex)
                if tns == "nextech":
                    used_textures.add(tpath)
                    if not (ASSETS / "textures" / (tpath + ".png")).exists():
                        err(f"model {ref}: missing texture {tex}")
        variables[ref] = m
        if "parent" in m:
            pending.append((m["parent"], f"model {ref}"))

    # face texture variables must resolve through the parent chain (nextech parents only;
    # a vanilla parent such as cube_all defines its own faces)
    for ref, m in variables.items():
        defined, chain, cur = set(), [], m
        while cur is not None:
            defined |= set(cur.get("textures", {}))
            chain.append(cur)
            parent = cur.get("parent")
            cur = variables.get(parent) if parent and model_path(parent)[0] == "nextech" else None
        for e in m.get("elements", []):
            for d, f in e.get("faces", {}).items():
                t = f.get("texture", "")
                if t.startswith("#") and t[1:] not in defined:
                    err(f"model {ref}: face {d} uses undefined texture variable {t}")

    # unused files
    for p in sorted(q for q in (ASSETS / "models").rglob("*") if q.suffix in (".json", ".obj")):
        rel = p.relative_to(ASSETS / "models").with_suffix("").as_posix()
        if not NAME.match(p.stem):
            err(f"models/{rel}: not snake_case")
        if "nextech:" + rel not in used_models:
            err(f"models/{rel}{p.suffix} is not used by any blockstate, item or model")
    used_textures |= check_app_icons()
    used_textures.add("block/stored_fluid")  # drawn by code (StoredFluid.texture)
    for p in sorted((ASSETS / "textures").rglob("*.png")):
        rel = p.relative_to(ASSETS / "textures").with_suffix("").as_posix()
        if not NAME.match(p.stem):
            err(f"textures/{rel}: not snake_case")
        if rel not in used_textures:
            err(f"textures/{rel}.png is not used by any model or app icon")
        with Image.open(p) as img:
            w, h = img.size
        animated = p.with_suffix(".png.mcmeta").exists()
        if w != 16 or h % 16 or (h != 16 and not animated):
            err(f"textures/{rel}.png is {w}x{h}: block and item textures are 16x16 (taller only when animated)")

    # design copies and Blockbench sources
    for p in sorted((DESIGN / "textures").glob("*.png")):
        asset = ASSETS / "textures/block" / p.name
        if not asset.exists():
            err(f"design/blockbench/textures/{p.name}: no matching resource texture (stale working copy)")
        elif p.read_bytes() != asset.read_bytes():
            err(f"design/blockbench/textures/{p.name} differs from the resource: re-run its generator")
    for p in sorted((DESIGN / "block").glob("*.bbmodel")):
        if ("nextech:block/" + p.stem) not in used_models and not (ASSETS / "blockstates" / (p.stem + ".json")).exists():
            err(f"design/blockbench/block/{p.name}: no model or block of that name (stale source)")

    print(f"{len(used_models)} models, {len(used_textures)} textures (incl. app icons) checked")


def check_app_icons():
    """Laptop OS app icons (M12.2): every id in AppIcons.java has its sprite, every sprite is listed there,
    every NexTech app returns an AppIcons constant, and the client draws items only as the fallback for
    other mods' apps (DesktopEntry). Returns the icon textures as used."""
    java = ROOT / "nextech-mod/src"
    icons_java = java / "main/java/dev/nextech/mod/laptop/AppIcons.java"
    ids = re.findall(r'public static final String \w+ = "nextech:(app/[a-z0-9_]+)";', icons_java.read_text())
    if not ids:
        err("AppIcons.java: no icon ids found")
    used = set()
    for path in ids:
        used.add("gui/sprites/" + path)
        if not (ASSETS / "textures/gui/sprites" / (path + ".png")).exists():
            err(f"AppIcons nextech:{path}: missing textures/gui/sprites/{path}.png")
    for p in sorted((ASSETS / "textures/gui/sprites/app").glob("*.png")):
        if "app/" + p.stem not in ids:
            err(f"textures/gui/sprites/app/{p.name} is not an AppIcons id")
    for p in sorted((java / "main/java/dev/nextech/mod/laptop").glob("*App.java")):
        if p.name in ("LaptopApp.java", "AddonApp.java"):
            continue  # the interface's default ("" = lettered tile) and other mods' apps, which bring their own icon
        m = re.search(r"String icon\(\)\s*\{\s*return ([^;]+);", p.read_text())
        if m and not m.group(1).startswith("AppIcons."):
            err(f"{p.name}: icon() returns {m.group(1)}, not an AppIcons sprite")
    for p in sorted((java / "client/java").rglob("*.java")):
        text = p.read_text()
        if p.name != "DesktopEntry.java" and "renderFakeItem" in text:
            err(f"{p.name}: draws an item; app and notification icons go through DesktopEntry")
        for m in re.finditer(r'DesktopEntry\.local\([^;]*?,\s*([^,)]+)\)', text):
            if not m.group(1).strip().startswith("AppIcons."):
                err(f"{p.name}: built-in app icon {m.group(1).strip()} is not an AppIcons sprite")
    return used


JAVA = ROOT / "nextech-mod/src/main/java/dev/nextech/mod"
MOUNTING_DECLARATIONS = {  # device -> (source file, constant name)
    "router": ("content/network/NetworkBlock.java", "ROUTER_MOUNTING"),
    "network_switch": ("content/network/NetworkBlock.java", "SWITCH_MOUNTING"),
    "access_point": ("content/network/NetworkBlock.java", "ACCESS_POINT_MOUNTING"),
    "terminal": ("content/network/TerminalBlock.java", "MOUNTING"),
    "circuit_breaker": ("content/energy/CircuitBreakerBlock.java", "MOUNTING"),
    "power_switch": ("content/energy/PowerSwitchBlock.java", "MOUNTING"),
    "presence_sensor": ("content/energy/PresenceSensorBlock.java", "MOUNTING"),
}


def boxes_of(text):
    return [tuple(float(v) for v in b.split(",")) for b in re.findall(r"\{([-\d.,\s]+)\}", text)]


def mounting_boxes(device):
    """(floor boxes, wall boxes) from the device's DeviceMounting declaration."""
    file, const = MOUNTING_DECLARATIONS[device]
    text = (JAVA / file).read_text()
    m = re.search(const + r"\s*=\s*new DeviceMounting\(DeviceMounting\.\w+,\s*new double\[\]\[\]\s*(\{.*?\}\})\s*,"
                  r"\s*new double\[\]\[\]\s*(\{.*?\}\})\s*\)", text, re.S)
    if not m:
        err(f"{file}: no DeviceMounting declaration {const} found")
        return [], []
    return boxes_of(m.group(1)), boxes_of(m.group(2))


def inside(frm, to, boxes):
    return any(all(b[i] <= frm[i] and to[i] <= b[i + 3] for i in range(3)) for b in boxes)


TIP_FACE = {"up": "north", "down": "south", "north": "down", "south": "up", "east": "east", "west": "west"}


def boundary(d, frm, to):
    return {"north": frm[2] == 0, "south": to[2] == 16, "west": frm[0] == 0, "east": to[0] == 16, "down": frm[1] == 0,
            "up": to[1] == 16}[d]


def derived(elements, transform):
    """The floor model's elements as the wall model must have them (independent of the generator)."""
    out = []
    for e in elements:
        e = json.loads(json.dumps(e))
        faces = e.get("faces", {})
        if transform[0] == "move":
            dx, dy, dz = transform[1]
            e["from"] = [e["from"][0] + dx, e["from"][1] + dy, e["from"][2] + dz]
            e["to"] = [e["to"][0] + dx, e["to"][1] + dy, e["to"][2] + dz]
            if "rotation" in e:
                o = e["rotation"]["origin"]
                e["rotation"]["origin"] = [o[0] + dx, o[1] + dy, o[2] + dz]
        else:
            (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
            e["from"], e["to"] = [x1, z1, 16 - y2], [x2, z2, 16 - y1]
            faces = {TIP_FACE[d]: f for d, f in faces.items()}
        for d, f in faces.items():
            f.pop("cullface", None)
            if boundary(d, e["from"], e["to"]):
                f["cullface"] = d
        e["faces"] = faces
        out.append(e)
    return out


def check_ceiling(device, variants, box):
    ceiling = {model_path(e["model"])[1] for k, e in variants["variants"].items() if "face=ceiling" in k.split(",")}
    for path in sorted(ceiling):
        if not path.endswith("_ceiling"):
            continue  # the floor model hung as it is
        floor = load_json(ASSETS / "models" / (path[:-8] + ".json"))
        hung = load_json(ASSETS / "models" / (path + ".json"))
        if floor is None or hung is None:
            continue
        for key, tex in hung.get("textures", {}).items():
            base = floor.get("textures", {}).get(key)
            if tex not in (base, (base or "") + "_ceiling"):
                err(f"model {path}: texture {key} = {tex} is neither {base} nor its _ceiling copy")
        fe = {e["name"]: e for e in floor.get("elements", [])}
        he = {e["name"]: e for e in hung.get("elements", [])}
        if set(fe) != set(he):
            err(f"model {path}: elements differ from {path[:-8]} ({sorted(set(fe) ^ set(he))})")
            continue
        cx, cy = (box[0] + box[3]) / 2, (box[1] + box[4]) / 2
        same = {(tuple(e["from"]), tuple(e["to"])) for e in fe.values()}
        turned = {((2 * cx - e["to"][0], 2 * cy - e["to"][1], e["from"][2]), (2 * cx - e["from"][0], 2 * cy - e["from"][1], e["to"][2]))
                  for e in fe.values() if e["to"][2] <= box[2] + 2}
        for name, e in he.items():
            place = (tuple(e["from"]), tuple(e["to"]))
            if place not in same and place not in turned:
                err(f"model {path}: element {name} {e['from']}..{e['to']} is neither a part of {path[:-8]} nor one of its front parts "
                    "turned about the front's centre")


def check_mounted():
    sys.path.insert(0, str(DESIGN))
    import generate_mounted_devices as gen
    from nextech_style import PORT_LABEL, digit_pixels
    gen.PORT_LABELS.clear()
    gen.build()

    for device in MOUNTING_DECLARATIONS:
        floor_boxes, wall_boxes = mounting_boxes(device)
        if not floor_boxes or not wall_boxes:
            continue
        variants = load_json(ASSETS / "blockstates" / (device + ".json"))
        if variants is None:
            continue
        floor_models, wall_models = set(), set()
        for key, entry in variants["variants"].items():
            ref = entry["model"]
            (wall_models if "face=wall" in key.split(",") else floor_models).add(model_path(ref)[1])
        for path, boxes in [(p, floor_boxes) for p in sorted(floor_models)] + [(p, wall_boxes) for p in sorted(wall_models)]:
            m = load_json(ASSETS / "models" / (path + ".json"))
            for e in (m or {}).get("elements", []):
                if not inside(e["from"], e["to"], boxes):
                    err(f"model {path}: element {e.get('name', '?')} {e['from']}..{e['to']} leaves the collision box {boxes} "
                        f"({MOUNTING_DECLARATIONS[device][0]})")
        # the wall model is the floor model, moved or tipped onto the wall
        fb, wb = floor_boxes[0], wall_boxes[0]
        move = (0, 2, 16 - fb[5])
        if len(floor_boxes) == len(wall_boxes) == 1 and all(fb[i] + move[i % 3] == wb[i] for i in range(6)):
            transform = ("move", move)
        elif len(floor_boxes) == len(wall_boxes) == 1 and (fb[0], fb[2], 16 - fb[4], fb[3], fb[5], 16 - fb[1]) == wb:
            transform = ("tip", None)
        else:
            err(f"{device}: the wall box {wall_boxes} is neither the floor box {floor_boxes} moved onto the wall nor tipped")
            continue
        check_ceiling(device, variants, fb)
        for path in sorted(wall_models):
            if not path.endswith("_wall"):
                err(f"{device}: wall variant uses {path}, not a _wall model")
                continue
            floor = load_json(ASSETS / "models" / (path[:-5] + ".json"))
            wall = load_json(ASSETS / "models" / (path + ".json"))
            if floor is None or wall is None:
                continue
            if wall.get("textures") != floor.get("textures"):
                err(f"model {path}: textures differ from {path[:-5]}")
            if wall.get("elements") != derived(floor.get("elements", []), transform):
                err(f"model {path}: is not {path[:-5]} {'moved by ' + str(transform[1]) if transform[0] == 'move' else 'tipped'} "
                    "onto the wall (re-run its generator; never edit a wall model)")

    # printed port numbers
    faces = re.findall(r"^\s*(DOWN|UP|NORTH|SOUTH|WEST|EAST)\(", (ROOT / "nextech-core/src/main/java/dev/nextech/core/network/cable/"
                                                                   "CableFace.java").read_text(), re.M)
    kinds = (JAVA / "content/network/NetworkKind.java").read_text()

    def wired_ports(device):
        m = re.search(r'\w+\("' + device + r'",\s*NetworkRole\.\w+,\s*\d+,\s*List\.of\((.*?)\)\)', kinds, re.S)
        if not m:
            err(f"NetworkKind.java: no kind {device}")
            return []
        specs = re.findall(r"InterfaceSpec\.(\w+)\(", m.group(1))
        return [i for i, s in enumerate(specs) if s == "wired"]

    def port_at(device, face):
        wired = wired_ports(device)
        return wired[faces.index(face.upper()) % len(wired)] if wired else None

    for tex, u, v, d, device, face, turned in gen.PORT_LABELS:
        expected = port_at(device, face)
        if d != expected:
            err(f"{tex}: prints port {d} on the {face} face of the {device}, whose port there is {expected}")
        with Image.open(ASSETS / "textures/block" / (tex + ".png")) as img:
            img = img.convert("RGBA")
            if any(img.getpixel(p) != PORT_LABEL for p in digit_pixels(d, u, v, turned)):
                err(f"{tex}: port number {d} at ({u}, {v}) is not drawn as PORT_LABELS says")
    for device, cells in (("router", gen.ROUTER_MAP), ("network_switch", gen.SWITCH_CELLS)):
        if len(cells) != len(wired_ports(device)):
            err(f"{device}: the front's port map has {len(cells)} cells for {len(wired_ports(device))} wired ports")
    if gen.PORT_OF_FACE != {f.lower(): port_at("router", f) for f in faces}:
        err(f"generate_mounted_devices.PORT_OF_FACE {gen.PORT_OF_FACE} is not the router's real port map")
    by_place = {(tex, u, v, d, device, face): turned for tex, u, v, d, device, face, turned in gen.PORT_LABELS}
    for (tex, u, v, d, device, face), turned in by_place.items():
        if tex.endswith("_ceiling"):
            floor_turned = by_place.get((tex[:-8], u, v, d, device, face))
            if floor_turned is None:
                err(f"{tex}: port number {d} has no counterpart in {tex[:-8]}")
            elif floor_turned == turned:
                err(f"{tex}: port number {d} is not turned the other way from {tex[:-8]} (it would read upside down when hanging)")
    labelled = {(device, face) for _, _, _, _, device, face, _ in gen.PORT_LABELS}
    for device in ("router", "network_switch"):
        if (device, "north") not in labelled and device == "router":
            err("router: the front socket carries no port number")


def custom_textures(state):
    """The textures of a block state whose only variant is a model of our own ("fabric:type"), else None."""
    model = state.get("variants", {}).get("") if isinstance(state, dict) else None
    if not isinstance(model, dict) or not model.get("fabric:type", "").startswith("nextech:"):
        return None
    return model["textures"] if "textures" in model else {"particle": model["particle"]}


def check_battery():
    """The battery's block state names exactly the sprites BatteryModel.java takes."""
    used = set(custom_textures(load_json(ASSETS / "blockstates/battery.json")) or {})
    java = (ROOT / "nextech-mod/src/client/java/dev/nextech/client/BatteryModel.java").read_text()
    wanted = set(re.findall(r'"(\w+)"', re.search(r"for \(String key : List\.of\(([^)]*)\)", java).group(1)))
    if used != wanted:
        err(f"blockstates/battery.json: textures {sorted(used)}, BatteryModel.java takes {sorted(wanted)}")


def snapshot():
    out = {}
    for base in (ASSETS, DESIGN / "block", DESIGN / "textures"):
        for p in base.rglob("*"):
            if p.is_file():
                out[p] = hashlib.sha256(p.read_bytes()).hexdigest()
    return out


def regen():
    before = snapshot()
    for script in sorted(DESIGN.glob("generate_*.py")):
        r = subprocess.run([sys.executable, str(script)], cwd=DESIGN, capture_output=True, text=True)
        if r.returncode != 0:
            err(f"{script.name} failed: {r.stderr.strip()}")
    after = snapshot()
    changed = sorted(str(p.relative_to(ROOT)) for p in set(before) | set(after) if before.get(p) != after.get(p))
    for c in changed:
        err(f"regeneration changed: {c}")


if __name__ == "__main__":
    if "--regen" in sys.argv:
        regen()
    main()
    check_mounted()
    check_battery()
    for e in errors:
        print("ERROR", e)
    print("OK" if not errors else f"{len(errors)} error(s)")
    sys.exit(1 if errors else 0)
