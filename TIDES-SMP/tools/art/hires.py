"""32x32 pixel art: rounded shapes lit from the top left in 5 tones, hand-placed details, soft outlines."""
import math, sys
from PIL import Image
N=32
def rgb(h): h=h.lstrip('#'); return tuple(int(h[i:i+2],16) for i in (0,2,4))
class Art:
    def __init__(s): s.p={}
    def put(s,x,y,c):
        x=int(round(x)); y=int(round(y))
        if 0<=x<N and 0<=y<N: s.p[(x,y)]=rgb(c) if isinstance(c,str) else c
    def line(s,x0,y0,x1,y1,c,w=1):
        n=int(max(abs(x1-x0),abs(y1-y0)))*2+1
        for i in range(n+1):
            x=x0+(x1-x0)*i/n; y=y0+(y1-y0)*i/n
            for dx in range(w):
                for dy in range(w): s.put(x+dx,y+dy,c)
    def poly(s,pts,c):
        for y in range(N):
            for x in range(N):
                if inside(x+0.5,y+0.5,pts): s.put(x,y,c)
    def shaded(s,mask,ramp,radius=5,light=(-0.55,-0.65,0.5)):
        """Fill pixels of mask with a rounded, top-left-lit shading in len(ramp) tones."""
        ms=set(mask)
        def d(x,y):
            return min((math.hypot(x-a,y-b) for (a,b) in around(x,y) if (a,b) not in ms),default=radius)
        h={}
        for (x,y) in ms: h[(x,y)]=min(radius,d(x,y))/radius
        for (x,y) in ms:
            hx=h.get((x+1,y),0)-h.get((x-1,y),0); hy=h.get((x,y+1),0)-h.get((x,y-1),0)
            nx,ny,nz=-hx*1.6,-hy*1.6,1.0; l=math.sqrt(nx*nx+ny*ny+nz*nz)
            v=(nx*light[0]+ny*light[1]+nz*light[2])/l
            v=max(0,min(1,(v+0.15)/1.1))
            i=len(ramp)-1-min(len(ramp)-1,int(v*len(ramp)))
            s.p[(x,y)]=rgb(ramp[len(ramp)-1-i])
    def outline(s,k=0.38):
        add={}
        for (x,y),c in s.p.items():
            for dx,dy in((1,0),(-1,0),(0,1),(0,-1)):
                q=(x+dx,y+dy)
                if q not in s.p and 0<=q[0]<N and 0<=q[1]<N:
                    dk=tuple(int(v*k) for v in c)
                    if q not in add or sum(dk)<sum(add[q]): add[q]=dk
        s.p.update(add)
    def image(s):
        im=Image.new('RGBA',(N,N),(0,0,0,0))
        for (x,y),c in s.p.items(): im.putpixel((x,y),tuple(c)+(255,))
        return im
def around(x,y,r=6):
    return [(x+i,y+j) for i in range(-r,r+1) for j in range(-r,r+1)]
def inside(px,py,pts):
    c=False; j=len(pts)-1
    for i in range(len(pts)):
        xi,yi=pts[i]; xj,yj=pts[j]
        if (yi>py)!=(yj>py) and px<(xj-xi)*(py-yi)/(yj-yi)+xi: c=not c
        j=i
    return c
def mask_of(f): return [(x,y) for y in range(N) for x in range(N) if f(x+0.5,y+0.5)]
def sparkle(a,x,y,c='#ffffff',big=False):
    a.put(x,y,c)
    for dx,dy in((1,0),(-1,0),(0,1),(0,-1)): a.put(x+dx,y+dy,tuple(int(v*0.7) for v in rgb(c)))
    if big:
        for dx,dy in((2,0),(-2,0),(0,2),(0,-2)): a.put(x+dx,y+dy,tuple(int(v*0.45) for v in rgb(c)))
EMERALD=['#d4f8a0','#9edc6a','#5fb840','#3a8a2e','#1f5a22']
RUBY=['#e8505a','#c02840','#8a1430','#5a0a22','#34061a']
STEEL=['#f4f6f8','#c4cad2','#8e96a4','#5c6472','#363c48']
AMETHYST=['#e0c4ff','#b088f0','#7c54c8','#503494','#2c1a60']
LEAF=['#c8f08a','#8fd05a','#5aa83a','#3a7a2a','#235018']
GOLD=['#fff2a0','#f5c840','#d09a20','#966a14','#5e3e0c']

def seed():
    a=Art()
    def f(x,y):
        if y<8: return False
        circ=math.hypot(x-16,y-21)<=8.6
        cone=8<=y<=21 and abs(x-16)<=((y-8)/13)**1.5*8.6
        return circ or cone
    a.shaded(mask_of(f),EMERALD,radius=7)
    # facet edges
    for (x0,y0,x1,y1,c) in[(16,8,16,20,'#d4f8a0'),(16,20,9,18,'#bff08a'),(16,20,23,18,'#2c6a24'),(16,20,12,29,'#7ed04e'),(16,20,21,29,'#2c6a24'),(11,17,13,25,'#bff08a')]:
        a.line(x0,y0,x1,y1,c)
    # the golden core
    for y in range(14,28):
        for x in range(9,23):
            d=abs(x-16)+abs(y-21)
            if d<=3: a.put(x,y,GOLD[1] if d>1 else GOLD[0])
            elif d==4 and (x+y)%2==0: a.put(x,y,GOLD[2])
    a.put(16,21,'#ffffff'); a.put(15,20,'#fff2a0')
    a.outline()
    # the sprout
    for y in range(3,9): a.put(16,y,LEAF[3]); a.put(17,y,LEAF[2]) if y<7 else None
    def leaf(x0,y0,x1,y1,flip=1):
        n=14
        for i in range(n+1):
            t=i/n; x=x0+(x1-x0)*t; y=y0+(y1-y0)*t; w=int(round(math.sin(math.pi*t)*3))
            for k in range(-w,w+1):
                a.put(x,y+k*0.9,LEAF[0] if k<0 else LEAF[2] if k>0 else LEAF[1])
        for i in range(n+1): a.put(x0+(x1-x0)*i/n,y0+(y1-y0)*i/n,LEAF[3])
    leaf(16,5,4,1); leaf(17,4,29,0)
    sparkle(a,4,13,'#ffffff',True); sparkle(a,28,24,'#d4f8a0'); sparkle(a,26,9,'#ffffff')
    return a.image()

def heart():
    a=Art()
    def f(x,y):
        if math.hypot(x-10.5,y-11)<=7.8 or math.hypot(x-21.5,y-11)<=7.8: return True
        return y>=11 and inside(x,y,[(2.8,12.5),(29.2,12.5),(16,29.5)])
    m=mask_of(f); a.shaded(m,RUBY,radius=7)
    ms=set(m)
    # lava cracks, wide and bright
    crack=[(16,9),(14,13),(17,16),(13,20),(16,24),(15,27)]
    for (x0,y0),(x1,y1) in zip(crack,crack[1:]):
        a.line(x0,y0,x1,y1,'#ff7a1a',2)
    for (x0,y0),(x1,y1) in zip(crack,crack[1:]): a.line(x0,y0,x1,y1,'#ffd060')
    for (x,y) in crack[1:-1]: a.put(x,y,'#fff6c0')
    for (x,y) in[(22,12),(23,13),(23,14),(21,15),(8,16),(9,17),(10,18),(19,21),(20,22),(11,24)]: a.put(x,y,'#ff7a1a')
    a.put(23,13,'#ffd060'); a.put(9,17,'#ffd060')
    # a shine on the upper left lobe
    for (x,y) in[(9,8),(10,8),(9,9),(8,10)]: a.put(x,y,'#ffb0b8')
    # iron cage: two bars and two bands, one pixel wide so the heart still reads
    for xs in(11,21):
        for y in range(4,28):
            if (xs,y) in ms or (xs,y+1) in ms or (xs,y-1) in ms:
                a.put(xs,y,STEEL[1]); a.put(xs+1,y,STEEL[3])
    for yy in(14,22):
        for x in range(3,30):
            if (x,yy) in ms or (x,yy-1) in ms:
                a.put(x,yy,STEEL[1])
    # chain and ring on top, padlock at the point
    for y in range(1,5): a.put(16,y,STEEL[2]) if y%2 else a.put(16,y,STEEL[0])
    a.outline()
    for (x,y) in[(15,0),(16,0),(17,0),(14,1),(18,1),(14,2),(18,2),(15,3),(17,3)]: a.put(x,y,STEEL[1])
    for x in range(14,19):
        for y in range(25,30): a.put(x,y,GOLD[1] if y<27 else GOLD[3])
    a.put(16,27,'#2a1608'); a.put(16,28,'#2a1608'); a.put(14,25,GOLD[0]); a.put(15,25,GOLD[0])
    a.outline()
    sparkle(a,27,5,'#ffb060'); sparkle(a,4,24,'#ff8a40')
    return a.image()

def crystal():
    a=Art()
    T=(16,1); Bm=(16,30); L=(6,15); R=(26,15); C=(16,15)
    facets=[([T,L,C],AMETHYST[1]),([T,C,R],AMETHYST[0]),([L,Bm,C],AMETHYST[3]),([C,Bm,R],AMETHYST[2])]
    # split each side again for a faceted look
    ML=(11,8); MR=(21,8); LL=(11,23); LR=(21,23)
    facets=[([T,ML,C],AMETHYST[0]),([ML,L,C],AMETHYST[1]),([T,C,MR],AMETHYST[1]),([MR,R,C],AMETHYST[2]),
            ([L,LL,C],AMETHYST[2]),([LL,Bm,C],AMETHYST[3]),([C,Bm,LR],AMETHYST[3]),([C,LR,R],AMETHYST[4])]
    for pts,c in facets: a.poly(pts,c)
    for (p,q,c) in[(T,C,'#f0e4ff'),(T,ML,'#f0e4ff'),(ML,L,'#d8c0ff'),(L,C,'#b088f0'),(C,R,'#503494'),(MR,R,'#7c54c8'),(C,Bm,'#7c54c8'),(L,LL,'#7c54c8')]:
        a.line(p[0],p[1],q[0],q[1],c)
    # glowing core
    for y in range(11,20):
        for x in range(12,21):
            d=abs(x-16)+abs(y-15)
            if d<=4: a.put(x,y,'#a8fff0' if d>1 else '#ffffff')
            elif d==5 and (x+y)%2==0: a.put(x,y,'#40e0d0')
    a.outline()
    # a thin teal rune ring around the middle
    for i in range(0,360,9):
        t=math.radians(i); x=16+math.cos(t)*14; y=15+math.sin(t)*4.2
        front=math.sin(t)>0
        a.put(x,y,'#40e0d0' if front else '#1f8f88') if (front or (x,y) not in a.p) else None
    sparkle(a,3,5,'#ffffff',True); sparkle(a,28,26,'#a8fff0'); sparkle(a,27,5,'#ffffff')
    return a.image()
OUT={'seed_of_life':seed,'demon_heart':heart,'soul_of_the_end':crystal}
if __name__=='__main__':
    s=Image.new('RGBA',(3*264,264),(139,139,139,255))
    for i,(n,fn) in enumerate(OUT.items()):
        im=fn(); b=im.resize((256,256),Image.NEAREST); s.paste(b,(i*264+4,4),b)
        if len(sys.argv)>1: im.save(sys.argv[1]+n+'.png')
    s.save('/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/hires.png')
