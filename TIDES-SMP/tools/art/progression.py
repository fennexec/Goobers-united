import sys; sys.path.insert(0,'.')
from lib import *
I={}
def add(n,rows,ramp,ramp2=None): I[n]=(rows,ramp,ramp2)
# Seed of Life: a golden seed pod with a living sprout
g=Grid(); g.disc(6,9,4.4,'#')
for (x,y) in[(4,7),(5,7),(4,8),(3,9)]: g.put(x,y,'h')
for y in range(8,13): g.put(6,y,'g') if y!=10 else None
g.put(6,10,'d')
for (x,y) in[(6,5),(6,6),(6,4)]: g.put(x,y,'n')
def leaf(x0,y0,x1,y1):
    n=max(abs(x1-x0),abs(y1-y0)); pts=[(round(x0+(x1-x0)*i/n),round(y0+(y1-y0)*i/n)) for i in range(n+1)]
    for k,(x,y) in enumerate(pts):
        g.put(x,y,'l')
        if 0<k<len(pts)-1: g.put(x,y-1,'L'); g.put(x,y+1,'n')
leaf(6,5,1,1); leaf(6,4,12,0)
for (x,y) in[(11,6),(12,5),(2,12)]: g.put(x,y,'w')
add('seed_of_life',g.rows(),'gold')
# Demon Heart: a horned, cracked heart with an ember core
H=['#...........#','##.........##','.###.....###.','.####...####.','#############','#############','#############','#############','#############','.###########.','..#########..','...#######...','....#####....','.....###.....']
H=[r for r in H]
rows=[list(r) for r in H]
for (x,y,c) in[(6,5,'O'),(6,4,'o'),(5,6,'o'),(7,6,'o'),(6,7,'o'),(5,8,'o'),(6,9,'O'),(3,5,'o'),(9,6,'o'),(8,8,'o')]: rows[y][x]=c
rows[2][2]='2'; rows[2][3]='2'
add('demon_heart',[''.join(r) for r in rows],'demon')
# Soul of the End: a swirling orb with a ring of crystal shards
g=Grid(); g.disc(6,6,5.3,'#')
for y in range(14):
    for x in range(14):
        r=((x-6)**2+(y-6)**2)**0.5
        if 2.6<r<3.5 and g.p[y][x]=='#': g.p[y][x]='x'
for (x,y) in[(5,5),(6,5),(5,6),(6,6),(7,6),(6,7)]: g.put(x,y,'X')
for (x,y) in[(3,3),(4,3),(3,4)]: g.put(x,y,'U')
for (x,y) in[(12,1),(1,11),(12,10),(0,4)]: g.put(x,y,'X')
g.put(13,0,'w'); g.put(1,12,'w')
add('soul_of_the_end',g.rows(),'orb')
# Stolen Heart: a bright heart bound by a golden chain
H=['.###.....###.','#############','#############','#############','#############','.###########.','..#########..','...#######...','....#####....','.....###.....','......#......']
rows=[list(r) for r in H]
for i,(x,y) in enumerate([(2,1),(3,2),(4,3),(5,4),(6,5),(7,6),(8,7),(9,8),(10,9)]):
    rows[y][x]='G' if i%2==0 else 'g'
for (x,y) in[(3,1),(4,2),(5,3),(6,4),(7,5),(8,6),(9,7),(10,8)]: rows[y][x]=rows[y][x] if rows[y][x] in 'Gg' else 'd'
rows[1][8]='1'; rows[1][9]='1'; rows[2][10]='1'
add('stolen_heart',[''.join(r) for r in rows],'heart')
# Rune of Fate: a stone tablet with a glowing carved rune
S=['..########..','.##########.','############','############','############','############','############','############','############','############','############','.##########.','..########..']
rows=[list(r) for r in S]
for y in range(3,11): rows[y][6]='G'; rows[y][5]='h' if y<6 else 'G'
for (x,y) in[(5,6),(4,5),(3,4),(2,3),(7,6),(8,5),(9,4),(10,3)]: rows[y][x]='G'
for (x,y) in[(2,3),(10,3)]: rows[y][x]='h'
rows[2][2]='X'; rows[2][9]='X'; rows[10][2]='x'; rows[10][9]='x'
add('rune_of_fate',[''.join(r) for r in rows],'stone')
# Ash of Mending: a tied pouch with a puff of pale ash and green sparks
g=Grid(); g.disc(6,10,3.9,'#')
for y in(6,7): 
    for x in range(4,9): g.put(x,y,'#')
for x in range(3,10): g.put(x,5,'G')
g.put(3,4,'#'); g.put(9,4,'#'); g.put(4,4,'#'); g.put(8,4,'#')
for (x,y,c) in[(4,2,'s'),(5,1,'w'),(6,2,'s'),(7,1,'s'),(8,2,'S'),(5,3,'S'),(7,3,'s'),(6,0,'S')]: g.put(x,y,c)
for (x,y) in[(2,2),(10,1),(11,4),(1,5)]: g.put(x,y,'L')
g.put(10,2,'h')
add('ash_of_mending',g.rows(),'brown')
# Totem Shrine: a carved stone column with a gold crown and a glowing socket
S=['...hhhhhhhh...','..GGGGGGGGGG..','..dddddddddd..','...########...','...#kkxxkk#...','...#kxXXxk#...','...########...','....######....','....##g###....','....######....','....##g###....','...########...','..##########..','.############.']
add('totem_shrine',S,'stone')
IMGS={n:icon(*v) for n,v in I.items()}
# The upgrade items use the later designs; the old ones above are kept for reference.
import upgrades
IMGS['seed_of_life']=upgrades.IMGS['seed_b']
IMGS['demon_heart']=upgrades.IMGS['heart_b']
IMGS['soul_of_the_end']=upgrades.IMGS['soul_b']
if __name__=='__main__':
    sheet(list(IMGS.values()),'/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/prog.png',cell=128,cols=7)
