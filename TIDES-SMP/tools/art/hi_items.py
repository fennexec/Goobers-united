"""Frames, elixirs and the remaining progression items at 32x32."""
import sys
import math
sys.path.insert(0, '.')
from hi import *


def gilded_shoot():
    a = Art()
    mound = ellipse(16, 27, 11, 4.2)
    a.shade(mound, 'leather', radius=3)
    a.px([(9, 26), (14, 25), (21, 26), (12, 28), (19, 28)], R['wood'][3])
    a.shade(taper(16, 25, 16, 9, 2.6, 1.6), 'leaf', radius=1)
    for (p, q, w) in [((16, 18), (5, 11), 6), ((16, 14), (27, 6), 6.4), ((16, 10), (13, 2), 4)]:
        lf = M(lambda x, y, p=p, q=q, w=w: _leaf(x, y, p, q, w))
        a.shade(lf, 'gold', radius=2)
        a.line(p[0], p[1], q[0], q[1], R['gold'][3])
    a.outline()
    for (x, y) in [(27, 15), (5, 4), (24, 24)]:
        a.sparkle(x, y, R['gold'][0], 1)
    return a


def _leaf(x, y, p, q, w):
    dx, dy = q[0] - p[0], q[1] - p[1]
    L = dx * dx + dy * dy
    t = ((x - p[0]) * dx + (y - p[1]) * dy) / L
    if t < 0 or t > 1:
        return False
    d = math.hypot(x - (p[0] + t * dx), y - (p[1] + t * dy))
    return d <= math.sin(math.pi * t) ** 0.9 * w / 2


def hungering_blade():
    a = Art()
    sword(a, 'night', 'iron', 'leather', tip=(29, 2), hilt=(9, 22), width=5.6, gem='#ff4040')
    # serrated teeth and a red glow along the edge
    for i in range(3, 17, 3):
        t = i / 20
        x, y = 9 + 20 * t, 22 - 20 * t
        a.put(x + 2.5, y + 2.5, R['ruby'][1])
        a.put(x + 3.5, y + 1.5, R['ruby'][0])
    a.line(13, 17, 26, 4, R['ruby'][1])
    a.outline()
    a.sparkle(27, 9, '#ff6a6a', 1)
    return a


def bastion_peg():
    a = Art()
    head = ring(16, 7, 2.6, 6)
    a.shade(head, 'blue', radius=2)
    shaft = poly([(12, 11), (20, 11), (18.5, 24), (16, 30.5), (13.5, 24)])
    a.shade(shaft, 'blue', radius=2)
    a.shade(rect(12, 12, 19, 14), 'gold', radius=1)
    a.line(15, 15, 15, 26, R['blue'][0])
    a.px([(16, 18), (17, 19), (16, 20), (17, 21)], R['cyan'][1])
    a.outline()
    return a


def thornward_brooch():
    a = Art()
    for k in range(12):
        ang = math.radians(k * 30)
        x0, y0 = 16 + math.cos(ang) * 10, 16 + math.sin(ang) * 10
        x1, y1 = 16 + math.cos(ang) * 15, 16 + math.sin(ang) * 15
        a.shade(taper(x0, y0, x1, y1, 3, 0.8), 'iron', radius=1)
    a.shade(disc(16, 16, 10.5), 'gold', radius=3)
    pts = [(16 + math.cos(math.radians(k * 60 - 90)) * 7, 16 + math.sin(math.radians(k * 60 - 90)) * 7) for k in range(6)]
    gem(a, pts, (16, 16), 'blue')
    a.px([(13, 12), (14, 12), (13, 13)], '#ffffff')
    a.outline()
    return a


def tide_tear():
    a = Art()
    t = M(lambda x, y: math.hypot(x - 16, y - 20) <= 9.5 or (6 <= y <= 20 and abs(x - 16) <= ((y - 3) / 17) ** 1.6 * 9.5 and y >= 3))
    a.shade(t, 'teal', radius=5)
    # a swirl of water inside
    for k in range(0, 300, 12):
        ang = math.radians(k)
        r = 2 + k / 60
        a.put(16 + math.cos(ang) * r, 20 + math.sin(ang) * r * 0.8, R['teal'][0])
    a.px([(11, 15), (11, 16), (12, 14), (11, 17)], '#ffffff')
    a.outline()
    a.sparkle(26, 7, '#ffffff', 2)
    a.sparkle(5, 25, R['teal'][0], 1)
    return a


def rending_fang():
    a = Art()
    fang = curve((11, 5), (12, 22), (24, 28), 11, 1.2)
    a.shade(fang, 'bone', radius=4)
    root = fang & rect(0, 0, 31, 8)
    a.shade(root, 'teal', radius=2)
    for x in range(6, 18, 3):
        a.put(x, 5, R['teal'][0])
        a.put(x + 1, 7, R['teal'][3])
    a.line(9, 11, 12, 22, R['bone'][0])
    a.px([(23, 27), (24, 28), (22, 27)], R['ruby'][1])
    a.outline()
    return a


def dewdrop_coin():
    a = Art()
    a.shade(disc(16, 16, 13), 'gold', radius=3)
    a.fill(ring(16, 16, 10.5, 11.3), R['gold'][3])
    for k in range(24):
        ang = math.radians(k * 15)
        a.put(16 + math.cos(ang) * 12.4, 16 + math.sin(ang) * 12.4, R['gold'][2])
    drop = M(lambda x, y: math.hypot(x - 16, y - 19) <= 4.5 or (8 <= y <= 19 and abs(x - 16) <= (y - 8) / 11 * 4.5))
    a.shade(drop, 'purple', radius=3)
    a.px([(14, 17), (14, 18)], '#ffffff')
    a.outline()
    return a


def veiled_medal():
    a = Art()
    for side in (-1, 1):
        rib = poly([(16 + side * 2, 13), (16 + side * 10, 0), (16 + side * 5, 0), (16 - side * 1, 12)])
        a.shade(rib, 'purple', radius=2)
    medal = disc(16, 21, 9.5)
    a.shade(medal, 'gold', radius=3)
    a.fill(ring(16, 21, 7, 7.8), R['gold'][3])
    # a veiled moon on the face
    moon = disc(16, 21, 5) - disc(18.5, 19.5, 4.2)
    a.fill(moon, R['purple'][1])
    a.px([(13, 20), (13, 21)], R['purple'][0])
    a.outline()
    return a


def hollow_bone():
    a = Art()
    shaft = thick(9, 23, 23, 9, 5)
    ends = disc(7, 23.5, 3.2) | disc(8.5, 26, 3.2) | disc(23.5, 6, 3.2) | disc(26, 7.5, 3.2)
    a.shade(shaft | ends, 'bone', radius=3)
    a.fill(ellipse(16, 16, 2.4, 2.4), R['night'][4])
    a.fill(ellipse(16.5, 16.5, 1.4, 1.4), R['violet'][3])
    for (x, y) in [(11, 19), (20, 12), (13, 21)]:
        a.put(x, y, R['violet'][1])
    a.outline()
    return a


def wilted_vial():
    a = Art()
    body = rect(11, 10, 20, 28) - {(11, 28), (20, 28)}
    a.shade(body, 'glass', radius=2, lift=0.3)
    liq = rect(12, 16, 19, 27) - {(12, 27), (19, 27)}
    a.shade(liq, ['#b8c86a', '#8ea24a', '#687c32', '#465420', '#2c3614'], radius=3)
    a.fill(rect(12, 16, 19, 16), '#c8d880')
    a.shade(rect(12, 6, 19, 9), 'wood', radius=1)
    # a wilted flower drooping over the cork
    a.shade(taper(16, 6, 22, 2, 1.6, 1.2), 'leaf', radius=1)
    a.shade(disc(24, 4.5, 2.6), ['#e0b8a0', '#c08a70', '#94604a', '#683c2c', '#40221a'], radius=2)
    a.px([(13, 12), (13, 13), (13, 14)], '#ffffff')
    a.outline()
    a.px([(17, 22), (15, 25), (18, 19)], '#d8e890')
    return a


def ashen_claw():
    a = Art()
    claw = curve((22, 4), (4, 8), (10, 29), 10, 1.0)
    a.shade(claw, 'ash', radius=4)
    a.shade(rect(14, 1, 29, 8) & claw | ellipse(24, 5, 5, 4), 'night', radius=2)
    crack = [(17, 7), (13, 10), (11, 14), (10, 18), (10, 22)]
    for p, q in zip(crack, crack[1:]):
        a.line(p[0], p[1], q[0], q[1], R['ember'][2])
    a.px([(13, 10), (10, 18)], R['ember'][0])
    a.line(15, 6, 7, 14, R['ash'][0])
    a.outline()
    a.sparkle(26, 14, R['ember'][1], 1)
    a.sparkle(4, 26, R['ember'][2], 1)
    return a


def frayed_cord():
    a = Art()
    rope = ring(15, 15, 7, 11.5)
    a.shade(rope, 'wood', radius=2)
    for k in range(0, 360, 20):
        ang = math.radians(k)
        a.line(15 + math.cos(ang) * 7.5, 15 + math.sin(ang) * 7.5, 15 + math.cos(ang + 0.5) * 11, 15 + math.sin(ang + 0.5) * 11, R['wood'][3])
    for k in (45, 225):
        ang = math.radians(k)
        a.fill(ring(15, 15, 7, 11.5) & M(lambda x, y, ang=ang: abs(math.atan2(y - 15, x - 15) - ang) < 0.18), R['red'][1])
    for (x0, y0, x1, y1) in [(23, 23, 29, 27), (24, 22, 30, 24), (22, 24, 26, 30)]:
        a.line(x0, y0, x1, y1, R['wood'][1])
    a.outline()
    return a


def adder_quiver():
    a = Art()
    body = thick(9, 25, 21, 11, 7)
    a.shade(body, 'leather', radius=2)
    a.shade(thick(19, 13, 23, 9, 8), 'leather', radius=2, lift=0.2)
    band = thick(13, 21, 17, 16, 7.2) - thick(14, 20, 16, 17, 2)
    a.shade(band & body, 'green', radius=1)
    for (x, y) in [(13, 19), (15, 17), (14, 21), (16, 19)]:
        a.put(x, y, R['green'][4])
    for i, (x, y) in enumerate([(22, 6), (25, 8), (27, 11)]):
        a.shade(thick(x - 2, y + 3, x + 2, y - 3, 1.6), 'wood', radius=1)
        a.shade(taper(x + 2, y - 3, x + 4, y - 6, 3.4, 1.2), 'green', radius=1)
    a.outline()
    return a


def fletchers_edge():
    a = Art()
    vane = M(lambda x, y: _leaf(x, y, (7, 26), (27, 4), 9))
    a.shade(vane, 'green', radius=3)
    a.line(6, 27, 27, 4, R['wood'][0])
    for k in range(4, 20, 3):
        t = k / 22
        x, y = 7 + 20 * t, 26 - 22 * t
        a.line(x, y, x - 3, y - 3, R['green'][3])
    head = poly([(6, 27), (1, 28), (3, 31), (5, 30)])
    a.shade(head, 'steel', radius=1)
    a.outline()
    return a


def faded_portrait():
    a = Art()
    frame = rect(3, 2, 28, 29)
    a.shade(frame, 'wood', radius=2)
    inner = rect(7, 6, 24, 25)
    a.fill(inner, '#c8e4dc')
    a.shade({p for p in inner if p[1] >= 18}, ['#d8eee8', '#b8dcd2', '#9cc8bc', '#80b0a4', '#649488'], radius=6)
    fig = disc(15.5, 13, 3.4) | poly([(10, 25), (21, 25), (19, 18), (12, 18)])
    a.fill(fig, '#8fb6ac')
    a.px([(14, 12), (17, 12)], '#d8eee8')
    for (x, y) in [(3, 2), (28, 2), (3, 29), (28, 29)]:
        a.shade(rect(x - 1, y - 1, x + 1, y + 1), 'gold', radius=1)
    a.outline()
    return a


def mourners_brush():
    a = Art()
    a.shade(thick(4, 28, 18, 14, 3.2), 'wood', radius=1)
    a.line(5, 26, 17, 14, R['wood'][0])
    a.shade(thick(17, 15, 21, 11, 4.4), 'steel', radius=1)
    bristles = poly([(19.5, 9.5), (22, 12), (30, 5), (28.5, 1.5), (25, 2)])
    a.shade(bristles, 'pale', radius=2)
    a.px([(28, 3), (29, 4), (27, 5)], R['soul'][1])
    a.outline()
    a.px([(29, 8), (29, 10)], R['soul'][1])
    return a


def resonance_in_a_bottle():
    a = Art()
    bottle(a, 'gold', level=0.7)
    for (x, y) in [(13, 22), (16, 19), (19, 22), (16, 25)]:
        a.put(x, y, R['gold'][0])
    a.px([(15, 22), (16, 22), (17, 22), (16, 21), (16, 23)], '#ffffff')
    a.outline()
    a.sparkle(26, 9, R['gold'][0], 1)
    return a


def attuned_soul():
    a = Art()
    bottle(a, 'soul', level=0.62, wisp=[(15, 1), (16, 0), (17, 2), (16, 2)])
    a.px([(14, 21), (15, 20), (16, 21), (17, 22), (18, 21)], R['soul'][0])
    a.outline()
    a.sparkle(26, 11, R['soul'][1], 1)
    return a


def stolen_heart():
    a = Art()
    a.shade(heart_mask(16, 12, 7.2), 'ruby', radius=5)
    a.px([(9, 9), (10, 8), (9, 10), (11, 8)], '#ffb0b8')
    for i in range(9):
        t = i / 8
        x, y = 4 + 24 * t, 6 + 20 * t
        if i % 2 == 0:
            a.shade(ellipse(x, y, 2.4, 1.6), 'gold', radius=1)
        else:
            a.shade(ellipse(x, y, 1.4, 2.4), 'gold', radius=1)
    a.outline()
    return a


def rune_of_fate():
    a = Art()
    slab = rect(6, 2, 25, 29) - {(6, 2), (25, 2), (6, 29), (25, 29), (7, 2), (6, 3), (24, 2), (25, 3)}
    a.shade(slab, 'stone', radius=3)
    for (x0, y0, x1, y1) in [(8, 20, 11, 24), (22, 6, 20, 10)]:
        a.line(x0, y0, x1, y1, R['stone'][4])
    rune = thick(15.5, 7, 15.5, 25, 2.6) | thick(15.5, 15, 10, 8, 2.6) | thick(15.5, 15, 21, 8, 2.6)
    a.glow(rune, R['gold'][1], 0.35)
    a.shade(rune, 'gold', radius=1, lift=0.2)
    for (x, y) in [(8, 4), (23, 4), (8, 27), (23, 27)]:
        a.put(x, y, R['cyan'][1])
    a.outline()
    return a


def ash_of_mending():
    a = Art()
    pouch = disc(16, 22, 8.5) | rect(11, 13, 20, 16)
    a.shade(pouch, 'leather', radius=3)
    a.shade(rect(9, 10, 22, 12), 'leather', radius=2, lift=0.15)
    a.shade(rect(10, 13, 21, 14), 'gold', radius=1)
    for (x, y, c) in [(13, 7, 1), (16, 5, 0), (19, 7, 1), (15, 3, 2), (18, 4, 1), (12, 5, 2), (20, 5, 2)]:
        a.shade(disc(x, y, 2.2 - c * 0.3), 'ash', radius=1)
    a.outline()
    for (x, y) in [(5, 8), (27, 6), (26, 17), (6, 20)]:
        a.sparkle(x, y, R['leaf'][1], 1)
    return a


def totem_shrine():
    a = Art()
    a.shade(rect(6, 25, 25, 30), 'stone', radius=2)
    a.shade(rect(8, 22, 23, 25), 'stone', radius=2)
    a.shade(rect(10, 10, 21, 22), 'stone', radius=2)
    for y in (14, 18):
        a.line(10, y, 21, y, R['stone'][3])
    a.shade(rect(8, 6, 23, 9), 'gold', radius=1)
    for x in (8, 12, 19, 23):
        a.shade(rect(x, 2, x, 5), 'gold', radius=1)
    a.fill(rect(13, 11, 18, 16), R['night'][4])
    a.fill(rect(14, 12, 17, 15), R['cyan'][2])
    a.fill(rect(15, 13, 16, 14), '#ffffff')
    a.outline()
    return a


ITEMS = {n: f for n, f in globals().items() if callable(f) and not n.startswith('_') and f.__module__ == __name__
         and n not in ('sword', 'bottle', 'gem', 'flame', 'skull', 'sheet', 'disc', 'ellipse', 'ring', 'rect', 'poly', 'thick',
                       'taper', 'heart_mask', 'M', 'rgb', 'mix', 'dark', 'inside_poly')}

if __name__ == '__main__':
    sheet([f().image() for f in ITEMS.values()],
          '/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/hi_items.png', cell=112, cols=6)
    print(list(ITEMS))
