"""Writes every non-Arbiter class effect (assets/tides/vfx/<class>/*.json) from small building blocks.
Run from tools/vfx after assets.py:  python3 -I gen.py    The sound of each effect is kept from the existing file."""
import json, math, os
V='../../src/main/resources/assets/tides/vfx/'
TEX='tides:textures/entity/vfx/common/%s.png'
def mod(n): return 'tides:vfx/common/'+n

def key(t,off=(0,0,0),s=1,ease='out',anchor=None):
    k={'time':t,'offset':list(off),'scale':s,'ease':ease}
    if anchor: k['anchor']=anchor
    return k
def grow(t0,t1,s0,s1,y=0.05,ease='out',z=0): return [key(t0,(0,y,z),s0,ease),key(t1,(0,y,z),s1,ease)]
def actor(model,tex,anchor,dur,keys,tint,alpha=0.9,fi=2,fo=8,spin=0,face='forward',start=0,trail=None,full=True):
    a={'model':mod(model),'texture':TEX%tex,'start':start,'duration':dur,'anchor':anchor,'path':keys,'face':face,
       'fullbright':full,'tint':tint,'alpha':alpha,'fade_in':fi,'fade_out':fo}
    if spin: a['spin']=spin
    if trail: a['trail']={'particle':trail[0],'interval':trail[1]}
    return a
def orbit(r,y,deg0,turns,dur,s=1,n=None):
    n=n or max(8,dur//2); ks=[]
    for i in range(n+1):
        t=round(dur*i/n); a=math.radians(deg0+360*turns*i/n)
        ks.append(key(t,(round(math.cos(a)*r,2),y,round(math.sin(a)*r,2)),s,'linear'))
    return ks
def burst(p,count,spread,speed,shape):
    # Vanilla puffs and smoke are large at this size, and some particles need options the effects cannot give.
    if p=='cloud': p,count='poof',max(4,count//2)
    elif p=='large_smoke': p,count='smoke',max(4,count//2)
    elif p=='flash': p,count,spread,speed,shape='end_rod',14,0.5,0.4,'scatter'
    elif p=='dragon_breath': p='portal'
    return {'particle':'minecraft:'+p if ':' not in p else p,'count':count,'spread':spread,'speed':speed,'shape':shape}
def cue(time,anchor,particles=None,sound=None,off=(0,0,0)):
    c={'time':time,'anchor':anchor}
    if off!=(0,0,0): c['offset']=list(off)
    if sound: c['sound']=sound
    if particles: c['particles']=particles
    return c

def sound_of(cls,name):
    p=V+f'{cls}/{name}.json'
    for c in json.load(open(p))['cues']:
        if 'sound' in c: return c['sound']
def write(cls,name,dur,actors,cues):
    snd=sound_of(cls,name)
    cues=[cue(0,'source',sound=snd)]+cues
    # keep the sound on the anchor the file already used
    old=json.load(open(V+f'{cls}/{name}.json'))
    for c in old['cues']:
        if 'sound' in c: cues[0]['anchor']=c['anchor']; break
    dur=max([dur]+[a['start']+a['duration'] for a in actors]+[c['time']+1 for c in cues])
    json.dump({'duration':dur,'actors':actors,'cues':cues},open(V+f'{cls}/{name}.json','w'),indent='\t')

S={ # class styles: main colour, accent colour, motif texture, particles
 'bulwark': dict(a='#7FA8C9',b='#FFD86B',motif='hex_ring',p1='end_rod',p2='cloud',p3='crit'),
 'drifter': dict(a='#5FD0B0',b='#E8FFF4',motif='spiral',p1='cloud',p2='end_rod',p3='sweep_attack'),
 'mirage':  dict(a='#B07CE0',b='#F0D8FF',motif='rune_ring',p1='witch',p2='reverse_portal',p3='large_smoke'),
 'marauder':dict(a='#E0583C',b='#FFC060',motif='star',p1='flame',p2='large_smoke',p3='crit'),
 'farsight':dict(a='#4FD8C8',b='#E8FF9A',motif='crosshair',p1='end_rod',p2='electric_spark',p3='crit'),
 'hermit':  dict(a='#8A6AE8',b='#FF9AE0',motif='web',p1='enchant',p2='witch',p3='dragon_breath'),
 'wraith':  dict(a='#8FE8D8',b='#FFFFFF',motif='rune_ring',p1='soul_fire_flame',p2='soul',p3='sculk_soul'),
}
def stages(c):
    s=S[c]; a,b,m=s['a'],s['b'],s['motif']
    # equip: a rune circle opens under the feet and a thin light column rises
    write(c,'equip',30,[
        actor('disc',m,'source_feet',28,grow(0,27,0.3,2.4),a,0.85,2,10,spin=4),
        actor('disc','rune_ring','source_feet',26,grow(0,25,2.0,0.8),b,0.7,2,8,spin=-6,start=2),
        actor('column','beam','source_feet',26,grow(0,25,0.35,0.35,y=0),a,0.55,4,12)],
        [cue(0,'source',burst(s['p1'],14,0.9,0.05,'inward')),cue(3,'source',burst('end_rod',18,0.7,0.08,'rise')),cue(6,'source',burst(s['p2'],16,1.4,0.1,'ring'))])
    # ascend: a larger circle, a rising column and a flash of light
    write(c,'ascend',46,[
        actor('disc',m,'source_feet',40,grow(0,39,0.4,4.2),a,0.9,2,12,spin=3),
        actor('disc','rune_ring','source_feet',32,grow(0,31,0.5,5.0),b,0.7,2,10,spin=-5,start=4),
        actor('disc','star','source_feet',22,grow(0,21,0.4,3.4),b,0.9,2,10,start=12),
        actor('column','beam','source_feet',38,[key(0,(0,0,0),0.6,'out'),key(14,(0,0,0),0.8,'out'),key(37,(0,0,0),0.4,'in')],a,0.6,5,16,spin=4,start=6)],
        [cue(0,'source',burst(s['p1'],30,3.0,0.15,'inward')),cue(12,'source',burst('flash',1,0.2,0.0,'scatter')),
         cue(12,'source',burst(s['p2'],36,2.5,0.2,'ring')),cue(14,'source',burst('end_rod',24,1.2,0.12,'rise'))])
    # avatar: the Soul takes: sphere, shard crown, column and shockwaves
    write(c,'avatar',72,[
        actor('disc',m,'source_feet',44,grow(0,43,0.5,8.0),a,0.9,2,14,spin=2),
        actor('disc','rune_ring','source_feet',44,grow(0,43,0.5,6.0),b,0.75,2,12,spin=-4,start=6),
        actor('disc','star','source_feet',28,grow(0,27,1.0,7.0),b,0.95,2,12,start=18),
        actor('gyro','ring','source',40,grow(0,39,0.3,5.5,y=0),b,0.7,2,22,spin=7,start=16),
        actor('shards','shard','source_feet',34,grow(0,33,0.5,2.2,y=0),a,0.9,2,16,spin=3,start=18),
        actor('column','beam','source_feet',58,[key(0,(0,0,0),0.5,'out'),key(18,(0,0,0),1.0,'out'),key(57,(0,0,0),0.6,'in')],a,0.65,6,22,spin=3,start=8),
        actor('column','beam','source_feet',44,[key(0,(0,0,0),0.3,'out'),key(40,(0,0,0),0.7,'out')],b,0.7,6,20,spin=-5,start=14)],
        [cue(0,'source',burst(s['p1'],40,5.0,0.15,'inward')),cue(16,'source',burst('flash',1,0.2,0.0,'scatter')),
         cue(16,'source',burst('totem_of_undying',40,1.5,0.3,'scatter')),cue(18,'source',burst(s['p2'],40,4.0,0.25,'ring')),
         cue(20,'source',burst('end_rod',30,1.5,0.15,'rise')),cue(26,'source',burst(s['p3'],20,2.0,0.1,'scatter'))])
for c in S: stages(c)

# ---------------- Bulwark
a,b='#7FA8C9','#FFD86B'
write('bulwark','utility',64,[ # Windburst: a standing gale
    actor('gyro','ring','target',62,[key(0,(0,1,0),1.0),key(8,(0,1,0),7.0,'out')],a,0.5,2,12,spin=5),
    actor('gyro','ring','target',60,[key(2,(0,1,0),1.0),key(10,(0,1,0),5.0,'out')],'#E8F4FF',0.35,2,12,spin=-8,start=2),
    actor('disc','spiral','target',62,[key(0,(0,1,0),1.0),key(8,(0,1,0),6.0,'out')],'#E8F4FF',0.55,2,12,spin=-9),
    actor('disc','hex_ring','target',62,grow(0,8,0.5,7.0,y=0.06),a,0.55,2,12,spin=1.5),
    actor('slash','crescent','target',60,orbit(5,1.4,0,2,60,3.4),'#E8F4FF',0.6,4,10,face='anchor'),
    actor('slash','crescent','target',60,orbit(5,0.2,120,2,60,3.4),'#E8F4FF',0.6,4,10,face='anchor'),
    actor('slash','crescent','target',60,orbit(5,-0.9,240,2,60,3.4),'#E8F4FF',0.6,4,10,face='anchor')],
    [cue(0,'target',burst('cloud',40,5.0,0.3,'ring'),off=(0,1,0)),cue(0,'target',burst('poof',24,3.0,0.2,'scatter'),off=(0,1,0)),
     cue(20,'target',burst('cloud',24,5.0,0.2,'ring'),off=(0,1,0)),cue(40,'target',burst('cloud',24,5.0,0.2,'ring'),off=(0,1,0))])
write('bulwark','active',30,[ # Sanctuary Dive: the crash
    actor('column','beam','source_feet',12,[key(0,(0,7,0),1.3,'in'),key(5,(0,0,0),1.3,'in')],b,0.9,0,8),
    actor('disc','star','source_feet',22,grow(0,21,0.5,6.0),b,0.95,0,10,start=5),
    actor('disc','hex_ring','source_feet',26,grow(0,25,0.4,5.5),a,0.9,2,12,spin=3,start=5),
    actor('disc','ring','source_feet',16,grow(0,15,0.3,8.0),'#FFFFFF',0.75,0,10,start=5),
    actor('shards','shard','source_feet',22,grow(0,21,0.4,2.2,y=0),a,0.9,0,10,spin=3,start=5)],
    [cue(5,'source',burst('flash',1,0.2,0,'scatter')),cue(5,'source',burst('explosion',6,2.5,0.1,'ring')),
     cue(5,'source',burst('cloud',40,6.0,0.35,'ring')),cue(5,'source',burst('crit',30,2.0,0.4,'scatter')),cue(7,'source',burst('end_rod',24,1.5,0.15,'rise'))])
write('bulwark','slam',26,[
    actor('disc','star','source_feet',18,grow(0,17,0.4,3.6),b,0.95,0,8),
    actor('disc','hex_ring','source_feet',22,grow(0,21,0.3,4.6),a,0.9,0,10,spin=2),
    actor('shards','shard','source_feet',18,grow(0,17,0.3,1.8,y=0),a,0.9,0,8,spin=3)],
    [cue(0,'source',burst('explosion',4,2.0,0.1,'ring')),cue(0,'source',burst('cloud',24,4.0,0.3,'ring')),cue(0,'source',burst('crit',18,1.5,0.35,'scatter'))])
write('bulwark','sanctuary',172,[ # a held dome around the caster
    actor('gyro','ring','source',170,[key(0,(0,0,0),0.5),key(12,(0,0,0),11.0,'out')],b,0.35,6,16,spin=2),
    actor('disc','hex_ring','source_feet',170,grow(0,12,0.5,11.0),b,0.6,6,16,spin=1),
    actor('disc','hex_ring','source_feet',170,grow(0,14,0.4,6.5),a,0.5,6,16,spin=-2.5),
    actor('column','beam','source_feet',170,[key(0,(0,0,0),0.6),key(14,(0,0,0),0.9)],b,0.3,10,20,spin=2)],
    [cue(0,'source',burst('end_rod',40,10.0,0.1,'ring')),cue(0,'source',burst('flash',1,0.2,0,'scatter'))]+
    [cue(t,'source',burst('end_rod',20,8.0,0.05,'rise')) for t in range(20,160,24)])

# ---------------- Drifter
a,b='#5FD0B0','#E8FFF4'
write('drifter','utility',26,[ # the claw flies out and bites
    actor('bolt','shard','source',9,[key(0,(0,0,0),1.2,'linear',anchor='source'),key(8,(0,0,0),1.2,'out',anchor='target')],b,1.0,0,2,face='travel',trail=('minecraft:end_rod',1)),
    actor('disc','chevrons','source_feet',18,[key(0,(0,0.06,0.5),0.8),key(16,(0,0.06,3.5),1.6)],a,0.8,2,8),
    actor('disc','star','target_feet',16,grow(0,15,0.3,2.8),b,0.9,0,8,start=8),
    actor('disc','spiral','target_feet',20,grow(0,19,0.4,3.0),a,0.8,0,10,spin=-12,start=8)],
    [cue(0,'source',burst('cloud',14,1.0,0.1,'scatter')),cue(8,'target',burst('crit',22,1.2,0.3,'scatter')),cue(8,'target',burst('sweep_attack',2,0.6,0,'scatter'))])
write('drifter','wind',32,[ # Second Wind: the cheated death
    actor('disc','spiral','source_feet',28,grow(0,27,0.5,5.5),a,0.85,2,10,spin=14),
    actor('disc','spiral','source_feet',26,grow(0,25,0.4,4.0),b,0.7,2,10,spin=-18,start=3),
    actor('column','beam','source_feet',26,[key(0,(0,0,0),0.5),key(12,(0,0,0),0.9),key(25,(0,0,0),0.5)],b,0.6,3,12,spin=10),
    actor('gyro','ring','source',24,grow(0,23,0.4,2.6,y=0),a,0.6,2,10,spin=9,start=4)],
    [cue(0,'source',burst('cloud',40,2.5,0.3,'ring')),cue(2,'source',burst('totem_of_undying',30,1.2,0.3,'scatter')),cue(4,'source',burst('end_rod',24,1.0,0.15,'rise'))])
write('drifter','active',34,[ # Siege Spike: the spike falls and lands
    actor('bolt','shard','target',8,[key(0,(0,14,0),3.0,'in'),key(6,(0,0,0),3.0,'in')],a,1.0,0,2,face='travel',trail=('minecraft:cloud',1)),
    actor('column','beam','target',10,[key(0,(0,0,0),0.7),key(8,(0,0,0),0.7)],b,0.7,2,6,start=0),
    actor('disc','star','target',22,grow(0,21,0.5,6.0,y=0.08),b,0.95,0,10,start=6),
    actor('disc','chevrons','target',22,grow(0,21,0.4,5.0,y=0.07),a,0.8,0,10,spin=6,start=6),
    actor('disc','ring','target',16,grow(0,15,0.3,8.0,y=0.06),'#FFFFFF',0.75,0,10,start=6),
    actor('shards','shard','target',24,grow(0,23,0.4,2.2,y=0),a,0.9,0,12,spin=3,start=6)],
    [cue(6,'target',burst('flash',1,0.2,0,'scatter')),cue(6,'target',burst('explosion',6,2.5,0.1,'ring')),cue(6,'target',burst('cloud',44,6.0,0.35,'ring')),cue(6,'target',burst('crit',30,2.0,0.4,'scatter'))])

# ---------------- Mirage
a,b='#B07CE0','#F0D8FF'
write('mirage','dodge',26,[ # Twin Step: an afterimage and a puff of smoke
    actor('slash','crescent','source',16,[key(0,(0,0,0.6),1.6),key(14,(0,0,1.6),2.4,'out')],b,0.8,0,10),
    actor('disc','chevrons','source_feet',20,[key(0,(0,0.06,0),0.8),key(18,(0,0.06,-2.5),1.5)],a,0.8,2,10),
    actor('disc','rune_ring','source_feet',22,grow(0,21,0.4,2.4),a,0.7,2,10,spin=-8)],
    [cue(0,'source',burst('large_smoke',20,1.0,0.08,'scatter')),cue(0,'source',burst('witch',20,1.2,0.2,'scatter')),cue(2,'source',burst('reverse_portal',20,1.4,0.15,'inward'))])
write('mirage','strike',24,[ # Echo's ambush: a crossing slash
    actor('slash','crescent','source',14,[key(0,(0,0.2,1.0),1.4),key(12,(0,0.2,1.6),3.0,'out')],'#FFFFFF',0.95,0,8),
    actor('slash','crescent','source',14,[key(0,(0,-0.2,1.0),1.1),key(12,(0,-0.2,1.5),2.4,'out')],a,0.8,0,8,start=2),
    actor('disc','star','source_feet',16,grow(0,15,0.3,2.4),b,0.9,0,8)],
    [cue(0,'source',burst('crit',28,1.2,0.4,'scatter')),cue(0,'source',burst('witch',20,1.0,0.2,'scatter')),cue(1,'source',burst('sweep_attack',1,0.4,0,'scatter'))])
write('mirage','utility',40,[ # Echo: ripples travelling to the target
    actor('crystal','shard','source',10,[key(0,(0,0,0),1.6,'linear',anchor='source'),key(9,(0,0,0),1.6,'out',anchor='target')],b,1.0,0,2,face='travel',trail=('minecraft:witch',1),),
    actor('disc','rune_ring','target_feet',30,grow(0,29,0.3,3.2),a,0.85,0,12,spin=5,start=8),
    actor('disc','rune_ring','target_feet',26,grow(0,25,0.3,2.4),b,0.75,0,10,spin=-7,start=12),
    actor('disc','rune_ring','target_feet',22,grow(0,21,0.3,1.6),a,0.7,0,10,spin=9,start=16),
    actor('gyro','ring','target',24,grow(0,23,0.5,1.8,y=0),b,0.5,2,10,spin=8,start=8)],
    [cue(8,'target',burst('reverse_portal',24,1.2,0.2,'inward')),cue(10,'target',burst('witch',30,1.5,0.3,'ring')),cue(12,'target',burst('crit',16,1.0,0.3,'scatter'))])
write('mirage','active',34,[ # Vanishing Act: implosion into nothing
    actor('gyro','ring','source',22,[key(0,(0,0,0),3.2,'in'),key(20,(0,0,0),0.1,'in')],a,0.8,0,6,spin=-12),
    actor('disc','rune_ring','source_feet',26,[key(0,(0,0.05,0),3.0,'in'),key(24,(0,0.05,0),0.3,'in')],b,0.85,2,8,spin=10),
    actor('disc','star','source_feet',16,grow(0,15,0.3,3.0),a,0.8,0,8,start=18)],
    [cue(0,'source',burst('reverse_portal',44,3.0,0.2,'inward')),cue(10,'source',burst('large_smoke',30,1.0,0.1,'scatter')),cue(18,'source',burst('flash',1,0.2,0,'scatter')),cue(18,'source',burst('witch',30,1.2,0.3,'ring'))])

# ---------------- Marauder
a,b='#E0583C','#FFC060'
write('marauder','utility',26,[ # Counterpunch: the strike lands
    actor('disc','star','source_feet',18,grow(0,17,0.4,3.8),b,0.95,0,8),
    actor('disc','ring','source_feet',16,grow(0,15,0.3,5.0),a,0.9,0,8),
    actor('slash','crescent','source',14,[key(0,(0,0.1,1.2),1.8),key(12,(0,0.1,2.0),3.4,'out')],'#FFFFFF',0.95,0,8),
    actor('shards','shard','source_feet',18,grow(0,17,0.3,2.0,y=0),a,0.9,0,8,spin=3)],
    [cue(0,'source',burst('crit',30,1.5,0.45,'scatter')),cue(0,'source',burst('flame',20,1.4,0.15,'ring')),cue(0,'source',burst('explosion',2,0.8,0.0,'scatter')),cue(2,'source',burst('poof',16,1.6,0.15,'ring'))])
write('marauder','active',186,[ # Grave Banner: a burning sphere that follows
    actor('gyro','ring','source',184,[key(0,(0,0,0),0.5),key(12,(0,0,0),12.0,'out')],a,0.3,6,20,spin=1.5),
    actor('disc','star','source_feet',184,grow(0,14,0.5,12.0),a,0.45,6,20,spin=-1.5),
    actor('disc','rune_ring','source_feet',184,grow(0,14,0.4,8.0),b,0.55,6,20,spin=2.5),
    actor('column','beam','source_feet',184,[key(0,(0,0,0),0.7),key(14,(0,0,0),1.1)],a,0.32,10,24,spin=2)],
    [cue(0,'source',burst('flame',50,9.0,0.15,'ring')),cue(0,'source',burst('flash',1,0.2,0,'scatter'))]+
    [cue(t,'source',burst('soul_fire_flame',22,7.0,0.08,'rise')) for t in range(16,180,20)]+
    [cue(t,'source',burst('large_smoke',10,7.0,0.05,'rise')) for t in range(26,180,40)])

# ---------------- Farsight
a,b='#4FD8C8','#E8FF9A'
write('farsight','utility',28,[ # Mark Dash: a chevron burst forward and a reticle
    actor('disc','chevrons','source_feet',20,[key(0,(0,0.06,0),0.9),key(18,(0,0.06,5.0),1.8)],a,0.85,2,8),
    actor('disc','chevrons','source_feet',20,[key(0,(0,0.07,0),0.9),key(18,(0,0.07,3.0),1.4)],b,0.7,2,8,start=3),
    actor('disc','crosshair','source_feet',24,grow(0,23,2.8,0.9),b,0.9,2,8,spin=6),
    actor('disc','star','source_feet',16,grow(0,15,0.3,2.2),a,0.8,0,8,start=10)],
    [cue(0,'source',burst('end_rod',22,1.2,0.25,'scatter')),cue(0,'source',burst('electric_spark',20,1.0,0.3,'scatter')),cue(8,'source',burst('crit',14,1.0,0.3,'ring'))])
write('farsight','active',32,[ # Piercing Shot: lock-on closes and the shot lands
    actor('disc','crosshair','target',12,grow(0,11,3.4,0.8,y=0.08),b,0.95,2,2,spin=12),
    actor('column','beam','target',12,[key(0,(0,0,0),0.4),key(10,(0,0,0),0.5)],a,0.8,2,4,start=6),
    actor('disc','star','target',22,grow(0,21,0.4,4.0,y=0.08),a,0.95,0,10,start=10),
    actor('disc','ring','target',16,grow(0,15,0.3,5.5,y=0.06),'#FFFFFF',0.75,0,10,start=10),
    actor('shards','shard','target',22,grow(0,21,0.3,2.4,y=0),b,0.9,0,10,spin=3,start=10)],
    [cue(10,'target',burst('flash',1,0.2,0,'scatter')),cue(10,'target',burst('electric_spark',36,2.0,0.4,'scatter')),cue(10,'target',burst('end_rod',24,1.5,0.18,'rise')),cue(10,'target',burst('crit',24,2.5,0.3,'ring'))])

# ---------------- Hermit
a,b='#8A6AE8','#FF9AE0'
write('hermit','utility',34,[ # Cocktail: the vial shatters
    actor('disc','star','target',22,grow(0,21,0.3,3.0,y=0.08),b,0.95,0,10),
    actor('disc','web','target',26,grow(0,25,0.4,3.4,y=0.07),a,0.9,0,10,spin=7),
    actor('shards','shard','target',20,grow(0,19,0.3,1.8,y=0),b,0.9,0,8,spin=4),
    actor('crystal','shard','target',24,[key(0,(0,0.2,0),1.2),key(22,(0,2.0,0),0.4,'out')],b,0.9,0,10,spin=18)],
    [cue(0,'target',burst('flash',1,0.2,0,'scatter')),cue(0,'target',burst('witch',32,1.6,0.35,'scatter')),cue(0,'target',burst('enchant',30,1.4,0.2,'rise')),cue(2,'target',burst('dragon_breath',16,1.8,0.06,'ring'))])
write('hermit','active',66,[ # Threaded Pages: a web of thread spreads over the area
    actor('disc','web','target',64,grow(0,8,1.0,14.0,y=0.06),a,0.55,2,14,spin=1.2),
    actor('disc','web','target',64,grow(0,10,0.6,10.0,y=0.5),b,0.4,2,14,spin=-2),
    actor('disc','rune_ring','target',64,grow(0,8,0.8,14.0,y=0.07),b,0.5,2,14,spin=2.5),
    actor('disc','spiral','target',64,grow(0,10,0.6,12.0,y=0.08),a,0.35,2,14,spin=-5),
    actor('gyro','ring','target',60,[key(0,(0,0.8,0),0.6),key(10,(0,0.8,0),6.0,'out')],a,0.35,2,14,spin=4)],
    [cue(0,'target',burst('enchant',50,12.0,0.2,'ring')),cue(0,'target',burst('witch',40,10.0,0.3,'scatter')),cue(0,'target',burst('flash',1,0.2,0,'scatter'))]+
    [cue(t,'target',burst('enchant',24,10.0,0.1,'rise')) for t in (14,28,42)])

# ---------------- Wraith
a,b='#8FE8D8','#FFFFFF'
write('wraith','utility',48,[ # Call the Fallen: columns of soul fire at the ring of the dead
    actor('disc','rune_ring','source_feet',44,grow(0,12,0.5,5.0),a,0.85,2,14,spin=-3),
    actor('disc','spiral','source_feet',40,grow(0,10,0.4,4.0),b,0.6,2,14,spin=6)]+
    [actor('column','beam','source_feet',36,[key(0,(round(math.cos(math.radians(72*k))*2.6,2),0,round(math.sin(math.radians(72*k))*2.6,2)),0.2,'linear'),
                                             key(10,(round(math.cos(math.radians(72*k))*2.6,2),0,round(math.sin(math.radians(72*k))*2.6,2)),0.8,'out'),
                                             key(35,(round(math.cos(math.radians(72*k))*2.6,2),0,round(math.sin(math.radians(72*k))*2.6,2)),0.5,'in')],a,0.65,3,14,spin=5,start=4+k*3) for k in range(5)],
    [cue(0,'source',burst('soul',30,3.0,0.15,'inward')),cue(4,'source',burst('soul_fire_flame',40,3.0,0.12,'ring')),cue(10,'source',burst('sculk_soul',20,2.5,0.1,'rise')),cue(16,'source',burst('flash',1,0.2,0,'scatter'))])
write('wraith','active',66,[ # Immortal March: a halo of deathless light
    actor('disc','rune_ring','target',64,grow(0,10,0.8,12.0,y=0.06),a,0.55,2,14,spin=2),
    actor('disc','rune_ring','target',64,grow(0,12,0.6,8.0,y=0.07),b,0.5,2,14,spin=-3),
    actor('gyro','ring','target',62,[key(0,(0,1,0),0.5),key(10,(0,1,0),5.0,'out')],b,0.4,2,16,spin=5),
    actor('column','beam','target',64,[key(0,(0,0,0),0.6),key(12,(0,0,0),1.1)],a,0.5,4,20,spin=3),
    actor('shards','shard','target',40,grow(0,39,0.5,3.2,y=0),a,0.7,2,16,spin=2,start=6),
    actor('disc','star','target',24,grow(0,23,0.5,6.0,y=0.08),b,0.9,0,10)],
    [cue(0,'target',burst('soul_fire_flame',50,9.0,0.15,'ring')),cue(0,'target',burst('flash',1,0.2,0,'scatter')),cue(0,'target',burst('totem_of_undying',30,2.0,0.3,'scatter'))]+
    [cue(t,'target',burst('soul',20,8.0,0.08,'rise')) for t in (14,30,46)])
print('written')
