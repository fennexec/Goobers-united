#!/usr/bin/env python3
"""Where organs and bones are: writes data/malady/malady/anatomy/*.json.  python3 tools/anatomy.py
In pixels, 16 to a block: x to the body's own left, y up from the ground, z to where it looks. From the numbers x, y, z of Minecraft's models that is x, 24 - y, -z."""
import json, os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../src/main/resources/data/malady/malady/anatomy")
r = lambda v: [round(float(c), 2) for c in v]

def box(x, y, z):
    return {"from": r((x[0], y[0], z[0])), "to": r((x[1], y[1], z[1]))}

def part(name, b, inside=(), pivot=None, pitch=0, looks=False):
    p = {"part": name, "box": box(*b)}
    if pivot: p["pivot"] = r(pivot)
    if pitch: p["pitch"] = pitch
    if looks: p["looks"] = True
    if inside: p["inside"] = [{"organ": o, "box": box(*i)} for o, i in inside]
    return p

def both(right, left, x, y, z):
    """The same on both sides; x as on the left."""
    return [(right, ((-x[1], -x[0]), y, z)), (left, (x, y, z))]

def limb(name, x, y, z, artery=True, thin=0.7, pitch=0):
    """An arm or a leg. The artery is on the inner side of its upper half."""
    side = 1 if x[0] + x[1] > 0 else -1
    cx, cz, high = (x[0] + x[1]) / 2, (z[0] + z[1]) / 2, y[1] - y[0]
    inside = [("bone", ((cx - thin, cx + thin), (y[0] + high * .05, y[1] - high * .05), (cz - thin, cz + thin)))]
    if artery:
        thick = min(.35, (x[1] - x[0]) * .12)
        a = cx - side * (x[1] - x[0]) * .3
        inside.append(("artery", ((a - thick, a + thick), (y[0] + high * .5, y[1] - high * .05), (cz - thick, cz + thick))))
    return part(name, (x, y, z), inside, pivot=(cx, y[1] - (2 if y[0] and y[1] == 24 else 0), cz), pitch=pitch)

def human(body=2, head=8, arm=(4, 8), soft=True, arms=True, reach=0):
    """Someone upright. body: half its depth; soft: whether there is more in it than bones, brain and spine."""
    k = body / 2
    skull = [("skull", ((-3.6, 3.6), (25.5, 23.6 + head), (-3.6, 3.6))), ("spine", ((-.6, .6), (24, 27), (-1.8, -.6)))]
    chest = [("ribs", ((-3.6, 3.6), (16, 23.5), (-1.7 * k, 1.7 * k))), ("spine", ((-.6, .6), (12, 24), (-1.8 * k, -.6 * k)))]
    if soft is not None:
        skull.append(("brain", ((-2.8, 2.8), (27, 23 + head), (-3, 2.6))))
    if soft:
        skull += both("artery", "artery", (1, 1.9), (24, 25.5), (-.4, .8))
        chest += [("heart", ((-.7, 1.6), (18.5, 21), (-.2 * k, 1.4 * k))),
                  *both("right_lung", "left_lung", (.8, 3.3), (17, 22.8), (-1.4 * k, 1.4 * k)),
                  ("liver", ((-3.3, .6), (15, 17), (-.8 * k, 1.5 * k))), ("stomach", ((.6, 3), (15, 17), (-.6 * k, 1.4 * k))),
                  ("guts", ((-2.8, 2.8), (12, 15), (-.6 * k, 1.6 * k))),
                  *both("right_kidney", "left_kidney", (1, 2.4), (15, 16.8), (-1.6 * k, -.7 * k))]
    d = min(2, (arm[1] - arm[0]) / 2)
    parts = [part("head", ((-4, 4), (24, 24 + head), (-4, 4)), skull, pivot=(0, 24, 0), looks=True), part("torso", ((-4, 4), (12, 24), (-body, body)), chest, pivot=(0, 24, 0))]
    if arms:
        parts += [limb("right_arm", (-arm[1], -arm[0]), (12, 24), (-d, d), soft, pitch=reach), limb("left_arm", arm, (12, 24), (-d, d), soft, pitch=reach)]
    else: # crossed before the chest
        parts += [part("right_arm", ((-8, -1), (14.5, 21), (1, 6)), [("bone", ((-6.7, -5.3), (15, 20.5), (2.5, 3.9)))]), part("left_arm", ((1, 8), (14.5, 21), (1, 6)), [("bone", ((5.3, 6.7), (15, 20.5), (2.5, 3.9)))])]
    return parts + [limb("right_leg", (-2 - d, -2 + d), (0, 12), (-d, d), soft), limb("left_leg", (2 - d, 2 + d), (0, 12), (-d, d), soft)]

def beast(body, head, legs, neck=None, tilt=None, high=None):
    """Something on four legs. body, head: x, y, z; neck: (pivot, pitch) where the head is tilted; legs: half the distance of their middles, width, z of the hind and the front ones; tilt: (pivot, pitch) of a head without a neck; high: how high the legs go beside the body."""
    (x0, x1), (y0, y1), (z0, z1) = body
    w, h, l = (x1 - x0) / 2, y1 - y0, z1 - z0
    at = lambda x, y, z: ((x[0] * w, x[1] * w), (y0 + y[0] * h, y0 + y[1] * h), (z0 + z[0] * l, z0 + z[1] * l))
    inside = [("ribs", at((-.92, .92), (.08, .95), (.5, .95))), ("spine", at((-.1, .1), (.85, .97), (0, 1))), ("heart", at((-.35, .35), (.12, .45), (.74, .9)))]
    for organ, x, y, z in (("lung", (.1, .82), (.35, .84), (.66, .93)), ("kidney", (.14, .45), (.66, .84), (.34, .47))):
        inside += [("right_" + organ, at((-x[1], -x[0]), y, z)), ("left_" + organ, at(x, y, z))]
    inside += [("liver", at((-.75, .4), (.2, .68), (.54, .67))), ("stomach", at((-.1, .8), (.15, .62), (.42, .56))), ("guts", at((-.75, .75), (.1, .62), (.1, .44)))]
    (hx0, hx1), (hy0, hy1), (hz0, hz1) = head
    hw, hh, hl = (hx1 - hx0) / 2, hy1 - hy0, hz1 - hz0
    in_head = lambda x, y, z: ((x[0] * hw, x[1] * hw), (hy0 + y[0] * hh, hy0 + y[1] * hh), (hz0 + z[0] * hl, hz0 + z[1] * hl))
    skull = [("skull", in_head((-.9, .9), (.15, .95), (.05, .95))), ("brain", in_head((-.6, .6), (.45, .88), (.1, .6)))]
    parts = [part("torso", body, inside)]
    if neck:
        (pivot, pitch, (nx, ny, nz)) = neck
        parts += [part("head", head, skull, pivot, pitch, True),
                  part("head", (nx, ny, nz), [("spine", ((-.6, .6), ny, (nz[0] + .6, nz[0] + 1.8))), *both("artery", "artery", (.5, 1.1), ny, (nz[1] - 2.6, nz[1] - 1.6))], pivot, pitch, True)]
    else:
        pivot, pitch = tilt or ((0, (hy0 + hy1) / 2, hz0), 0)
        parts += [part("head", head, skull + both("artery", "artery", (.2 * hw, .45 * hw), (hy0 + .1 * hh, hy0 + .4 * hh), (hz0, hz0 + .12 * hl)), pivot, pitch, True)]
    middle, width, hind, front = legs
    for name, z in (("leg", hind), ("arm", front)):
        for side, s in (("right_", -1), ("left_", 1)):
            parts.append(limb(side + name, (s * middle - width / 2, s * middle + width / 2), (0, high or y0), (z - width / 2, z + width / 2), True, max(.3, width * .16)))
    return parts

def write(name, entities, parts, scale=1):
    data = {"entities": ["minecraft:" + e for e in entities]}
    if scale != 1: data["scale"] = scale
    data["parts"] = parts
    with open(f"{OUT}/{name}.json", "w") as f:
        # one line for each part and organ
        text = json.dumps(data, indent="\t")
        import re
        text = re.sub(r"\[\s+(-?[\d.]+),\s+(-?[\d.]+),\s+(-?[\d.]+)\s+\]", r"[\1, \2, \3]", text)
        text = re.sub(r"\{\s+(\"from\": \[[^\]]*\]),\s+(\"to\": \[[^\]]*\])\s+\}", r"{\1, \2}", text)
        text = re.sub(r"\{\s+(\"organ\": \"\w+\"),\s+(\"box\": \{[^}]*\})\s+\}", r"{\1, \2}", text)
        f.write(text + "\n")

def simple(name, b, inside=(), looks=False):
    """A part of something that is not like others. Organs as (name, x, y, z)."""
    (x, y, z) = b
    return part(name, b, [(o, i) for o, *i in inside], pivot=(0, (y[0] + y[1]) / 2, z[0]) if looks else None, looks=looks)

def without(parts, *names):
    return [p for p in parts if not any(n in p["part"] for n in names)]

os.makedirs(OUT, exist_ok=True)
write("player", ["player"], human(), 0.9375)
write("villager", ["villager", "wandering_trader", "witch", "evoker", "vindicator", "pillager", "illusioner"], human(body=3, head=10, arms=False), 0.9375)
write("piglin", ["piglin", "piglin_brute"], human())
write("zombie", ["zombie", "zombie_villager", "drowned", "zombified_piglin"], human(soft=False, reach=-90))
write("husk", ["husk"], human(soft=False, reach=-90), 1.0625)
write("skeleton", ["skeleton", "stray", "bogged"], human(soft=None, arm=(4, 6)))
write("wither_skeleton", ["wither_skeleton"], human(soft=None, arm=(4, 6)), 1.2)
write("cow", ["cow", "mooshroom"], beast(((-6, 6), (12, 22), (-10, 8)), ((-4, 4), (16, 24), (8, 14)), (4, 4, -7, 5)))
write("pig", ["pig"], beast(((-5, 5), (6, 14), (-8, 8)), ((-4, 4), (8, 16), (6, 14)), (3, 4, -7, 5)))
write("sheep", ["sheep"], beast(((-4, 4), (12, 18), (-8, 8)), ((-3, 3), (16, 22), (6, 14)), (3, 4, -7, 5)))
write("wolf", ["wolf"], beast(((-3.5, 3.5), (7, 13.5), (-9, 6)), ((-3, 3), (7.5, 13.5), (5, 10)), (1.5, 2, -7, 4)))
write("fox", ["fox"], beast(((-3, 3), (4.5, 10.5), (-9, 2)), ((-4, 4), (3.5, 9.5), (2, 8)), (2, 2, -7, 0)))
write("rabbit", ["rabbit"], beast(((-3, 3), (2, 8), (-8, 2)), ((-2.5, 2.5), (8, 12), (1, 6)), (3, 2, -5, 1)), 0.6)
write("chicken", ["chicken"], [p for p in beast(((-3.5, 3.5), (5, 11), (-4, 4)), ((-2, 2), (9, 15), (3, 6)), (1.5, 1.2, 0, 0)) if "arm" not in p["part"]])
HORSE = beast(((-5, 5), (11, 21), (-10, 12)), ((-3, 3), (26, 31), (7, 19)), (3, 4, -8, 9.9), neck=((0, 20, 12), 30, ((-2, 2), (14, 26), (7, 14))))
write("horse", ["horse", "zombie_horse"], HORSE, 1.1)
write("donkey", ["donkey"], HORSE, 0.87)
write("mule", ["mule"], HORSE, 0.92)
write("goat", ["goat"], beast(((-5, 5), (6, 18), (-9, 8)), ((-2.5, 2.5), (12, 21), (6, 14)), (2, 3, -5.5, 4.5)))
write("polar_bear", ["polar_bear"], beast(((-7, 7), (8, 19), (-13, 13)), ((-3.5, 3.5), (10, 17), (12, 21)), (4, 4, -8, 7)), 1.2)
write("llama", ["llama", "trader_llama"], beast(((-6, 6), (12, 22), (-10, 8)), ((-4, 4), (25, 33), (6, 15)), (3.5, 4, -6, 5), neck=((0, 17, 6), 0, ((-4, 4), (15, 25), (6, 12)))))
write("camel", ["camel"], beast(((-7.5, 7.5), (20, 32), (-13, 14)), ((-3.5, 3.5), (38, 44), (18, 31)), (4.9, 5, -9.5, 10.5), neck=((0, 25, 14), 0, ((-3.5, 3.5), (22, 38), (17, 25)))))
CAT = beast(((-2, 2), (4, 10), (-9, 7)), ((-2.5, 2.5), (7, 11), (7, 13)), (1.1, 2, -7, 4))
write("ocelot", ["ocelot"], CAT)
write("cat", ["cat"], CAT, 0.8)
write("panda", ["panda"], beast(((-9.5, 9.5), (7.5, 20.5), (-13, 13)), ((-6.5, 6.5), (7.5, 17.5), (12, 21)), (5.5, 6, -9, 9)))
write("hoglin", ["hoglin", "zoglin"], beast(((-8, 8), (10, 24), (-13, 13)), ((-7, 7), (19, 25), (12, 31)), (4.5, 5.5, -10, 8.5), tilt=((0, 22, 12), 50)))
write("ravager", ["ravager"], beast(((-7, 7), (16, 36), (-21, 9.5)), ((-8, 8), (15, 35), (9.5, 25.5)), (8, 8, -18, 5), high=37))
write("armadillo", ["armadillo"], beast(((-4, 4), (3, 11), (-6, 6)), ((-1.5, 1.5), (1.5, 6), (6, 9)), (2, 2, -4, 4)))
write("turtle", ["turtle"], without(beast(((-8, 8), (1, 9), (-13, 7)), ((-3, 3), (1, 6), (7, 13)), (2, 2, 0, 0)), "arm", "leg"))
write("creeper", ["creeper"], [simple("head", ((-4, 4), (18, 26), (-4, 4)), [("brain", (-2.6, 2.6), (20.5, 25), (-2.6, 2.6))], True),
    simple("torso", ((-4, 4), (6, 18), (-2, 2)), [("heart", (-1.2, 1.2), (13, 15.5), (-1.2, 1.2)), ("stomach", (-2.8, 2.8), (7.5, 12), (-1.4, 1.4))]),
    *(simple(side + kind, ((x - 2, x + 2), (0, 6), (z - 2, z + 2))) for side, x in (("right_", -2), ("left_", 2)) for kind, z in (("leg", -4), ("arm", 4)))])
SPIDER = [simple("head", ((-4, 4), (5, 13), (3, 11)), [("brain", (-1.8, 1.8), (8.5, 11.5), (4.5, 8))], True), simple("torso", ((-3, 3), (6, 12), (-3, 3)), [("stomach", (-1.8, 1.8), (7.5, 10.5), (-2.4, 2.4))]),
    simple("torso", ((-5, 5), (5, 13), (-15, -3)), [("heart", (-.9, .9), (10.3, 12.2), (-12, -4.5)), ("guts", (-3.4, 3.4), (6, 10), (-13, -5))])]
write("spider", ["spider"], SPIDER)
write("cave_spider", ["cave_spider"], SPIDER, 0.7)
write("enderman", ["enderman"], [simple("head", ((-4, 4), (37, 45), (-4, 4)), [("brain", (-2.8, 2.8), (40, 44), (-3, 2.6))], True),
    simple("torso", ((-4, 4), (26, 38), (-2, 2)), [("spine", (-.6, .6), (26, 38), (-1.8, -.6)), ("heart", (-1, 1), (32.5, 35), (-.4, 1.2))]),
    *(limb(side + "arm", tuple(sorted((s * 4, s * 6))), (8, 38), (-1, 1), False, .4) for side, s in (("right_", -1), ("left_", 1))), *(limb(side + "leg", tuple(sorted((s * 1, s * 3))), (0, 30), (-1, 1), False, .4) for side, s in (("right_", -1), ("left_", 1)))])
