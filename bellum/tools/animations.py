"""The movements of the Corvus, as a Bedrock animation file that Blockbench opens. Run in the bellum folder: python3 tools/animations.py

Times in seconds. Positions in mm and rotations in degrees, both as in tools/geo.py, relative to how the gun is held. A hand's bone is its palm:
unturned, the forearm lies behind it along z. What a movement does to the magazine and the chamber happens on the server, at the times in Handling.java.
"""
import json
ASSETS = "src/main/resources/assets/bellum"

def bone(position=None, rotation=None):
    return {"position": position or {}, "rotation": rotation or {}}
O = (0, 0, 0)

# Where the left hand goes, from its place around the right one
SLIDE = (-12, 65, 26)         # around the serrations, from the left
SLIDE_TURN = (4, -24, 0)
POUCH = (-60, -290, 120)      # down at the belt, out of sight
UNDER = (3, -78, 32)         # under the magazine

def rack(at, back=0.13, length=36):
    """The left hand pulls the slide back and lets it go, beginning at a time. Returns the bones slide, left hand, root."""
    a = at
    slide = {a + 0.22: O, a + 0.22 + back: (0, 0, length), a + 0.30 + back: (0, 0, length), a + 0.345 + back: O}
    left = {a: O, a + 0.19: SLIDE, a + 0.22: SLIDE, a + 0.22 + back: (SLIDE[0], SLIDE[1], SLIDE[2] + length), a + 0.30 + back: (SLIDE[0], SLIDE[1], SLIDE[2] + length),
            a + 0.40 + back: (SLIDE[0] - 14, SLIDE[1] + 12, SLIDE[2] + length + 26), a + 0.62 + back: O}
    turn = {a: O, a + 0.19: SLIDE_TURN, a + 0.30 + back: SLIDE_TURN, a + 0.62 + back: O}
    root = {a: O, a + 0.18: (4, 9, 24), a + 0.22 + back: (4, 7, 34), a + 0.345 + back: (4, 11, 14), a + 0.62 + back: O}
    tilt = {a: O, a + 0.18: (9, 16, -20), a + 0.22 + back: (13, 18, -23), a + 0.345 + back: (5, 14, -18), a + 0.44 + back: (8, 13, -17), a + 0.62 + back: O}
    return slide, left, turn, root, tilt

def swap(drops, seated):
    """The magazine falls or is taken out, another one comes from the belt."""
    mag = {0.0: O, 0.30: O, 0.44: (0, -120, 32), 0.56: (0, -330, 90), 0.57: (-40, -330, 110), 0.86: (-24, -200, 74), seated - 0.13: (0, -112, 30), seated - 0.05: (0, -60, 16), seated: (0, 3, -1), seated + 0.05: O}
    magr = {0.0: O, 0.30: O, 0.56: (10, 0, 18), 0.57: (16, 24, -14), 0.86: (12, 14, -8), seated - 0.13: O}
    left = {0.0: O, 0.16: (-16, -26, 24), 0.50: POUCH, 0.60: POUCH, 0.86: (-22, -278, 106), seated - 0.13: (UNDER[0], UNDER[1] - 112, UNDER[2] + 30), seated - 0.05: (UNDER[0], UNDER[1] - 60, UNDER[2] + 16),
            seated: UNDER, seated + 0.10: (UNDER[0], UNDER[1] - 10, UNDER[2] + 3)}
    turn = {0.0: O, 0.16: (6, 8, 14), 0.50: (30, 10, 20), 0.86: (46, 12, 16), seated - 0.13: (58, -6, 6), seated: (58, -6, 6), seated + 0.10: (52, -6, 6)}
    root = {0.0: O, 0.22: (6, 14, 26), 0.34: (6, 20, 24), 0.60: (4, 12, 30), seated - 0.13: (4, 12, 32), seated: (4, 25, 26), seated + 0.12: (4, 14, 28)}
    tilt = {0.0: O, 0.22: (15, 12, -24), 0.34: (19, 10, -30), 0.60: (17, 15, -21), seated - 0.13: (18, 15, -22), seated: (24, 15, -23), seated + 0.12: (17, 14, -20)}
    return mag, magr, left, turn, root, tilt

def head(keys):
    """What the eyes do: they look at the hands and feel a push."""
    return bone({}, keys)

def with_magazine(mag, magr):
    return {"magazine": bone(mag, magr)}

def reload():  # a round is in the chamber
    mag, magr, left, turn, root, tilt = swap(True, 1.14)
    left.update({1.52: O}); turn.update({1.52: O}); root.update({1.55: O}); tilt.update({1.40: (6, 5, -8), 1.60: O})
    return 1.65, {**with_magazine(mag, magr), "left_hand": bone(left, turn), "root": bone(root, tilt), "camera": head({0.0: O, 0.26: (0.5, 0.9, 0.9), 0.60: (1.5, 1.2, 1.3), 1.06: (1.2, 0.8, 0.9), 1.15: (-0.5, 0.6, 0.2), 1.24: (0.5, 0.5, 0.6), 1.60: O})}

def reload_empty():  # the slide is open and closes as its stop is pressed
    mag, magr, left, turn, root, tilt = swap(True, 1.14)
    stop = (-7, 42, 0)
    left.update({1.40: stop, 1.50: (stop[0] + 3, stop[1] - 3, stop[2]), 1.60: stop, 1.86: O}); turn.update({1.40: (8, 6, -12), 1.60: (8, 6, -12), 1.86: O})
    root.update({1.42: (3, 10, 22), 1.51: (3, 9, 21), 1.57: (2, 13, 8), 1.88: O}); tilt.update({1.42: (11, 12, -15), 1.51: (12, 12, -16), 1.57: (3, 9, -12), 1.68: (7, 7, -8), 1.90: O})
    return 1.95, {**with_magazine(mag, magr), "slide": bone({0.0: O, 1.51: O, 1.555: (0, 0, -36)}), "left_hand": bone(left, turn), "root": bone(root, tilt), "camera": head({0.0: O, 0.26: (0.5, 0.9, 0.9), 0.60: (1.5, 1.2, 1.3), 1.06: (1.2, 0.8, 0.9), 1.15: (-0.5, 0.6, 0.2), 1.24: (0.5, 0.5, 0.6), 1.50: (0.3, 0.3, 0.4), 1.57: (-0.4, 0.1, -0.3), 1.90: O})}

def unload():  # caught, looked at and put away
    mag, magr, left, turn, root, tilt = swap(True, 1.14)
    keep = lambda keys, end: {**{a: v for a, v in keys.items() if a <= 0.60}, end: O}
    root, tilt = keep(root, 1.2), keep(tilt, 1.2)
    return 1.2, {"magazine": bone({a: v for a, v in mag.items() if a <= 0.56}, {a: v for a, v in magr.items() if a <= 0.56}), "left_hand": bone(keep(left, 1.1), keep(turn, 1.1)), "root": bone(root, tilt), "camera": head({0.0: O, 0.30: (0.6, 0.8, 0.8), 0.60: (1.2, 0.8, 0.8), 1.15: O})}

def racked():
    slide, left, turn, root, tilt = rack(0.0)
    return 0.85, {"slide": bone(slide), "left_hand": bone(left, turn), "root": bone(root, tilt), "camera": head({0.0: O, 0.20: (0.2, 0.4, -0.5), 0.35: (0.5, 0.7, -1.1), 0.48: (-0.4, 0.2, 0.5), 0.80: O})}

LOOK, LOOK_TILT = (-52, 0, 0), (47, 39, 34)  # the muzzle turned inwards and the opening to the eyes
PULL = (10, -30, -10)        # so the arm comes from below
WAITS = (-60, -150, 60)      # the left hand, low and out of the way

def clear_stuck():  # the case stands in the opening: looked at, one pull that does not do it, and a hard one
    S = lambda back: (SLIDE[0] - 2, SLIDE[1] - 4, SLIDE[2] + back)
    slide = {0.0: O, 0.55: (0, 0, 12), 0.62: (0, 0, 22), 0.68: (0, 0, 13), 0.80: (0, 0, 36), 1.02: (0, 0, 36), 1.065: O}
    left = {0.0: O, 0.16: WAITS, 0.30: WAITS, 0.50: S(12), 0.55: S(12), 0.62: S(22), 0.68: S(13), 0.80: S(36), 1.02: S(36), 1.12: (SLIDE[0] - 24, SLIDE[1] - 10, SLIDE[2] + 56), 1.40: O}
    turn = {0.0: O, 0.30: (10, -6, 6), 0.50: PULL, 1.02: PULL, 1.40: O}
    root = {0.0: O, 0.22: LOOK, 0.45: (-54, 2, -2), 0.62: (-46, -4, 6), 0.68: (-52, 1, -2), 0.80: (-42, -8, 8), 0.88: (-44, 2, 4), 0.96: (-42, -6, 8), 1.065: (-46, 4, -8), 1.45: O}
    tilt = {0.0: O, 0.22: LOOK_TILT, 0.45: (49, 40, 36), 0.62: (43, 36, 30), 0.68: (48, 40, 35), 0.80: (36, 38, 12), 0.88: (32, 36, 0), 0.96: (35, 38, 10), 1.065: (28, 26, 14), 1.45: O}
    return 1.45, {"slide": bone(slide), "left_hand": bone(left, turn), "root": bone(root, tilt),
                  "camera": head({0.0: O, 0.22: (1.0, 0.9, 0.6), 0.62: (1.3, 0.9, 0.9), 0.68: (0.9, 0.8, 0.5), 0.81: (1.5, 0.9, -0.6), 0.90: (1.0, 0.8, -1.1), 1.07: (-0.4, 0.2, 0.3), 1.42: O})}

def clear_feed():  # a round presses against the barrel: only without the magazine it gets loose
    mag, magr, left, turn, root, tilt = swap(True, 1.14)
    wait = 0.76  # the slide is pulled in between
    later = lambda keys: {**{a: v for a, v in keys.items() if a <= 0.57}, **{a + wait: v for a, v in keys.items() if a >= 0.57}}
    S = lambda back: (SLIDE[0] - 2, SLIDE[1] - 4, SLIDE[2] + back)
    mag, magr, left, turn, root, tilt = (later(k) for k in (mag, magr, left, turn, root, tilt))
    for keys in (left, turn, root, tilt): keys.pop(0.60 + wait, None)
    left.update({0.82: S(20), 0.86: S(20), 0.95: S(36), 1.04: S(36), 1.14: (SLIDE[0] - 14, SLIDE[1] + 8, SLIDE[2] + 58), 1.38: POUCH})
    turn.update({0.82: PULL, 1.04: PULL, 1.38: (30, 10, 20)})
    root.update({0.80: (-50, 0, 0), 0.86: (-50, 1, -2), 0.95: (-42, -7, 8), 1.06: (-46, 0, 2), 1.38: (4, 12, 30)})
    tilt.update({0.80: (46, 38, 32), 0.86: (47, 39, 33), 0.95: (38, 37, 16), 1.06: (42, 37, 22), 1.38: (17, 15, -21)})
    stop, a = (-7, 42, 0), wait
    left.update({1.40 + a: stop, 1.50 + a: (stop[0] + 3, stop[1] - 3, stop[2]), 1.60 + a: stop, 1.86 + a: O}); turn.update({1.40 + a: (8, 6, -12), 1.60 + a: (8, 6, -12), 1.86 + a: O})
    root.update({1.42 + a: (3, 10, 22), 1.51 + a: (3, 9, 21), 1.57 + a: (2, 13, 8), 1.88 + a: O}); tilt.update({1.42 + a: (11, 12, -15), 1.51 + a: (12, 12, -16), 1.57 + a: (3, 9, -12), 1.68 + a: (7, 7, -8), 1.90 + a: O})
    slide = {0.0: O, 0.85: O, 0.86: (0, 0, 20), 0.95: (0, 0, 36), 1.90: (0, 0, 36), 2.00: O, 1.51 + a: O, 1.555 + a: (0, 0, -36)}  # from 0.95 on the gun itself holds it open
    eyes = {0.0: O, 0.26: (0.5, 0.9, 0.9), 0.55: (1.3, 1.0, 1.1), 0.86: (0.6, 0.7, -0.4), 0.96: (1.0, 0.9, -1.1), 1.38: (1.5, 1.2, 1.2), 1.82: (1.2, 0.8, 0.9), 1.91: (-0.5, 0.6, 0.2), 2.00: (0.5, 0.5, 0.6), 2.33: (-0.4, 0.1, -0.3), 2.66: O}
    look = 0.36  # first of all
    moved = lambda keys: {a + look if a > 0 else 0.0: v for a, v in keys.items()}
    mag, magr, left, turn, root, tilt, slide, eyes = (moved(k) for k in (mag, magr, left, turn, root, tilt, slide, eyes))
    left.update({0.16: WAITS, 0.34: WAITS}); turn.update({0.34: (8, 0, 8)})
    root.update({0.20: LOOK, 0.38: (-54, 2, -2)}); tilt.update({0.20: LOOK_TILT, 0.38: (49, 40, 36)}); eyes.update({0.20: (1.0, 0.5, 0.6), 0.36: (1.1, 0.5, 0.7)})
    return 2.7 + look, {**with_magazine(mag, magr), "slide": bone(slide), "left_hand": bone(left, turn), "root": bone(root, tilt), "camera": head(eyes)}

def check():  # half out and looked at, then the slide a little back
    mag = {0.0: O, 0.34: O, 0.56: (0, -62, 16.6), 1.16: (0, -62, 16.6), 1.36: (0, 2, 0), 1.42: O}
    left = {0.0: O, 0.30: UNDER, 0.34: UNDER, 0.56: (UNDER[0], UNDER[1] - 62, UNDER[2] + 16.6), 1.16: (UNDER[0], UNDER[1] - 62, UNDER[2] + 16.6), 1.36: (UNDER[0], UNDER[1] + 2, UNDER[2]), 1.44: UNDER,
            1.70: SLIDE, 1.76: SLIDE, 1.88: (SLIDE[0], SLIDE[1], SLIDE[2] + 13), 2.18: (SLIDE[0], SLIDE[1], SLIDE[2] + 13), 2.28: SLIDE, 2.62: O}
    turn = {0.0: O, 0.30: (58, -6, 6), 1.44: (58, -6, 6), 1.70: SLIDE_TURN, 2.28: SLIDE_TURN, 2.62: O}
    root = {0.0: O, 0.34: (-2, 26, 40), 0.60: (-10, 48, 52), 1.16: (-10, 50, 52), 1.42: (-4, 34, 44), 1.76: (-10, 14, 10), 2.18: (-10, 16, 10), 2.65: O}
    tilt = {0.0: O, 0.34: (16, 18, -28), 0.60: (24, 34, -46), 0.90: (25, 36, -48), 1.16: (24, 34, -46), 1.42: (18, 20, -26), 1.76: (8, 16, 16), 2.18: (9, 18, 18), 2.65: O}
    slide = {0.0: O, 1.76: O, 1.88: (0, 0, 13), 2.18: (0, 0, 13), 2.28: O}
    return 2.7, {**with_magazine(mag, {}), "slide": bone(slide), "left_hand": bone(left, turn), "root": bone(root, tilt), "camera": head({0.0: O, 0.60: (0.8, 1.6, 1.6), 1.16: (1.0, 1.8, 1.8), 1.42: (-0.2, 0.8, 0.6), 1.88: (0.9, 0.9, 1.2), 2.18: (1.0, 1.0, 1.3), 2.65: O})}

def draw():  # up from the hip, a little too far, and still; the other hand comes to it
    left = {0.0: (-50, -190, 90), 0.20: (-34, -96, 44), 0.38: (-3, -6, 6), 0.46: (1, 1, 0), 0.56: O}
    return 0.62, {"root": bone({0.0: (30, -230, 90), 0.14: (18, -96, 40), 0.30: (3, 12, -14), 0.44: (-1, -4, 3), 0.62: O}, {0.0: (-64, 30, -26), 0.14: (-26, 18, -16), 0.30: (6, -3, 3), 0.44: (-1.6, 0.6, -0.8), 0.62: O}),
                  "left_hand": bone(left, {0.0: (30, 20, 20), 0.38: (3, 2, 2), 0.56: O}), "camera": head({0.0: O, 0.14: (0.5, 0, 0.5), 0.30: (-0.4, 0, -0.3), 0.55: O})}

def safety():
    return 0.32, {"root": bone({0.0: O, 0.12: (1, -2, 2), 0.32: O}, {0.0: O, 0.10: (-1.5, 1, 5), 0.18: (1, 0, 3), 0.32: O})}

def dry():
    return 0.2, {"root": bone({}, {0.0: O, 0.05: (-0.8, 0.2, 0), 0.2: O})}

def written(made):
    out = {}
    for name, (length, bones) in made.items():
        b = {}
        for bone_name, tracks in bones.items():
            t = {}
            for kind, keys in tracks.items():
                if not keys: continue
                hard = bone_name in ("slide",)
                t[kind] = {f"{at:.3f}": ([round(v, 3) + 0 for v in flipped(kind, value)] if hard else {"post": [round(v, 3) + 0 for v in flipped(kind, value)], "lerp_mode": "catmullrom"})
                           for at, value in sorted(keys.items())}
            if t: b[bone_name] = t
        out[f"animation.corvus.{name}"] = {"animation_length": length, "bones": b}
    return {"format_version": "1.8.0", "animations": out}

def flipped(kind, v):  # Bedrock's x points the other way
    return (-v[0], v[1], v[2]) if kind == "position" else (-v[0], -v[1], v[2])

if __name__ == "__main__":
    with open(f"{ASSETS}/geo/corvus.animation.json", "w") as f:
        json.dump(written({"reload": reload(), "reload_empty": reload_empty(), "unload": unload(), "rack": racked(), "check": check(), "draw": draw(), "safety": safety(), "dry": dry(), "clear_stuck": clear_stuck(), "clear_feed": clear_feed()}), f, separators=(",", ":"))
