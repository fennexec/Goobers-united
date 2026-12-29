"""The Glyphs at 32x32: each ability's HUD icon, unchanged, on a rune disc in the colour of its kind
(teal passive, steel-blue skill, gold ultimate). Run from tools/art: python3 glyphs.py [sheet.png]
"""
import math
import sys

sys.path.insert(0, '.')
from hi import *  # noqa: E402,F403

TEXTURES = '../../src/main/resources/assets/tides/textures'

# patron -> the ability in each slot that has one (the Arbiter has no skill).
ABILITIES = {
    'arbiter': {'passive': 'keen_guard', 'ultimate': 'primal_aspect'},
    'bulwark': {'passive': 'iron_stance', 'skill': 'windburst', 'ultimate': 'sanctuary_dive'},
    'drifter': {'passive': 'second_wind', 'skill': 'grapple_claw', 'ultimate': 'siege_spike'},
    'mirage': {'passive': 'twin_step', 'skill': 'echo', 'ultimate': 'vanishing_act'},
    'marauder': {'passive': 'thick_skin', 'skill': 'counterpunch', 'ultimate': 'grave_banner'},
    'farsight': {'passive': 'keen_eye', 'skill': 'mark_dash', 'ultimate': 'piercing_shot'},
    'hermit': {'passive': 'residue', 'skill': 'cocktail', 'ultimate': 'threaded_pages'},
    'wraith': {'passive': 'necromancy', 'skill': 'summon_spirit', 'ultimate': 'immortal_march'},
}

RAMP = {'passive': 'teal', 'skill': 'blue', 'ultimate': 'gold'}


def disc_for(kind):
    """A dark stone disc in a bevelled ring of the kind's colour, with eight runes cut into the ring."""
    a = Art()
    a.shade(disc(16, 16, 15.4), 'night', radius=6)
    a.shade(ring(16, 16, 13.1, 15.6), RAMP[kind], radius=1)
    light = R[RAMP[kind]][0]
    for i in range(8):
        angle = i * math.pi / 4 + math.pi / 8
        a.put(15.5 + math.cos(angle) * 14.3, 15.5 + math.sin(angle) * 14.3, light)
    return a.image()


def glyph(patron, kind):
    icon = Image.open(f'{TEXTURES}/gui/sprites/hud/ability/{patron}_{kind}.png').convert('RGBA')
    out = disc_for(kind)
    # A dark rim around the icon lifts it off the disc.
    rim = Image.new('RGBA', (N, N), (0, 0, 0, 0))
    px = icon.load()
    for y in range(N):
        for x in range(N):
            if px[x, y][3] >= 128:
                continue
            if any(0 <= x + dx < N and 0 <= y + dy < N and px[x + dx, y + dy][3] >= 128
                   for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                rim.putpixel((x, y), (16, 12, 24, 220))
    out.alpha_composite(rim)
    out.alpha_composite(icon)
    return out


def main():
    images = []
    for patron, slots in ABILITIES.items():
        for kind, name in slots.items():
            im = glyph(patron, kind)
            im.save(f'{TEXTURES}/item/{patron}_{name}_glyph.png')
            images.append(im)
    if len(sys.argv) > 1:
        sheet(images, sys.argv[1])
    print(f'{len(images)} glyphs written')


if __name__ == '__main__':
    main()
