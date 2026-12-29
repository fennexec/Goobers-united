"""The 64x64 textures (the line drawings in source/vfx_lines are what the bevelled ones are made from) of the visual effects, drawn as shaded pixel art in greys (the effect files tint them).
Four tones, lit from the top left, with ordered dithering where light fades, the way vanilla art is made:
no anti-aliasing, no gradients. Run from tools/art: python3 effects.py [sheet.png]
"""
import math
import random
import sys

from PIL import Image

OUT = '../../src/main/resources/assets/tides/textures/entity/vfx/common'
N = 64
C = 31.5
TONE = {1: 120, 2: 185, 3: 235, 4: 255}
BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]

RUNES = [
    ('#...#', '.#.#.', '..#..', '.#.#.', '#...#', '..#..', '..#..'),
    ('..#..', '.###.', '#.#.#', '..#..', '.###.', '#.#.#', '..#..'),
    ('#.#..', '##.#.', '#..#.', '#.#..', '#....', '#....', '#....'),
    ('.###.', '#...#', '#.#.#', '#...#', '.###.', '..#..', '.###.'),
    ('#####', '#...#', '#.#.#', '#...#', '#####', '#....', '#....'),
    ('..#..', '.##.#', '#.#.#', '.###.', '..#..', '.#.#.', '#...#'),
    ('#..#.', '#.#..', '##...', '#.#..', '#..#.', '#...#', '#....'),
    ('.#.#.', '#####', '.#.#.', '#####', '.#.#.', '#...#', '.....'),
]


def new():
    return Image.new('RGBA', (N, N), (0, 0, 0, 0))


def put(im, x, y, tone, alpha=255):
    if 0 <= x < N and 0 <= y < N and tone:
        v = TONE[tone]
        im.putpixel((x, y), (v, v, v, alpha))


def dither(x, y, level):
    """True for `level` (0 to 1) of the pixels, in a fixed pattern."""
    return BAYER[y % 4][x % 4] < level * 16


def ring_distance(x, y):
    return math.hypot(x - C, y - C)


def ring():
    """A bevelled band with tick marks, a thin inner line, and a halo that breaks up as it fades."""
    im = new()
    for y in range(N):
        for x in range(N):
            r = ring_distance(x, y)
            angle = math.atan2(y - C, x - C)
            if 28.5 <= r < 31.4:
                lit = math.cos(angle + math.pi * 0.75)
                tone = 4 if r >= 30.2 else 3
                if r < 29.2:
                    tone = 2
                if lit < -0.45 and r < 30.2:
                    tone -= 1
                put(im, x, y, max(1, tone))
            elif 31.4 <= r < 33.2 and dither(x, y, 0.45 * (33.2 - r) / 1.8):
                put(im, x, y, 1, 170)
            elif 22.2 <= r < 23.4:
                put(im, x, y, 2)
            elif 24 <= r < 27.5:
                tick = (angle + math.pi) / (math.tau / 36)
                if abs(tick - round(tick)) < 0.17:
                    put(im, x, y, 3 if round(tick) % 3 else 4)
    return im


def rune_ring():
    """Carved glyphs between two lines, with a dot between each: the shape of a circle of writing."""
    im = new()
    sectors = 24
    for y in range(N):
        for x in range(N):
            r = ring_distance(x, y)
            angle = (math.atan2(y - C, x - C) + math.tau) % math.tau
            if 30 <= r < 31.6:
                put(im, x, y, 4 if r >= 30.8 else 3)
            elif 31.6 <= r < 33 and dither(x, y, 0.4):
                put(im, x, y, 1, 150)
            elif 21.2 <= r < 22.6:
                put(im, x, y, 3 if r < 22 else 2)
            elif 23 <= r < 29.5:
                k = int(angle / (math.tau / sectors))
                centre = (k + 0.5) * math.tau / sectors
                u = (angle - centre) * r + 2.5
                v = 28.7 - r + 0.5 + 0.5
                gu, gv = int(math.floor(u)), int(math.floor(v))
                glyph = RUNES[k % len(RUNES)]
                if 0 <= gu < 5 and 0 <= gv < 7 and glyph[gv][gu] == '#':
                    put(im, x, y, 4 if (k + gu + gv) % 5 == 0 else 3)
                elif 0 <= gu - 1 < 5 and 0 <= gv - 1 < 7 and glyph[gv - 1][gu - 1] == '#' and (x + y) % 2 == 0:
                    put(im, x, y, 1, 200)
            if 25 < r < 27 and abs(((angle / (math.tau / sectors)) % 1) - 0) < 0.05:
                put(im, x, y, 2)
    return im


def crescent():
    """A slash: the edge that cuts is bright, the tail breaks up into dither and fades."""
    im = new()
    ox, oy, orad = 31.5, 44, 32
    ix, iy, irad = 31.5, 56, 30
    for y in range(N):
        for x in range(N):
            do = math.hypot(x - ox, y - oy)
            di = math.hypot(x - ix, y - iy)
            if do <= orad and di >= irad:
                d_out = orad - do
                d_in = di - irad
                f = d_out / (d_out + d_in + 1e-6)
                if d_out < 2.2:
                    put(im, x, y, 4)
                elif f < 0.42:
                    put(im, x, y, 3)
                elif f < 0.68:
                    put(im, x, y, 2)
                elif f < 0.88:
                    if dither(x, y, 0.55):
                        put(im, x, y, 2, 230)
                    else:
                        put(im, x, y, 1, 200)
                elif dither(x, y, 0.4):
                    put(im, x, y, 1, 170)
    return im


def beam():
    """A column of light: a hard bright core, a banded body and a dithered haze that thins towards the bottom."""
    im = new()
    for y in range(N):
        fade = 1 - y / N * 0.55
        for x in range(N):
            d = abs(x - C)
            if d < 2.2:
                tone, alpha = 4, 255
            elif d < 5.5:
                tone, alpha = 3, 235
            elif d < 11:
                tone, alpha = 2, 210
            elif d < 17 and dither(x, y, (17 - d) / 6 * 0.9):
                tone, alpha = 1, 150
            else:
                continue
            alpha = int(alpha * fade)
            # Rising streaks.
            if d >= 2.2 and (x * 7 + y // 3) % 9 == 0:
                tone = min(4, tone + 1)
            if alpha > 40:
                put(im, x, y, tone, min(255, alpha))
    return im


def crystal():
    """Facets of a gem: each a flat tone, edges darker, light from the top left."""
    rnd = random.Random(11)
    seeds = [(rnd.uniform(4, 60), rnd.uniform(4, 60)) for _ in range(11)]
    tones = [rnd.choice([3, 3, 4, 4, 2]) for _ in seeds]
    im = new()
    for y in range(N):
        for x in range(N):
            ds = sorted((math.hypot(x - sx, y - sy), i) for i, (sx, sy) in enumerate(seeds))
            (d1, i1), (d2, _) = ds[0], ds[1]
            if d2 - d1 < 0.9:
                put(im, x, y, 1)
            else:
                shade = tones[i1] + (1 if x + y < 40 and rnd.random() < 0.02 else 0)
                put(im, x, y, min(4, shade))
    return im


def bevel(path, thicken=1):
    """A thin line texture made solid: thickened, lit from the top left, with a dithered halo."""
    src = Image.open(path).convert('RGBA')
    solid = {(x, y) for y in range(N) for x in range(N) if src.getpixel((x, y))[3] > 40}
    grown = set(solid)
    for _ in range(thicken):
        grown |= {(x + dx, y + dy) for (x, y) in grown for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))
                  if 0 <= x + dx < N and 0 <= y + dy < N}
    im = new()
    for (x, y) in grown:
        top_left = (x - 1, y - 1) not in grown or (x, y - 1) not in grown and (x - 1, y) not in grown
        bottom_right = (x + 1, y + 1) not in grown or (x + 1, y) not in grown and (x, y + 1) not in grown
        original = src.getpixel((x, y))
        tone = 4 if top_left else 2 if bottom_right else 3
        if original[3] and original[0] < 200:
            tone = max(1, tone - 1)
        put(im, x, y, tone, 255 if original[3] > 40 or tone != 1 else 200)
    for y in range(N):
        for x in range(N):
            if (x, y) not in grown and any((x + dx, y + dy) in grown for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))) \
                    and dither(x, y, 0.5):
                put(im, x, y, 1, 130)
    return im


GENERATED = {'ring': ring, 'rune_ring': rune_ring, 'crescent': crescent, 'beam': beam, 'shard': crystal}
BEVELLED = ['chevrons', 'crosshair', 'hex_ring', 'sigil', 'spiral', 'star', 'web']


def main():
    images = {}
    for name, make in GENERATED.items():
        images[name] = make()
    for name in BEVELLED:
        images[name] = bevel(f'source/vfx_lines/{name}.png', 1)
    for name, im in images.items():
        im.save(f'{OUT}/{name}.png')
    if len(sys.argv) > 1:
        sheet = Image.new('RGBA', (6 * 200, 2 * 200), (58, 74, 106, 255))
        for i, name in enumerate(sorted(images)):
            big = images[name].resize((192, 192), Image.NEAREST)
            sheet.alpha_composite(big, ((i % 6) * 200 + 4, (i // 6) * 200 + 4))
        sheet.save(sys.argv[1])
    print(len(images), 'textures')


if __name__ == '__main__':
    main()
