import sys,time,re,os
M=os.path.dirname(os.path.abspath(__file__))
L={'a':'alice.log','b':'bob.log','s':'server.log'}
D={'a':'run/client/drive.txt','b':'run/client2/drive.txt','s':'server.in'}
marks={}
def send(w,*lines):
    with open(os.path.join(M,D[w]),'a') as f:
        for l in lines: f.write(l+'\n')
def out(w,pattern='DRIVER (?!RUN)|\\[CHAT\\]'):
    with open(os.path.join(M,L[w]),errors='replace') as f: s=f.read()
    pos=marks.get(w,0); marks[w]=len(s)
    return [l for l in s[pos:].splitlines() if re.search(pattern,l)]
def mark():
    for w in L: out(w)
def sleep(t): time.sleep(t)
def srv(*c):
    for x in c: send('s',x)
    sleep(0.4)
def show(label=''):
    sleep(1)
    for w in 'ab':
        for l in out(w): print(label,w,re.sub(r'^\[[\d:]+\] \[[^\]]+\]: ','',l)[:700])
    for l in out('s','Alice|Bob|ERROR|Exception|Unknown|Incorrect'): print(label,'s',l[:300])
