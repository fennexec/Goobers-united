# Vanilla-style 16x16 pixel art for the Arbiter set (own drawings; soft material-coloured outlines, muted palette).
import sys, math
from PIL import Image
P={'h':'#fdf08a','G':'#e9b72f','g':'#b8841f','d':'#7a5014','w':'#f4f4f2','s':'#cfd3d8','S':'#9aa0a8','z':'#6a7078',
   'K':'#4d5260','k':'#363944','B':'#8a5a2b','b':'#5e3b17','R':'#c8423a','r':'#8c2a26','Q':'#e8806a',
   'l':'#5aa83a','L':'#8fd05a','n':'#356b25','e':'#6b4423'}
def rgb(c): c=P[c].lstrip('#'); return tuple(int(c[i:i+2],16) for i in (0,2,4))
class Canvas:
    def __init__(s): s.p={}
    def put(s,x,y,c):
        if 0<=x<16 and 0<=y<16: s.p[(x,y)]=rgb(c)
    def line(s,x0,y0,x1,y1,c):
        dx,dy=abs(x1-x0),abs(y1-y0); sx=1 if x0<x1 else -1; sy=1 if y0<y1 else -1; e=dx-dy
        while True:
            s.put(x0,y0,c)
            if (x0,y0)==(x1,y1): break
            e2=2*e
            if e2>-dy: e-=dy; x0+=sx
            if e2<dx: e+=dx; y0+=sy
    def outline(s):
        add={}
        for (x,y),col in s.p.items():
            for dx,dy in((1,0),(-1,0),(0,1),(0,-1)):
                q=(x+dx,y+dy)
                if q not in s.p and 0<=q[0]<16 and 0<=q[1]<16:
                    dark=tuple(int(v*0.42) for v in col)
                    if q not in add or sum(dark)<sum(add[q]): add[q]=dark
        s.p.update(add)
    def image(s):
        im=Image.new('RGBA',(16,16),(0,0,0,0))
        for (x,y),c in s.p.items(): im.putpixel((x,y),c+(255,))
        return im

def sword(c,blade,edge,guard,guard_dark,grip,pommel):
    """Diagonal sword, tip up-right, like the vanilla ones: bright upper edge, darker lower edge."""
    for i in range(0,9):
        x,y=14-i,1+i
        c.put(x,y,blade); c.put(x+1,y,blade); c.put(x+2,y,edge) if i>0 else None; c.put(x,y+1,edge) if i<8 else None
    c.put(14,1,blade); c.put(15,1,edge)
    c.put(13,1,blade) if False else None
    # guard perpendicular, through (5,10)
    for k,(x,y) in enumerate([(3,8),(4,9),(5,10),(6,11),(7,12)]):
        c.put(x,y,guard if k<3 else guard_dark)
    c.put(4,8,guard); c.put(6,12,guard_dark)
    for (x,y) in [(4,11),(3,12),(2,13)]: c.put(x,y,grip)
    c.put(3,11,grip) if False else None
    c.put(1,14,pommel); c.put(2,14,pommel); c.put(1,13,pommel)

def totem():
    c=Canvas()
    # idol: helm head, outstretched arms, body; gold with a steel sword emblem
    for y in range(1,7):
        for x in range(5,11): c.put(x,y,'G')
    for x in range(5,11): c.put(x,1,'h')
    for y in range(1,7): c.put(5,y,'h'); c.put(10,y,'g')
    for x in range(5,11): c.put(x,6,'g')
    # visor slit
    for x in range(6,10): c.put(x,3,'k')
    c.put(6,4,'K'); c.put(9,4,'K')
    # arms
    for x in range(2,14):
        c.put(x,7,'G'); c.put(x,8,'g')
    c.put(2,7,'h'); c.put(3,7,'h'); c.put(13,8,'d'); c.put(12,8,'d')
    # body
    for y in range(9,15):
        for x in range(5,11): c.put(x,y,'G')
    for y in range(9,15): c.put(5,y,'h'); c.put(10,y,'g')
    for x in range(5,11): c.put(x,14,'g')
    # sword emblem on the chest
    for y in range(8,13): c.put(7,y,'w'); c.put(8,y,'S')
    for x in range(6,10): c.put(x,12,'d') if False else None
    c.put(6,11,'d'); c.put(9,11,'d'); c.put(7,11,'g'); c.put(8,11,'g')
    c.put(7,13,'B'); c.put(8,13,'b')
    c.outline(); return c.image()

def passive():
    c=Canvas(); sword(c,'s','S','G','g','B','G'); 
    for (x,y) in [(14,1)]: c.put(x,y,'w')
    c.put(12,3,'w'); c.put(10,5,'w'); c.put(8,7,'w')
    c.put(4,8,'h'); c.put(3,8,'h')
    c.outline(); return c.image()

def ultimate():
    c=Canvas()
    def blob(x0,y0,w,h):
        for y in range(y0,y0+h):
            for x in range(x0,x0+w):
                col='G'
                if y==y0 or x==x0: col='h'
                if y==y0+h-1 or x==x0+w-1: col='g'
                if (x in(x0,x0+w-1)) and (y in(y0,y0+h-1)) and w>2: continue
                c.put(x,y,col)
    blob(5,8,6,5)          # pad
    blob(1,6,3,3); blob(4,3,3,4); blob(9,3,3,4); blob(12,6,3,3)   # toes
    for (x,y) in((2,5),(5,2),(10,2),(13,5)): c.put(x,y,'R')       # claw tips
    c.put(2,4,'r') if False else None
    c.outline(); return c.image()

def gilded_shoot():
    c=Canvas()
    for x in range(3,13): c.put(x,13,'b')
    for x in range(4,12): c.put(x,12,'B')
    for x in range(5,11): c.put(x,11,'B')
    c.put(5,12,'e'); c.put(9,12,'e'); c.put(7,11,'b'); c.put(10,13,'e')
    for y in range(6,11): c.put(8,y,'l' if y%2 else 'n')
    c.put(7,10,'n'); c.put(7,9,'l')
    def leaf(x0,y0,x1,y1):
        n=max(abs(x1-x0),abs(y1-y0)); pts=[(round(x0+(x1-x0)*i/n),round(y0+(y1-y0)*i/n)) for i in range(n+1)]
        for k,(x,y) in enumerate(pts):
            c.put(x,y,'G')
            if 0<k<len(pts)-1: c.put(x,y-1,'h'); c.put(x,y+1,'g')
    leaf(7,8,2,4); leaf(9,7,14,2)
    c.put(8,5,'G'); c.put(8,4,'h'); c.put(8,3,'h'); c.put(7,5,'g'); c.put(9,5,'g')
    c.outline(); return c.image()

def hungering_blade():
    c=Canvas(); sword(c,'S','z','g','d','b','d')
    c.put(14,1,'s')
    for i,(x,y) in enumerate([(12,3),(10,5),(8,7)]): c.put(x,y,'R')
    c.put(13,2,'Q'); c.put(11,4,'Q'); c.put(9,6,'Q')
    c.put(5,10,'R'); c.put(4,9,'r')
    c.outline(); return c.image()

OUT={'item/arbiter_totem':totem,'gui/sprites/hud/ability/arbiter_passive':passive,'gui/sprites/hud/ability/arbiter_ultimate':ultimate,'item/gilded_shoot':gilded_shoot,'item/hungering_blade':hungering_blade}
if __name__=='__main__':
    root=sys.argv[1]; sheet=Image.new('RGBA',(len(OUT)*272,272),(139,139,139,255))
    for i,(name,fn) in enumerate(OUT.items()):
        im=fn(); big=im.resize((256,256),Image.NEAREST); sheet.paste(big,(i*272+8,8),big)
        if len(sys.argv)>2: im.save(f'{root}/{name}.png')
    sheet.save('/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/after.png')
