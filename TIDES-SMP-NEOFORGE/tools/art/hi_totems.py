"""The eight Totems at 32x32: one idol shape, each class with its own head, emblem and materials."""
import sys
sys.path.insert(0, '.')
from hi import *

HEAD = rect(11, 4, 20, 12) - {(11, 4), (20, 4), (11, 12), (20, 12)}
ARMS = rect(4, 14, 27, 18) | rect(2, 15, 5, 19) | rect(26, 15, 29, 19)
BODY = poly([(9.5, 13.5), (22.5, 13.5), (21, 25.5), (11, 25.5)]) | rect(14, 13, 17, 13)
BASE = rect(10, 26, 21, 29) | rect(8, 28, 23, 29)


def idol(body, accent, head=HEAD, extra_body=frozenset(), base_ramp=None):
    a = Art()
    a.shade(BODY | ARMS | set(extra_body), body, radius=3)
    a.shade(head, body, radius=3)
    a.shade(BASE, base_ramp or accent, radius=2)
    # a belt and a trim along the pedestal
    a.fill(rect(11, 23, 20, 23), R[accent][2])
    a.fill(rect(11, 22, 20, 22), R[accent][1])
    a.fill(rect(10, 26, 21, 26), R[base_ramp or accent][0])
    # hands: darker fingers
    for x in (2, 29):
        a.put(x, 19, R[body][3])
    return a


def emblem(a, pts, c):
    a.px(pts, c)


def arbiter():
    a = idol('gold', 'steel')
    # crown of spikes on the helm
    for x in (12, 15, 16, 19):
        a.shade(rect(x, 2, x, 3), 'gold', radius=1)
    a.put(15, 1, R['gold'][0]); a.put(16, 1, R['gold'][0])
    # visor slit with a breath line
    a.fill(rect(12, 7, 19, 8), R['night'][3])
    a.fill(rect(15, 9, 16, 11), R['night'][2])
    a.px([(13, 7), (18, 7)], '#ffe27a')
    # sword emblem
    a.shade(rect(15, 14, 16, 20), 'steel', radius=1)
    a.put(15, 14, '#ffffff')
    a.shade(rect(13, 18, 18, 18), 'gold', radius=1)
    a.px([(15, 19), (16, 19)], R['leather'][2])
    return a.outline()


def bulwark():
    pauld = disc(8, 15, 3.6) | disc(23.5, 15, 3.6)
    a = idol('blue', 'gold')
    a.shade(pauld, 'blue', radius=2)
    a.px([(7, 13), (22, 13)], R['blue'][0])
    # great helm: cross visor, rivets, a short crest
    a.fill(rect(12, 7, 19, 7), R['night'][3])
    a.fill(rect(15, 7, 16, 11), R['night'][3])
    a.px([(12, 10), (19, 10), (12, 5), (19, 5)], R['gold'][1])
    a.shade(rect(14, 1, 17, 3), 'gold', radius=1)
    # shield emblem
    sh = poly([(12.5, 14.5), (19.5, 14.5), (19.5, 18), (16, 21.5), (12.5, 18)])
    a.shade(sh, 'gold', radius=2)
    a.fill(rect(15, 15, 16, 19), R['blue'][3])
    a.fill(rect(13, 16, 18, 16), R['blue'][3])
    return a.outline()


def drifter():
    hood = poly([(10.5, 13), (21.5, 13), (21.5, 6), (16, 1.5), (10.5, 6)])
    a = idol('jade', 'wood', head=hood)
    # shadowed face with two bright eyes
    a.fill(poly([(12.5, 12.5), (19.5, 12.5), (19.5, 7), (16, 4.5), (12.5, 7)]), R['night'][3])
    a.px([(14, 8), (17, 8)], '#b8fff0')
    a.px([(14, 9), (17, 9)], R['teal'][2])
    # a scarf blowing to the right
    scarf = taper(18, 13, 29, 8, 3.4, 1.6) | taper(26, 10, 30, 12, 2.0, 1.0)
    a.shade(scarf, 'red', radius=1)
    a.line(19, 14, 29, 9, R['red'][3])
    a.fill(rect(12, 13, 19, 13), R['red'][1])
    # grapple hook emblem
    hook = [(15, 15), (16, 15), (15, 16), (15, 17), (15, 18), (15, 19), (16, 20), (17, 20), (18, 19), (18, 18), (13, 17), (14, 16), (17, 16)]
    a.px(hook, R['steel'][1])
    a.px([(15, 15), (13, 17)], '#ffffff')
    return a.outline()


def mirage():
    hood = HEAD | rect(10, 6, 21, 12)
    a = idol('purple', 'pink', head=hood, base_ramp='amethyst')
    # a white mask with slanted eye holes, a forehead gem and a painted tear
    mask = rect(12, 5, 19, 11) - {(12, 11), (19, 11), (12, 5), (19, 5)}
    a.fill(mask, '#f6f0fc')
    a.fill({(x, 11) for x in range(13, 19)} | {(19, y) for y in range(6, 11)}, '#d6c8e8')
    a.px([(13, 7), (14, 7), (14, 8), (13, 8), (12, 7)], R['night'][4])
    a.px([(17, 7), (18, 7), (17, 8), (18, 8), (19, 7)], R['night'][4])
    a.px([(15, 5), (16, 5)], R['amethyst'][1]); a.put(15, 6, R['amethyst'][2]); a.put(16, 6, R['amethyst'][2])
    a.px([(13, 9), (13, 10)], R['purple'][2])
    # twin crescent emblem
    for ox in (13, 17):
        a.px([(ox, 15), (ox - 1, 16), (ox - 1, 17), (ox - 1, 18), (ox, 19)], R['pink'][0])
        a.px([(ox, 16), (ox, 18)], R['pink'][2])
    return a.outline()


def marauder():
    a = idol('red', 'iron')
    horns = taper(11, 7, 6, 1, 3, 1.2) | taper(20, 7, 25, 1, 3, 1.2)
    a.shade(horns, 'bone', radius=1)
    a.px([(6, 1), (25, 1)], R['bone'][0])
    # visor slit, nose guard and studs
    a.fill(rect(12, 8, 19, 8), R['night'][3])
    a.fill(rect(15, 6, 16, 11), R['iron'][2])
    a.px([(12, 5), (19, 5), (12, 11), (19, 11)], R['iron'][0])
    # a fire emblem for fury
    flame(a, 15.5, 21, 8, 3.2, 'ember', seed=1)
    return a.outline()


def farsight():
    hood = poly([(10.5, 13), (21.5, 13), (21.5, 5), (18, 2.5), (13, 2.5), (10.5, 5)])
    a = idol('green', 'wood', head=hood)
    # one wide eye visor
    a.fill(rect(12, 7, 19, 9), R['night'][3])
    a.fill(rect(14, 7, 17, 9), R['cyan'][2])
    a.px([(15, 8), (16, 8)], '#ffffff')
    a.px([(14, 7), (17, 9)], R['cyan'][1])
    # a feather in the hood
    a.shade(taper(21, 5, 27, 0, 2.6, 0.8), 'red', radius=1)
    a.line(21, 5, 26, 1, R['red'][3])
    # target emblem
    a.fill(ring(15.5, 17.5, 2.2, 3.4), R['wood'][0])
    a.fill(disc(15.5, 17.5, 1.1), R['red'][1])
    return a.outline()


def hermit():
    hat = poly([(8, 7.5), (23, 7.5), (21, 5.5), (18, 4), (17, 0.5), (14, 3), (12, 5.5)]) | rect(8, 7, 23, 8)
    head = rect(11, 8, 20, 12)
    a = idol('violet', 'gold', head=head)
    a.shade(hat, 'violet', radius=2)
    a.fill(rect(9, 8, 22, 8), R['violet'][4])
    a.px([(17, 1), (16, 2)], R['gold'][1])
    a.fill(rect(12, 9, 19, 12), R['night'][3])
    a.px([(14, 10), (17, 10)], '#ffb0f0')
    # flask emblem
    a.fill(rect(15, 14, 16, 15), R['glass'][1])
    a.fill(disc(15.5, 18.5, 2.8), R['glass'][1])
    a.fill({(x, y) for (x, y) in disc(15.5, 18.5, 2.0) if y >= 18}, R['pink'][1])
    a.put(14, 17, '#ffffff')
    return a.outline()


def wraith():
    hood = HEAD | rect(10, 5, 21, 13)
    a = idol('night', 'soul', head=hood, base_ramp='stone')
    # a bone skull face peering out
    face = rect(12, 6, 19, 12) - {(12, 12), (19, 12)}
    a.shade(face, 'bone', radius=2)
    for ex in (13, 17):
        a.fill(rect(ex, 8, ex + 1, 9), '#101418')
        a.put(ex, 8, R['soul'][1])
    a.put(15, 10, '#2a2820'); a.put(16, 10, '#2a2820')
    a.px([(13, 12), (15, 12), (17, 12)], '#2a2820')
    # soul wisps on the shoulders and a soul-flame emblem
    for x in (6, 25):
        a.px([(x, 12), (x, 11), (x + 1, 10)], R['soul'][1])
    flame(a, 15.5, 21, 8, 3.0, 'soul', seed=2)
    return a.outline()


TOTEMS = {'arbiter': arbiter, 'bulwark': bulwark, 'drifter': drifter, 'mirage': mirage,
          'marauder': marauder, 'farsight': farsight, 'hermit': hermit, 'wraith': wraith}

if __name__ == '__main__':
    sheet([f().image() for f in TOTEMS.values()],
          '/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/hi_totems.png', cell=160, cols=8)
