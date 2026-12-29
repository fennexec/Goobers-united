import sys; sys.path.insert(0,'.')
from lib import *
BASE=['....######....','....######....','....######....','....######....','....######....','##############','##############','....######....','....######....','....######....','....######....','....######....']
def make(face,chest,ramp,ramp2=None):
    rows=[list(r) for r in BASE]
    for (x,y,ch) in face+chest: rows[y][x]=ch
    return icon([''.join(r) for r in rows],ramp,ramp2)
def line(y,s,x0=5): return [(x0+i,y,c) for i,c in enumerate(s)]
T={}
def emb(rows,x0=5,y0=7): return [(x0+x,y0+y,ch) for y,r in enumerate(rows) for x,ch in enumerate(r) if ch!='.']
T['arbiter']=make(line(2,'kkkk'),emb(['.wS.','.wS.','GGGG','.Bb.','.Bb.']),'gold')
T['bulwark']=make(line(2,'kkkk')+line(3,'KKKK'),emb(['wwww','w33w','w33w','.ww.']),'blue')
T['drifter']=make(line(2,'kkkk')+[(5,3,'K'),(8,3,'K')],emb(['.ww.','.w.w','...w','w..w','.ww.']),'teal')
T['mirage']=make(line(2,'k..k')+line(3,'.kk.'),emb(['pppp','kppk','pppp','.pp.']),'purple')
T['marauder']=make(line(2,'kkkk')+line(1,'2..2'),emb(['.ww.','wwww','wRRw','wwww','.ww.']),'red')
T['farsight']=make(line(2,'kwwk')+[(6,2,'c'),(7,2,'c')],emb(['.ww.','wckw','.ww.'],y0=8),'green')
T['hermit']=make(line(2,'kkkk')+[(4,1,'3'),(9,1,'3')],emb(['.ww.','.ww.','wppw','wppw','wwww']),'violet')
T['wraith']=make(line(2,'k..k')+[(5,3,'k'),(8,3,'k'),(6,2,'a'),(7,2,'a')],emb(['.www.','wkwkw','wwwww','.wkw.','.w.w.'],x0=4),'pale')
if __name__=='__main__':
    sheet(list(T.values()),'/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/totems.png',cell=128)
