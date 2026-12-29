"""The HUD ability icons at 32x32: <class>_passive / _skill / _ultimate."""
import sys
import math
sys.path.insert(0, '.')
from hi import *


def arc(cx, cy, r, w, a0, a1):
    """A ring segment from angle a0 to a1 (degrees, 0 = right, clockwise on screen)."""
    def f(x, y):
        d = math.hypot(x - cx, y - cy)
        ang = math.degrees(math.atan2(y - cy, x - cx)) % 360
        lo, hi = a0 % 360, a1 % 360
        within = lo <= ang <= hi if lo <= hi else (ang >= lo or ang <= hi)
        return abs(d - r) <= w / 2 and within
    return M(f)


# ---------------- Arbiter
def arbiter_passive():
    a = Art()
    sword(a, 'steel', 'gold', 'leather', tip=(29, 2), hilt=(9, 22), width=5.4, gem='#e04a4a')
    # parry flash
    for (x, y) in [(22, 13), (26, 9), (24, 11)]:
        pass
    a.outline()
    a.sparkle(24, 10, '#fff3a8', 2)
    a.sparkle(19, 6, '#ffffff', 1)
    return a


def arbiter_ultimate():
    a = Art()
    pad = ellipse(16, 21, 7.5, 6)
    a.shade(pad, 'gold', radius=4)
    toes = [(6, 12, 3.2), (11.5, 7.5, 3.4), (20.5, 7.5, 3.4), (26, 12, 3.2)]
    for (x, y, r) in toes:
        a.shade(ellipse(x, y, r, r * 1.15), 'gold', radius=3)
    claws = [((5, 8), (4, 4)), ((11, 3), (10.5, 0)), ((21, 3), (21.5, 0)), ((27, 8), (28, 4))]
    for (p, q) in claws:
        a.shade(taper(p[0], p[1], q[0], q[1], 2.4, 0.8), 'ruby', radius=1)
    a.px([(13, 18), (14, 17), (12, 19)], R['gold'][0])
    a.outline()
    return a


# ---------------- Bulwark
def bulwark_passive():
    a = Art()
    sh = poly([(5, 3), (27, 3), (27, 15), (24, 22), (16, 29.5), (8, 22), (5, 15)])
    a.shade(sh, 'blue', radius=3)
    rim = sh - poly([(7.5, 5.5), (24.5, 5.5), (24.5, 15), (22, 20.5), (16, 26.5), (10, 20.5), (7.5, 15)])
    a.shade(rim, 'gold', radius=1)
    a.shade(rect(14, 6, 17, 25) & sh, 'gold', radius=1)
    a.shade(rect(8, 11, 23, 14) & sh, 'gold', radius=1)
    a.shade(disc(15.5, 12.5, 2.6), 'steel', radius=2)
    a.put(14, 11, '#ffffff')
    a.outline()
    return a


def bulwark_skill():
    a = Art()
    # three swirling wind arcs and a calm eye
    for (r, w, a0, a1, ramp) in [(12, 3, 200, 30, 'blue'), (8.5, 2.6, 20, 230, 'glass'), (5, 2.2, 230, 60, 'blue')]:
        a.shade(arc(16, 16, r, w, a0, a1), ramp, radius=1)
    a.shade(disc(16, 16, 2), 'glass', radius=1)
    # streaks
    for (x0, y0, x1, y1) in [(2, 25, 9, 25), (24, 6, 30, 6), (23, 27, 29, 27)]:
        a.line(x0, y0, x1, y1, R['glass'][1])
    a.outline(0.42)
    return a


def bulwark_ultimate():
    a = Art()
    dome = {(x, y) for (x, y) in ring(16, 24, 11, 13.5) if y <= 24}
    a.shade(dome, 'gold', radius=1)
    a.fill(rect(2, 25, 29, 26), R['stone'][2])
    a.fill(rect(2, 25, 29, 25), R['stone'][1])
    arrow = rect(14, 2, 17, 13) | poly([(9.5, 12.5), (22.5, 12.5), (16, 21)])
    a.shade(arrow, 'blue', radius=2)
    a.px([(14, 3), (14, 4), (14, 5)], R['blue'][0])
    a.outline()
    for (x, y) in [(6, 18), (26, 18), (16, 9)]:
        pass
    return a


# ---------------- Drifter
def drifter_passive():
    a = Art()
    h = heart_mask(16, 13, 6.2)
    a.shade(h, 'ruby', radius=4)
    a.px([(11, 10), (12, 9), (11, 11)], '#ff9aa8')
    for side in (-1, 1):
        for k, (dy, L) in enumerate([(0, 9), (3, 8), (6, 6)]):
            x0 = 16 + side * 9
            y0 = 10 + dy
            a.shade(taper(x0, y0, x0 + side * L, y0 - 4 + k, 3.0, 1.0), 'glass', radius=1)
    a.outline()
    return a


def drifter_skill():
    a = Art()
    a.shade(thick(16, 6, 16, 20, 3), 'iron', radius=1)
    a.shade(ring(16, 4, 1.6, 3.2), 'iron', radius=1)
    a.shade(arc(10.5, 19, 5.5, 3, 0, 180), 'steel', radius=1)
    a.shade(arc(21.5, 19, 5.5, 3, 0, 180), 'steel', radius=1)
    a.shade(taper(5, 19, 6, 12, 3, 1), 'steel', radius=1)
    a.shade(taper(27, 19, 26, 12, 3, 1), 'steel', radius=1)
    a.shade(taper(16, 19, 16, 29, 3, 1), 'steel', radius=1)
    a.px([(6, 12), (26, 12), (16, 29)], '#ffffff')
    a.px([(15, 8), (15, 10), (15, 12), (15, 14)], R['iron'][0])
    a.outline()
    a.px([(16, 0), (17, 1)], R['wood'][1])
    return a


def drifter_ultimate():
    a = Art()
    spike = poly([(10, 1), (22, 1), (22, 4), (19, 6), (17.5, 22), (16, 27), (14.5, 22), (13, 6), (10, 4)])
    a.shade(spike, 'teal', radius=2)
    a.fill(rect(10, 1, 21, 3), R['iron'][1])
    a.fill(rect(10, 3, 21, 3), R['iron'][3])
    a.line(15, 7, 15, 22, R['teal'][0])
    # impact cracks and dust
    for (x0, y0, x1, y1) in [(16, 27, 8, 30), (16, 27, 24, 30), (16, 27, 5, 27), (16, 27, 27, 26)]:
        a.line(x0, y0, x1, y1, R['stone'][3])
    a.outline()
    for (x, y) in [(6, 22), (26, 21), (9, 18), (23, 17)]:
        a.sparkle(x, y, R['glass'][1], 1)
    return a


# ---------------- Mirage
def mirage_passive():
    a = Art()
    def chev(ox, ramp):
        return taper(ox, 5, ox + 9, 16, 4, 4) | taper(ox + 9, 16, ox, 27, 4, 4)
    a.shade(chev(3, 'purple'), dark(R['purple'][2], 0.85) and ['#b8a0d0', '#9a80b8', '#7c64a0', '#5e4a80', '#40305c'], radius=2)
    a.shade(chev(13, 'purple'), 'purple', radius=2)
    a.outline()
    a.sparkle(27, 8, '#ecd6fa', 1)
    return a


def mirage_skill():
    a = Art()
    for (r, w, ramp) in [(13, 2.4, 'purple'), (9, 2.4, 'amethyst'), (5, 2.4, 'purple')]:
        a.shade(ring(16, 16, r - w / 2, r + w / 2), ramp, radius=1)
    a.shade(disc(16, 16, 2.2), 'pink', radius=2)
    a.put(15, 15, '#ffffff')
    a.outline(0.4)
    return a


def mirage_ultimate():
    a = Art()
    g = disc(16, 12, 10) | rect(6, 12, 25, 25)
    for i, x in enumerate(range(6, 26, 5)):
        g |= disc(x + 2.5, 25, 2.5)
    g -= {(x, y) for x in range(6, 27) for y in (27, 28) if (x // 5) % 2 == 0} if False else set()
    a.shade(g, 'purple', radius=4, lift=0.1)
    for ex in (11, 19):
        a.fill(ellipse(ex + 0.5, 13, 2, 2.8), R['night'][4])
        a.put(ex, 12, '#ffffff')
    a.fill(ellipse(16, 19, 2, 1.4), R['night'][3])
    a.outline()
    for (x, y) in [(3, 6), (28, 4), (29, 20)]:
        a.sparkle(x, y, R['purple'][0], 1)
    return a


# ---------------- Marauder
def marauder_passive():
    a = Art()
    back = rect(7, 5, 25, 14) - {(7, 5), (25, 5)}
    a.shade(back, 'iron', radius=3)
    for i in range(4):
        x0 = 7 + i * 5
        f = rect(x0, 12, x0 + 4, 20) - {(x0, 20), (x0 + 4, 20)}
        a.shade(f, 'iron', radius=2)
        a.put(x0 + 1, 13, R['iron'][0])
    thumb = thick(6, 17, 17, 14, 4.2)
    a.shade(thumb, 'iron', radius=2, lift=0.15)
    a.line(7, 15, 16, 12, R['iron'][0])
    wrap = rect(9, 21, 23, 28)
    a.shade(wrap, 'red', radius=2)
    for k in range(0, 14, 4):
        a.line(9 + k, 28, 13 + k, 21, R['red'][3])
    a.px([(10, 8), (15, 7), (20, 8)], R['red'][1])
    a.outline()
    return a


def marauder_skill():
    a = Art()
    pts = []
    for k in range(16):
        ang = math.radians(k * 22.5 - 90)
        r = 14 if k % 2 == 0 else 6.5
        if k % 4 == 2:
            r = 10
        pts.append((16 + math.cos(ang) * r, 16 + math.sin(ang) * r))
    star = poly(pts)
    a.fill(star, R['ember'][2])
    a.fill(poly([(16 + (x - 16) * 0.65, 16 + (y - 16) * 0.65) for x, y in pts]), R['ember'][1])
    a.fill(poly([(16 + (x - 16) * 0.35, 16 + (y - 16) * 0.35) for x, y in pts]), R['ember'][0])
    a.fill(disc(16, 16, 2), '#ffffff')
    a.outline(0.4)
    return a


def marauder_ultimate():
    a = Art()
    a.shade(thick(5, 3, 5, 30, 2.6), 'wood', radius=1)
    a.shade(disc(5, 2.5, 2.2), 'gold', radius=2)
    cloth = poly([(7, 5), (28, 5), (28, 20), (22, 17), (17.5, 23), (13, 17), (7, 20)])
    a.shade(cloth, 'red', radius=3)
    a.fill(rect(7, 5, 28, 6), R['gold'][2])
    a.fill(rect(7, 5, 28, 5), R['gold'][1])
    skull(a, 17, 11, 'bone', eyes='#3a0e0a') if False else None
    sk = disc(17.5, 11.5, 3.6) | rect(15, 13, 20, 15)
    a.shade(sk, 'bone', radius=2)
    a.px([(16, 11), (19, 11)], '#3a0e0a')
    a.px([(16, 15), (18, 15)], '#3a0e0a')
    a.outline()
    return a


# ---------------- Farsight
def farsight_passive():
    a = Art()
    eye = M(lambda x, y: abs(y - 16) <= 9 * (1 - ((x - 16) / 14) ** 2) and abs(x - 16) <= 14)
    a.fill(eye, R['glass'][1])
    a.shade({p for p in eye if p[1] >= 17}, 'glass', radius=2)
    a.fill(disc(16, 16, 6), R['cyan'][3])
    a.fill(disc(16, 16, 4.6), R['cyan'][2])
    a.fill(disc(15, 15, 3.2), R['cyan'][1])
    a.fill(ellipse(16, 16, 1.6, 3.2), R['night'][4])
    a.px([(13, 13), (14, 13), (13, 14)], '#ffffff')
    lid = {p for p in eye if (p[0], p[1] - 1) not in eye or (p[0], p[1] + 1) not in eye}
    a.fill(lid, R['green'][3])
    a.outline()
    return a


def farsight_skill():
    a = Art()
    a.shade(ring(16, 16, 9.5, 12), 'red', radius=1)
    for (x0, y0, x1, y1) in [(16, 1, 16, 9), (16, 23, 16, 31), (1, 16, 9, 16), (23, 16, 31, 16)]:
        a.shade(thick(x0, y0, x1, y1, 2.6), 'red', radius=1)
    a.fill(ring(16, 16, 4.5, 5.5), R['green'][1])
    a.fill(disc(16, 16, 1.6), '#ffffff')
    a.outline(0.4)
    return a


def farsight_ultimate():
    a = Art()
    a.shade(thick(6, 26, 22, 10, 3), 'wood', radius=1)
    a.line(7, 24, 21, 10, R['wood'][0])
    head = poly([(30.5, 1.5), (19, 6.5), (22.5, 9.5), (25.5, 13)])
    a.shade(head, 'steel', radius=2)
    a.line(21, 8, 29, 2, '#ffffff')
    for (p, q) in [((8, 24), (1, 22)), ((8, 24), (10, 31)), ((6, 26), (0, 25)), ((6, 26), (7, 32))]:
        a.shade(taper(p[0], p[1], q[0], q[1], 3.2, 1.4), 'green', radius=1)
    a.outline()
    for (x0, y0, x1, y1) in [(15, 21, 9, 27), (21, 19, 16, 24)]:
        a.line(x0, y0, x1, y1, R['cyan'][1])
    a.sparkle(29, 3, '#ffffff', 1)
    return a


# ---------------- Hermit
def hermit_passive():
    a = Art()
    for (cx, cy, ramp) in [(9, 10, 'ruby'), (23, 10, 'cyan'), (16, 22, 'gold')]:
        a.shade(disc(cx, cy, 6), ramp, radius=4)
        a.px([(cx - 3, cy - 3), (cx - 2, cy - 3), (cx - 3, cy - 2)], '#ffffff')
    a.outline()
    for (x, y) in [(16, 5), (4, 22), (28, 22)]:
        a.sparkle(x, y, R['violet'][0], 1)
    return a


def hermit_skill():
    a = Art()
    bottle(a, 'violet', level=0.66, wisp=[(15, 1), (17, 0), (16, 2)])
    a.outline()
    return a


def hermit_ultimate():
    a = Art()
    cover = rect(2, 7, 29, 26)
    a.shade(cover, 'violet', radius=2)
    for side in (0, 1):
        x0 = 4 if side == 0 else 17
        pg = rect(x0, 8, x0 + 10, 24)
        a.shade(pg, 'bone', radius=1, lift=0.25)
        for y in range(11, 23, 3):
            a.line(x0 + 2, y, x0 + 8, y, R['bone'][3])
    a.fill(rect(15, 7, 16, 26), R['violet'][4])
    # a red thread looping across both pages
    thread = arc(16, 17, 8, 1.6, 200, 340) | arc(16, 15, 5, 1.6, 20, 160)
    a.fill(thread, R['ruby'][1])
    a.px([(9, 16), (23, 16)], R['ruby'][0])
    a.outline()
    return a


# ---------------- Wraith
def wraith_passive():
    a = Art()
    skull(a, 16, 13, 'bone', glow=R['soul'][1])
    a.outline()
    return a


def wraith_skill():
    a = Art()
    flame(a, 16, 30, 28, 10, 'soul', seed=0.6)
    a.outline(0.4)
    for (x, y) in [(5, 10), (27, 6), (26, 18)]:
        a.sparkle(x, y, R['soul'][1], 1)
    return a


def wraith_ultimate():
    a = Art()
    loop = ring(16, 8, 3.6, 6.4)
    a.shade(loop, 'pale', radius=1)
    a.shade(rect(4, 14, 27, 17), 'pale', radius=2)
    a.shade(rect(14, 14, 17, 30), 'pale', radius=2)
    a.px([(13, 4), (14, 3), (12, 5)], '#ffffff')
    a.outline()
    a.glow({(x, y) for (x, y) in a.p}, R['soul'][1], 0)
    for (x, y) in [(4, 6), (28, 6), (5, 26), (27, 26)]:
        a.sparkle(x, y, R['soul'][1], 1)
    return a


HUD = {n: f for n, f in globals().items() if callable(f) and n.split('_')[0] in
       ('arbiter', 'bulwark', 'drifter', 'mirage', 'marauder', 'farsight', 'hermit', 'wraith')}

if __name__ == '__main__':
    sheet([f().image() for f in HUD.values()],
          '/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/hi_hud.png', cell=112, cols=6)
    print(list(HUD))
