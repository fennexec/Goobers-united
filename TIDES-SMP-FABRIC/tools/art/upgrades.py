import sys; sys.path.insert(0,'.')
from lib import *
O={}
def add(n,rows,ramp,ramp2=None): O[n]=(rows,ramp,ramp2)
# ---- Seed of Life A: a world-tree acorn, green cap and a golden nut cracked with light
g=Grid()
for y,(a,b) in {5:(2,10),6:(1,11),7:(1,11)}.items():
    for x in range(a,b+1): g.put(x,y,'#')
for (x,y) in[(3,5),(5,6),(7,5),(9,6),(4,7),(6,7),(8,7),(10,7),(2,6)]: g.put(x,y,'6')   # crosshatch on the cap
g.put(6,3,'B'); g.put(6,4,'B'); g.put(5,4,'b')
for (x,y,c) in[(7,3,'L'),(8,2,'L'),(9,1,'l'),(10,1,'L'),(8,3,'n')]: g.put(x,y,c)
nut={8:(2,10),9:(2,10),10:(3,9),11:(3,9),12:(4,8),13:(5,7)}
for y,(a,b) in nut.items():
    for x in range(a,b+1): g.put(x,y,'5' if x<=a+1 else '7' if (x>=b-1 or y>=12) else '6')
for (x,y) in[(6,9),(6,10),(7,11)]: g.put(x,y,'h')
add('seed_a',g.rows(),'green','gold')
# ---- Seed of Life B: an emerald teardrop with a golden core and a sprout
g=Grid()
body=['....##....','...####...','..######..','.########.','.########.','##########','##########','##########','.########.','..######..','...####...']
for dy,row in enumerate(body):
    for dx,ch in enumerate(row):
        if ch=='#': g.put(2+dx,3+dy,'#')
for (x,y,c) in[(4,6,'1'),(4,7,'1'),(5,8,'1'),(5,5,'1'),(9,8,'3'),(9,9,'3'),(8,11,'3')]: g.put(x,y,c)
for (x,y) in[(6,7),(7,7),(6,8),(7,8),(6,6),(7,9)]: g.put(x,y,'G')
g.put(6,7,'h'); g.put(7,7,'h')
for (x,y,c) in[(6,2,'n'),(6,1,'l'),(5,0,'L'),(4,0,'L'),(7,1,'L'),(8,0,'L')]: g.put(x,y,c)
g.put(11,4,'w'); g.put(2,10,'w')
add('seed_b',g.rows(),'green','gold')
# ---- Demon Heart A: a burning heart wound with thorns
rows=['....o...o.....','...oOo.oOo....','....o.o.o.....']
H=['.###.....###.','#############','#############','#############','#############','.###########.','..#########..','...#######...','....#####....','.....###.....','......#......']
rows=[r.ljust(13,'.')[:13] for r in rows]+[r for r in H]
R=[list(r) for r in rows]
for (x,y,c) in[(6,6,'O'),(5,6,'o'),(7,6,'o'),(6,5,'o'),(6,7,'o'),(4,8,'o'),(8,9,'o'),(5,10,'o'),(3,7,'o')]: R[y][x]=c
for (x,y) in[(0,5),(12,5),(1,10),(11,10)]: R[y][x]='k'
for (x,y) in[(0,4),(12,4)]: R[y][x]='k'
for (x,y,c) in[(2,5,'k'),(10,5,'k'),(3,9,'k'),(9,9,'k')]: R[y][x]=c
add('heart_a',[''.join(r) for r in R],'demon')
# ---- Demon Heart B: a red heart held in an iron cage
H=['....SSSS....','...S....S...','.###########.','#############','#############','#############','#############','.###########.','..#########..','...#######...','....#####....','.....###.....','......#......']
R=[list(r.ljust(13,'.')) for r in H]
for (x,y,c) in[(6,6,'O'),(6,5,'o'),(5,7,'o'),(7,7,'o'),(6,8,'o')]: R[y][x]=c
for y in range(2,13):
    for x in (4,8):
        if R[y][x]!='.': R[y][x]='S'
for x in range(13):
    for y in (5,9):
        if R[y][x]!='.': R[y][x]='S'
add('heart_b',[''.join(r) for r in R],'demon')
# ---- Soul of the End A: a watching eye
E=['....kkkkkk....','..kkvvVVvvkk..','.kvVXXXXXXVvk.','kvXXxuUUuxXXvk','kVXxuUkkUuxXVk','kvXXxuUUuxXXvk','.kvVXXXXXXVvk.','..kkvvVVvvkk..','....kkkkkk....']
R=[list(r) for r in E]
R[4][6]='k'; R[4][7]='k'; R[3][6]='k'; R[5][6]='k'; R[3][7]='k'; R[5][7]='k'
for (x,y) in[(4,4),(5,4),(8,4),(9,4)]: R[y][x]='U'
add('soul_a',[''.join(r) for r in R],'orb')
# ---- Soul of the End B: a floating end crystal
g=Grid(); half=[1,2,3,4,5,5,5,5,4,3,2,1]
for dy,hw in enumerate(half):
    for dx in range(-hw,hw):
        x=6+dx; y=1+dy
        g.put(x,y,'1' if dx<-hw//2 else '2' if dx<0 else '3' if dx<hw//2 else '4')
    g.put(6,y,'X') if hw>1 else None
for y in range(5,8):
    for x in range(5,8): g.put(x,y,'X')
g.put(6,6,'w')
for (x,y) in[(0,2),(12,3),(1,9),(11,10),(6,0),(6,13)]: g.put(x,y,'x')
for (x,y) in[(13,0),(0,12)]: g.put(x,y,'w')
add('soul_b',g.rows(),'orb')
IMGS={n:icon(*v) for n,v in O.items()}
if __name__=='__main__':
    sheet(list(IMGS.values()),'/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/upg.png',cell=160,cols=6)
