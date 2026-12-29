"""Shrine block textures: stone bricks, a gold plate, and the carved face with a Totem idol that glows."""
import random, sys
from PIL import Image
def hexrgb(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16) for i in (0,2,4))
def noise(base,var,r):
    b=hexrgb(base); v=r.randint(-var,var); return tuple(max(0,min(255,c+v)) for c in b)
def stone(seed=1):
    r=random.Random(seed); im=Image.new('RGBA',(16,16)); px=im.load()
    for y in range(16):
        for x in range(16):
            px[x,y]=noise('#5d5968',9,r)+(255,)
    for y in (0,8): 
        for x in range(16): px[x,y]=hexrgb('#4a4656')+(255,)
    for y in range(0,8): px[0 if y<8 else 8,y]=hexrgb('#4a4656')+(255,); 
    for y in range(8,16): px[8,y]=hexrgb('#4a4656')+(255,)
    for y in range(16):
        for x in range(16):
            if y%8==1 and px[x,y][:3]!=hexrgb('#4a4656'): px[x,y]=tuple(min(255,c+14) for c in px[x,y][:3])+(255,)
    return im
def gold(seed=2):
    r=random.Random(seed); im=Image.new('RGBA',(16,16)); px=im.load()
    for y in range(16):
        for x in range(16):
            edge=min(x,y,15-x,15-y)
            if edge==0: c='#5e3b17'
            elif edge==1: c='#e9b72f' if (x+y)<16 else '#8a5a18'
            elif edge==2: c='#b8841f'
            else: c='#d6a02a'
            px[x,y]=noise(c,6,r)+(255,)
    # an engraved diamond and four rivets
    for k in range(5):
        for (x,y) in((8-k,3+k),(7+k,3+k),(8-k,12-k),(7+k,12-k)):
            px[x,y]=hexrgb('#7a5014')+(255,)
    for (x,y) in((3,3),(12,3),(3,12),(12,12)): px[x,y]=hexrgb('#fdf08a')+(255,)
    return im
IDOL=[
 '....XXXX....',
 '....XXXX....',
 '....XXXX....',
 '.XXXXXXXXXX.',
 '.XXXXXXXXXX.',
 '....XXXX....',
 '....XXXX....',
 '....XXXX....',
 '....XXXX....',
]
def carved(glow=None,seed=3):
    im=stone(seed); px=im.load(); r=random.Random(seed)
    # gold frame
    for i in range(1,15):
        for (x,y) in((i,1),(i,14),(1,i),(14,i)):
            px[x,y]=hexrgb('#b8841f')+(255,)
    for (x,y) in((1,1),(14,1),(1,14),(14,14),(7,1),(8,1)): px[x,y]=hexrgb('#fdf08a')+(255,)
    for (x,y) in((2,2),(13,2),(2,13),(13,13)): px[x,y]=hexrgb('#7a5014')+(255,)
    # dark recess
    for y in range(2,14):
        for x in range(2,14): px[x,y]=noise('#1f1d28',4,r)+(255,)
    # the idol, with a lit upper-left edge
    ox,oy=2,3
    sil={(ox+x,oy+y) for y,row in enumerate(IDOL) for x,ch in enumerate(row) if ch=='X'}
    for (x,y) in sil:
        lit=(x-1,y) not in sil or (x,y-1) not in sil
        dark=(x+1,y) not in sil or (x,y+1) not in sil
        c='#5a5668' if lit and not dark else '#2c2a38' if dark and not lit else '#403d4e'
        px[x,y]=hexrgb(c)+(255,)
    # visor slit and chest socket
    for x in range(6,10): px[x,5]=hexrgb('#16141c')+(255,)
    sock=[(7,8),(8,8),(7,9),(8,9)]
    for (x,y) in sock: px[x,y]=hexrgb('#16141c')+(255,)
    if glow:
        core,halo=glow
        for (x,y) in sock: px[x,y]=hexrgb(core)+(255,)
        for (x,y) in((6,8),(9,8),(6,9),(9,9),(7,7),(8,7),(7,10),(8,10)):
            px[x,y]=tuple((a+b)//2 for a,b in zip(px[x,y][:3],hexrgb(halo)))+(255,)
        for (x,y) in((4,12),(11,12),(3,4),(12,4)): px[x,y]=hexrgb(halo)+(255,)
    return im
if __name__=='__main__':
    T=sys.argv[1] if len(sys.argv)>1 else '../../src/main/resources/assets/tides/textures/block/'
    stone().save(T+'shrine_stone.png'); gold().save(T+'shrine_gold.png')
    carved().save(T+'shrine_carved.png')
    carved(('#ffb43a','#e07a20')).save(T+'shrine_carved_charging.png')
    carved(('#7ae8ff','#2fb8d8')).save(T+'shrine_carved_charged.png')
