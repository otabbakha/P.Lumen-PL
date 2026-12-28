exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
for night in(True,False):
    sh('setprop','debug.cam','""'); sh('setprop','debug.way','0'); sh('setprop','debug.kind','0'); start('en',night); tapt('Map'); time.sleep(12); part('Show the map in 3D'); time.sleep(10)
    sh('setprop','debug.cam','53.5762_9.9800_17.0_55_330')
    for k in '0B': sh('setprop','debug.kind',k); time.sleep(18); pic(f"nah_{'heute' if k=='0' else 'B2'}_{'dunkel' if night else 'hell'}")
