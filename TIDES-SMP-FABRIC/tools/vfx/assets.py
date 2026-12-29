"""Builds the shared effect textures (white pixel art, tinted per class in game) and models.
Run from tools/vfx:  python3 -I assets.py"""
import math, json, os
from PIL import Image
OUT='../../src/main/resources/assets/tides/'
TEX=OUT+'textures/entity/vfx/common/'
GEO=OUT+'geckolib/models/vfx/common/'
C=31.5
def canvas(): return Image.new('RGBA',(64,64),(0,0,0,0))
def polar(x,y): dx,dy=x-C,y-C; return math.hypot(dx,dy), math.atan2(dy,dx)
def put(im,f):
    px=im.load()
    for y in range(64):
        for x in range(64):
            a=f(x,y)
            if a: px[x,y]=(255,255,255,int(a))
    return im
def rune_ring():
    def f(x,y):
        r,t=polar(x,y)
        if 29<=r<31.5: return 255
        if 24<=r<25.5: return 200
        if 26<=r<28.5:
            k=int(((t+math.pi)/(2*math.pi))*24)%24
            frac=((t+math.pi)/(2*math.pi))*24%1
            if (k*7+3)%5 in (0,1,3) and 0.15<frac<0.85: return 230
        if 20<=r<22.5 and any(abs(((t+math.pi)/(math.pi/2))%1-0.0)<0.07 or abs(((t+math.pi)/(math.pi/2))%1-1.0)<0.07 for _ in [0]): return 255
        return 0
    return put(canvas(),f)
def spiral():
    def f(x,y):
        r,t=polar(x,y)
        if r>31 or r<3: return 0
        ph=(t+r*0.16)%(2*math.pi/3)
        w=(1.15-r/45)*0.8
        if ph<w: return 80+175*min(1,r/31)
        return 0
    return put(canvas(),f)
def star():
    def f(x,y):
        dx,dy=x-C,y-C; r=math.hypot(dx,dy)
        if r<4: return 255
        best=0
        for k in range(8):
            a=k*math.pi/4; L=31 if k%2==0 else 21
            al=dx*math.cos(a)+dy*math.sin(a); pe=abs(-dx*math.sin(a)+dy*math.cos(a))
            if 0<al<L and pe<(1-al/L)*3.6+0.4: best=255 if al<L*0.55 else 190
        if 13<=r<14.6: best=max(best,150)
        return best
    return put(canvas(),f)
def beam():
    def f(x,y):
        d=abs(x-C)
        a=255 if d<4 else 170 if d<9 else 90 if d<14 else 0
        if not a: return 0
        fade=(1-y/64)**0.7
        if y%9==0: a*=0.7
        return a*fade
    return put(canvas(),f)
def crescent():
    def f(x,y):
        ra=math.hypot(x-C,y-46); rb=math.hypot(x-C,y-58)
        return 255 if ra<30 and rb>=28 and y<46 else 0
    return put(canvas(),f)
def chevrons():
    def f(x,y):
        for k in range(3):
            ay=10+k*17; d=abs(x-C)
            if d<27 and abs((y-ay)-d*0.85)<2.6: return 255-k*55
        return 0
    return put(canvas(),f)
def crosshair():
    def f(x,y):
        dx,dy=x-C,y-C; r=math.hypot(dx,dy)
        if 22<=r<24.5: return 255
        if r<2.5: return 255
        if (abs(dx)<1.6 and 10<abs(dy)<31) or (abs(dy)<1.6 and 10<abs(dx)<31): return 255
        if 14<=r<15.5 and (abs(dx)<6 or abs(dy)<6) is False: return 150
        return 0
    return put(canvas(),f)
def web():
    def f(x,y):
        dx,dy=x-C,y-C; r=math.hypot(dx,dy); t=math.atan2(dy,dx)
        for R in (10,20,30):
            ang=((t+math.pi)/(math.pi/4))%1
            # octagon ring: distance to an octagon edge
            poly=R/math.cos(((t+math.pi)%(math.pi/4))-math.pi/8)*math.cos(math.pi/8)
            if abs(r-poly)<1.2: return 255
        s=((t+math.pi)/(math.pi/6))%1
        if (s<0.07 or s>0.93) and 3<r<31: return 200
        return 0
    return put(canvas(),f)
def hex_ring():
    def f(x,y):
        dx,dy=x-C,y-C; r=math.hypot(dx,dy); t=math.atan2(dy,dx)
        for R,w,a in((30,1.6,255),(22,1.1,190),(14,1.0,130)):
            poly=R*math.cos(math.pi/6)/math.cos(((t+math.pi/6)%(math.pi/3))-math.pi/6)
            if abs(r-poly)<w: return a
        k=((t+math.pi)/(math.pi/3))%1
        if (k<0.04 or k>0.96) and 14<r<30: return 170
        return 0
    return put(canvas(),f)
def shard():
    im=canvas(); px=im.load()
    for y in range(64):
        for x in range(64): px[x,y]=(255,255,255,255-int(70*x/64)-int(40*y/64))
    return im
def ringtex():
    def f(x,y):
        r,t=polar(x,y); return 255 if 28<=r<31 else (110 if 25<=r<28 else 0)
    return put(canvas(),f)

def geo(name,bones):
    d={"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry."+name,"texture_width":64,"texture_height":64,"visible_bounds_width":8,"visible_bounds_height":8,"visible_bounds_offset":[0,0,0]},"bones":bones}]}
    json.dump(d,open(GEO+name+'.geo.json','w'),indent='\t')
def face(f,uv=(0,0),size=(64,64)): return {"uv":list(uv),"uv_size":list(size)}
def plane_ns(origin,size,rot=None,pivot=None):
    c={"origin":origin,"size":size,"uv":{"north":face('n'),"south":face('s')}}
    if rot: c["rotation"]=rot; c["pivot"]=pivot or [0,0,0]
    return c
def models():
    geo('column',[{"name":"column","pivot":[0,0,0],"cubes":[plane_ns([-16,0,0],[32,64,0]),plane_ns([-16,0,0],[32,64,0],[0,90,0])]}])
    geo('gyro',[{"name":"gyro","pivot":[0,0,0],"cubes":[
        {"origin":[-16,0,-16],"size":[32,0,32],"uv":{"up":face('u'),"down":face('d')}},
        plane_ns([-16,-16,0],[32,32,0]),
        {"origin":[0,-16,-16],"size":[0,32,32],"uv":{"east":face('e'),"west":face('w')}}]}])
    geo('slash',[{"name":"slash","pivot":[0,0,0],"cubes":[plane_ns([-16,-16,0],[32,32,0])]}])
    cubes=[]
    for k in range(8):
        cubes.append({"origin":[-0.7,0,9],"size":[1.4,15,1.4],"pivot":[0,0,9],"rotation":[-22,0,0],"uv":[0,0]})
    bones=[{"name":f"s{k}","pivot":[0,0,0],"rotation":[0,k*45,0],"cubes":[cubes[k]]} for k in range(8)]
    geo('shards',bones)
    geo('crystal',[{"name":"crystal","pivot":[0,0,0],"cubes":[{"origin":[-3,-3,-3],"size":[6,6,6],"pivot":[0,0,0],"rotation":[45,0,45],"uv":[0,0]}]}])
    geo('bolt',[{"name":"bolt","pivot":[0,0,0],"cubes":[{"origin":[-1,-1,-10],"size":[2,2,20],"uv":[0,0]},{"origin":[-2.5,-2.5,-4],"size":[5,5,8],"uv":[0,0]}]}])
if __name__=='__main__':
    os.makedirs(TEX,exist_ok=True); os.makedirs(GEO,exist_ok=True)
    T={'rune_ring':rune_ring(),'spiral':spiral(),'star':star(),'beam':beam(),'crescent':crescent(),'chevrons':chevrons(),'crosshair':crosshair(),'web':web(),'hex_ring':hex_ring(),'shard':shard()}
    for n,im in T.items(): im.save(TEX+n+'.png')
    models()
    sheet=Image.new('RGBA',(5*136,2*136),(60,70,90,255))
    for i,(n,im) in enumerate(T.items()):
        b=im.resize((128,128),Image.NEAREST); sheet.paste(b,((i%5)*136+4,(i//5)*136+4),b)
    sheet.save('/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/vfxtex.png')
