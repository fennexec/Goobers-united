"""The animated particle sprites: 8x8, drawn in greys so that the game can tint them with a patron's colour
(white is the brightest tone, so a tinted sprite still shades like vanilla art). Run from tools/art:
python3 particles.py [sheet.png]. Writes textures/particle/<name>_<frame>.png and particles/<name>.json.
"""
import json
import math
import random
import sys

from PIL import Image

OUT = '../../src/main/resources/assets/tides'
TONES = {'1': 90, '2': 150, '3': 215, '4': 255}


def image(rows):
    im = Image.new('RGBA', (8, 8), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c in TONES:
                v = TONES[c]
                im.putpixel((x, y), (v, v, v, 255))
    return im


def grid():
    return [['.'] * 8 for _ in range(8)]


def lines(g):
    return [''.join(r) for r in g]


# glint: a star that blinks open and shuts again.
def glint():
    frames = []
    for arm, tone in ((0, '3'), (1, '3'), (3, '2'), (2, '3'), (0, '2')):
        g = grid()
        for x, y in ((3, 3), (4, 3), (3, 4), (4, 4)):
            g[y][x] = '4' if arm else tone
        for i in range(1, arm + 1):
            t = '3' if i < arm or arm == 1 else '2'
            for x, y in ((3, 3 - i), (4, 3 - i), (3, 4 + i), (4, 4 + i), (3 - i, 3), (3 - i, 4), (4 + i, 3), (4 + i, 4)):
                if 0 <= x < 8 and 0 <= y < 8:
                    g[y][x] = t
        frames.append(image(lines(g)))
    return frames


# mote: a soft dot that shrinks to nothing.
def mote():
    frames = []
    for core, halo in ((4, True), (3, True), (3, False), (2, False)):
        g = grid()
        for x, y in ((3, 3), (4, 3), (3, 4), (4, 4)):
            g[y][x] = str(core)
        if halo:
            for x, y in ((2, 3), (2, 4), (5, 3), (5, 4), (3, 2), (4, 2), (3, 5), (4, 5)):
                g[y][x] = '1'
        frames.append(image(lines(g)))
    return frames


# wisp: a flame tongue that sways as it climbs.
def wisp():
    frames = []
    for f in range(6):
        phase = f * math.tau / 6
        g = grid()
        for y in range(8):
            t = y / 7
            width = 1.5 + 5.2 * t ** 0.62 * (1 - t ** 5) ** 0.5
            sway = math.sin(phase + t * 2.2) * (1 - t) * 1.3
            cx = 3.5 + sway
            for x in range(8):
                d = abs(x + 0.5 - 0.5 - cx)
                if d <= width / 2:
                    heat = 1 - d / (width / 2 + 0.01)
                    level = heat * 0.7 + t * 0.35
                    g[y][x] = '4' if level > 0.8 else '3' if level > 0.5 else '2' if level > 0.25 else '1'
        frames.append(image(lines(g)))
    return frames


RUNES = [
    ('.#..#...', '.#.#....', '.##.....', '.#.#....', '.#..#...', '.#......', '.#......', '........'),
    ('..#.....', '.###....', '#.#.#...', '..#.....', '.###....', '#.#.#...', '..#.....', '........'),
    ('#...#...', '.#.#....', '..#.....', '.###....', '..#.....', '.#.#....', '#...#...', '........'),
    ('.###....', '#...#...', '#.#.#...', '#...#...', '.###....', '..#.....', '.###....', '........'),
    ('#####...', '#...#...', '#.#.#...', '#...#...', '#####...', '#.......', '#.......', '........'),
    ('..#.....', '.##.#...', '#.#.#...', '.###....', '..#.....', '.#.#....', '#...#...', '........'),
]


# rune: six glyphs, shown one after another, so that a cloud of them reads as writing.
def rune():
    frames = []
    for rows in RUNES:
        g = grid()
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c == '#':
                    g[y][x + 1] = '4' if (x + y) % 3 == 0 else '3'
        # A dim shadow below and to the right keeps them readable on any ground.
        shadow = [r[:] for r in g]
        for y in range(8):
            for x in range(8):
                if g[y][x] == '.' and x > 0 and y > 0 and g[y - 1][x - 1] in '34':
                    shadow[y][x] = '1'
        frames.append(image(lines(shadow)))
    return frames


# shard: an angular chip with a facet of light moving across it, as it tumbles.
def shard():
    frames = []
    for f in range(4):
        g = grid()
        shape = [(3, 0), (4, 0), (2, 1), (3, 1), (4, 1), (5, 1), (2, 2), (3, 2), (4, 2), (5, 2), (1, 3), (2, 3), (3, 3),
                 (4, 3), (5, 3), (6, 3), (2, 4), (3, 4), (4, 4), (5, 4), (2, 5), (3, 5), (4, 5), (5, 5), (3, 6), (4, 6)]
        for x, y in shape:
            lit = (x + y + f * 2) % 7
            g[y][x] = '4' if lit == 0 else '3' if lit < 3 else '2' if lit < 5 else '1'
        frames.append(image(lines(g)))
    return frames


# veil: a puff of smoke that comes apart into pixels.
def veil():
    rnd = random.Random(7)
    noise = [[rnd.random() for _ in range(8)] for _ in range(8)]
    frames = []
    for f in range(6):
        g = grid()
        for y in range(8):
            for x in range(8):
                d = math.hypot(x - 3.5, y - 3.5) / 3.9
                if d > 1:
                    continue
                if noise[y][x] * 0.7 + d * 0.3 < (max(0, f - 1) / 4.0) ** 1.2 * 0.95:
                    continue
                g[y][x] = '3' if d < 0.55 else '2' if d < 0.85 else '1'
        frames.append(image(lines(g)))
    return frames


SETS = {'glint': glint, 'mote': mote, 'wisp': wisp, 'rune': rune, 'shard': shard, 'veil': veil}


def main():
    sheet = Image.new('RGBA', (len(SETS) * 8 * 12 + 12, 8 * 12 * 6 + 12), (60, 70, 90, 255))
    for column, (name, make) in enumerate(SETS.items()):
        frames = make()
        names = []
        for i, im in enumerate(frames):
            im.save(f'{OUT}/textures/particle/{name}_{i}.png')
            names.append(f'tides:{name}_{i}')
            big = im.resize((96, 96), Image.NEAREST)
            sheet.alpha_composite(big, (6 + column * 96 + column * 0, 6 + i * 96))
        with open(f'{OUT}/particles/{name}.json', 'w') as f:
            json.dump({'textures': names}, f, indent='\t')
            f.write('\n')
    if len(sys.argv) > 1:
        sheet.save(sys.argv[1])
    print(sum(len(m()) for m in SETS.values()), 'frames')


if __name__ == '__main__':
    main()
