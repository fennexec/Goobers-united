import sys; sys.path.insert(0,'.')
from lib import *
H={}
def add(name,rows,ramp,ramp2=None): H[name]=(rows,ramp,ramp2)
# ---- Bulwark
add('bulwark_passive',['############','############','####GGGG####'.replace('GGGG','GGGG'),'###GGGGGG###','####GGGG####','####GGGG####','.####GGGG###'.replace('.####GGGG###','.####GG####.'),'.####GG####.','..###GG###..','...##GG##...','....####....','.....##.....'],'blue')
add('bulwark_skill',['.mmmmmmmmmm.','m..........m','m.mmmmmmmm.m','m.m......m.m','m.m.wwww.m.m','m.m.w....m.m','m.m.wwwwww.m','m.m........m','m.mmmmmmmmmm','.m.........'],'blue')
add('bulwark_ultimate',['...mmmmmm...','.mm......mm.','m....GG....m','m....GG....m','m..GGGGGG..m','m...GGGG...m','m....GG....m','.....GG.....'],'blue')
# ---- Drifter
add('drifter_passive',['.RRR..RRR.','RQRRRRRRRR','RRRRRRRRRR','RRRRRRRRRR','.RRRRRRRR.','..RRRRRR..','...RRRR...','....RR....'],'red')
add('drifter_skill',['S...S...S','S...S...S','SS..S..SS','.SS.S.SS.','..SSSSS..','...SSS...','....S....','....S....','...SSS...','...S.S...','...SSS...'],'teal')
add('drifter_ultimate',['..########..','..########..','...######...','....####....','..y.####.y..','....####....','.y...##...y.','.....##.....','......#.....'],'teal')
# ---- Mirage
add('mirage_passive',['##..22','.##..22','..##..22','...##..22','..##..22','.##..22','##..22'],'purple','purple')
add('mirage_skill',['...pppp...','..p....p..','.p.pppp.p.','.p.p..p.p.','.p.pwwp.p.','.p.pppp.p.','..p....p..','...pppp...'],'purple')
add('mirage_ultimate',['...######...','..########..','.##########.','.##kk##kk##.','.##########.','.##########.','.##########.','.##########.','.###.##.###.','.##..##..##.'],'purple')
# ---- Marauder
add('marauder_passive',['.##.##.##.##.','############','############','############','.##########.','..########..','..########..','...######...'],'red')
add('marauder_skill',['...y...y...','....y.y....','.y..yyy..y.','..yyyRyyy..','.y..yyy..y.','....y.y....','...y...y...'],'red')
add('marauder_ultimate',['Gg.........','B########..','B########..','B#kk##kk#..','B#########.','B.#######..','B..#####...','B...###....','B....#.....','B..........','B..........','B..........'],'red')
# ---- Farsight
add('farsight_passive',['...kkkkkkkk...','.kkwwwwwwwwkk.','kwwwwccccwwwwk','kwwwwckkcwwwwk','kwwwwckkcwwwwk','kwwwwccccwwwwk','.kkssssssssskk'[:14],'...kkkkkkkk...'],'green')
add('farsight_skill',['......R......','...RRRRRRR...','..R...R...R..','.R....R....R.','.R....R....R.','RRRR.RwR.RRRR','.R....R....R.','.R....R....R.','..R...R...R..','...RRRRRRR...','......R......'],'green')
g=Grid(); g.line(1,12,10,3,'B'); g.line(2,12,11,3,'b')
for (x,y) in[(10,2),(11,2),(11,3),(12,2),(12,1),(11,1),(10,3),(11,4)]: g.put(x,y,'S')
g.put(12,1,'w'); g.put(11,2,'s'); g.put(10,3,'s')
for (x,y) in[(0,13),(1,12),(2,13),(0,11),(1,11),(2,11),(1,13),(3,12),(0,12)]: g.put(x,y,'l')
g.put(1,12,'L')
add('farsight_ultimate',g.rows(),'green')
# ---- Hermit
add('hermit_passive',['..RR....cc....','.RRRR..cccc...','.RQRR..cCcc...','.RRRR..cccc...','..RR....cc....','......GG......','.....GGGG.....','.....GhGG.....','.....GGGG.....','......GG......'],'violet')
add('hermit_skill',['...BBBB...','...swws...','...s..s...','...s..s...','..s....s..','.s..22..s.','.s.2222.s.','.s.2222.s.','.ss2222ss.','..ssssss..'],'violet')
add('hermit_ultimate',['.####....####.','#wwwww##wwwww#','#wkkkw##wkkkw#','#wwwww##wwwwR#','#wkkkw##RRkkw#','#wwwwRRRwwwww#','#wkkkw##wkkkw#','#wwwww##wwwww#','.####....####.'],'violet')
# ---- Wraith
add('wraith_passive',['..wwwwwwww..','.wwwwwwwwww.','wwwwwwwwwwww','wwkkwwwwkkww','wwkkwwwwkkww','wwwwwkkwwwww','.wwwwkkwwww.','..wwwwwwww..','...wkwkwk...','...wwwwww...'],'pale')
add('wraith_skill',['......c.....','.....cc.....','....ccc.....','...cccc.c...','..ccaccccc..','..ccaacccc..','.ccaaaccccc.','.ccaaaaaccc.','.cccaaaaacc.','..ccccccc...'],'pale')
add('wraith_ultimate',['...aaaa...','..a....a..','..a....a..','..a....a..','...aaaa...','....aa....','.aaaaaaaa.','.aaaaaaaa.','....aa....','....aa....','....aa....','....aa....'],'pale')
IMGS={n:icon(*v) for n,v in H.items()}
if __name__=='__main__':
    sheet(list(IMGS.values()),'/tmp/claude-1000/-home-grimm/547eb8f2-2cd6-42d6-a34b-1611f42bf376/scratchpad/hud.png',cell=96,cols=6)
    print(list(IMGS))
