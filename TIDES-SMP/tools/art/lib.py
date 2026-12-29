"""Vanilla-style 16x16 pixel art helper. Icons are ASCII: '#' = auto-bevelled body, '1'-'4' = ramp
(light..deep), letters = fixed colours. Soft outlines are added in a darker shade of the neighbour."""
from PIL import Image
P={'w':'#f4f4f2','s':'#cfd3d8','S':'#9aa0a8','z':'#6a7078','k':'#363944','K':'#4d5260',
   'G':'#e9b72f','h':'#fdf08a','g':'#b8841f','d':'#7a5014','B':'#8a5a2b','b':'#5e3b17','e':'#6b4423',
   'R':'#c8423a','r':'#8c2a26','Q':'#e8806a','l':'#5aa83a','L':'#8fd05a','n':'#356b25',
   'o':'#f08a2a','O':'#ffc050','v':'#2a1038','V':'#5a2a8a','u':'#8a4ac0','U':'#c090f0','x':'#40e0d0','X':'#a8fff0','q':'#f080a0','f':'#6a1020','F':'#a01c30','E':'#d83a4a','c':'#6fd8ee','C':'#3a9ab8','y':'#f0e060','p':'#e0b0f0','m':'#b8d8f0','a':'#c8f0e8'}
RAMPS={
 'gold':('#fdf08a','#e9b72f','#b8841f','#7a5014'),
 'blue':('#b4cfe8','#7c9cc0','#56749a','#36506f'),
 'teal':('#9ae8d8','#4fb8a8','#2f8a80','#1d5a55'),
 'purple':('#dcb8ee','#b080cc','#7e4f9c','#502f6a'),
 'red':('#f0a888','#d0583c','#9a3626','#64201a'),
 'green':('#c0e892','#7ab850','#4f8a35','#2f5a22'),
 'violet':('#cdaaf2','#9a68d0','#6a409a','#442868'),
 'pale':('#dcfff6','#9ae8d4','#62b8a8','#3a7a70'),
 'steel':('#f0f2f4','#b8bec6','#868e9a','#555c68'),
 'demon':('#c0304a','#8a1428','#5a0a1a','#2e0610'),
 'heart':('#ff9aa8','#e8354f','#a81a34','#5e0d1e'),
 'stone':('#c0c4cc','#8a90a0','#5c6272','#3a3f4c'),
 'orb':('#c8a0f0','#8a4ac0','#5a2a8a','#2a1038'),
 'brown':('#b8844a','#8a5a2b','#5e3b17','#3a2410'),
}
def hexrgb(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16) for i in (0,2,4))

def icon(rows,ramp,ramp2=None):
    w=max(len(r) for r in rows); rows=[r.ljust(w,'.') for r in rows]
    h=len(rows); assert w<=14 and h<=14,(w,h)
    r1=[hexrgb(x) for x in RAMPS[ramp]]; r2=[hexrgb(x) for x in RAMPS[ramp2 or ramp]]
    solid={(x,y) for y,r in enumerate(rows) for x,ch in enumerate(r) if ch!='.'}
    px={}
    for (x,y) in solid:
        ch=rows[y][x]
        if ch=='#':
            up=(x,y-1) not in solid or (x-1,y) not in solid
            dn=(x,y+1) not in solid or (x+1,y) not in solid
            px[(x,y)]=r1[0] if up and not dn else r1[2] if dn and not up else r1[1] if not up else r1[1]
        elif ch in '1234': px[(x,y)]=r1[int(ch)-1]
        elif ch in '5678': px[(x,y)]=r2[int(ch)-5]
        else: px[(x,y)]=hexrgb(P[ch])
    ox=(16-w)//2; oy=(16-h)//2
    out={}
    for (x,y),c in px.items(): out[(x+ox,y+oy)]=c
    add={}
    for (x,y),c in out.items():
        for dx,dy in((1,0),(-1,0),(0,1),(0,-1)):
            q=(x+dx,y+dy)
            if q not in out and 0<=q[0]<16 and 0<=q[1]<16:
                d=tuple(int(v*0.42) for v in c)
                if q not in add or sum(d)<sum(add[q]): add[q]=d
    out.update(add)
    im=Image.new('RGBA',(16,16),(0,0,0,0))
    for (x,y),c in out.items(): im.putpixel((x,y),c+(255,))
    return im

class Grid:
    """A 14x14 scratch grid for shapes easier to compute than to type."""
    def __init__(g,w=14,h=14): g.w,g.h=w,h; g.p=[['.']*w for _ in range(h)]
    def put(g,x,y,c):
        if 0<=x<g.w and 0<=y<g.h: g.p[y][x]=c
    def line(g,x0,y0,x1,y1,c):
        dx,dy=abs(x1-x0),abs(y1-y0); sx=1 if x0<x1 else -1; sy=1 if y0<y1 else -1; e=dx-dy
        while True:
            g.put(x0,y0,c)
            if (x0,y0)==(x1,y1): break
            e2=2*e
            if e2>-dy: e-=dy; x0+=sx
            if e2<dx: e+=dx; y0+=sy
    def disc(g,cx,cy,r,c):
        for y in range(g.h):
            for x in range(g.w):
                if (x-cx)**2+(y-cy)**2<=r*r+0.5: g.put(x,y,c)
    def rows(g): return [''.join(r) for r in g.p]

def sheet(icons,path,cell=16*11,cols=None):
    cols=cols or len(icons); rws=(len(icons)+cols-1)//cols
    s=Image.new('RGBA',(cols*(cell+16),rws*(cell+16)),(139,139,139,255))
    for i,im in enumerate(icons):
        big=im.resize((cell,cell),Image.NEAREST); s.paste(big,((i%cols)*(cell+16)+8,(i//cols)*(cell+16)+8),big)
    s.save(path)
