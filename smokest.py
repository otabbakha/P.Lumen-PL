exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
night=PART=='dunkel'
sh('setprop','debug.cam','""'); sh('setprop','debug.way','0'); sh('setprop','debug.kind','0'); start('en',night); tapt('Map'); time.sleep(12); part('Show the map in 3D'); time.sleep(10)
for name,cam,way in (('nah','53.5762_9.9800_17.0_55_330','0'),('gedreht','53.5762_9.9800_17.0_55_150','0'),('blick','53.5752_9.9800_16.3_55_20','0'),('route','53.5757_9.9790_16.5_55_285','1')):
    sh('setprop','debug.cam',cam); sh('setprop','debug.way',way)
    for k in '0123': sh('setprop','debug.kind',k); time.sleep(14); pic(f"{name}_{'heute' if k=='0' else k}_{PART}")
print('RES done')
