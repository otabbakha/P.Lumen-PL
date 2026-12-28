exec(open('smokehead.py').read())
import re
sh('wm','size','1080x2340'); sh('wm','density','450')
def box(t):
    for _ in range(9):
        h=[b for x,b in nodes() if x==t]
        if h and h[-1][3]<1950: return h[-1]
        sh('input','swipe','540','1500','540','1000','600'); time.sleep(1.5)
def log(cmds):
    sh('logcat','-c'); sh(cmds); time.sleep(1.2)
    return [l for l in sh('logcat','-d','-v','time','-s','SEG').splitlines() if 'SEG' in l]
def hits(r,w): return sum(f'pick {w}' in l for l in r)
for v in ('tipsold','tips'):
    sh('setprop','debug.plumen.page',v); start('en',True); time.sleep(4)
    b=box('All'); y=box('Year'); print('RES',v,b,y)
    if not b: print('RES !! no All',[x for x,_ in nodes()]); continue
    cx,cy=(b[0]+b[2])//2,(b[1]+b[3])//2; yx=(y[0]+y[2])//2
    reset=f'input tap {yx} {cy}; sleep 0.6'
    r=log(reset+f'; input tap {cx} {cy}'); print('RES first',*r,sep='\nRES   ')
    n=sum(hits(log(reset+f'; input tap {cx} {cy}'),'ALL') for _ in range(10)); print('RES',v,'tap',n,'/10')
    for dx,dy in ((10,0),(18,0),(26,0),(34,0),(45,0),(60,0),(-26,0),(-34,0),(-60,0),(20,20),(30,15),(0,18),(0,30),(0,45)):
        n=0
        for ms in (60,90,120,160): n+=hits(log(reset+f'; input swipe {cx} {cy} {cx+dx} {cy+dy} {ms}'),'ALL')
        print('RES',v,'drift',dx,dy,n,'/4')
    for wait in ('0.05','0.2','0.4','0.8','1.5'):
        n=sum(hits(log(reset+f'; input swipe 540 1700 540 1690 60; input swipe 540 1500 540 1560 40; sleep {wait}; input tap {cx} {cy}'),'ALL') for _ in range(3)); print('RES',v,'after small scroll',wait,n,'/3')
        b=box('All'); cy=(b[1]+b[3])//2; reset=f'input tap {yx} {cy}; sleep 0.6'
    r=log(f'input swipe 850 {cy} 250 {cy} 200'); time.sleep(1); print('RES',v,'long swipe',r,[x for x,_ in nodes()][:6])
print('RES done')
