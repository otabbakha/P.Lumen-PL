exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
night=PART=='dunkel'
sh('wm','size','1600x960'); sh('wm','density','320'); sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.kind','b'); sh('setprop','debug.cam','53.572478_9.9812_17.2_60_285_0.375_0.55_270'); start('en',night); time.sleep(15)
for n,cam in (('1','53.572478_9.9812_17.2_60_285_0.375_0.55_270'),('2','53.572500_9.9822_16.8_60_300_0.375_0.55_270'),('3','53.57355_9.97781_17.0_60_10_0.375_0.55_340'),('4','53.572478_9.9807_17.4_58_300_0.375_0.5_270')):
    sh('setprop','debug.cam',cam)
    for k in ('b0' if n in '14' else 'b'): sh('setprop','debug.kind',k); time.sleep(11); pic(f"navi{n}_{'heute' if k=='0' else '3b'}_{PART}")
sh('wm','size','reset'); sh('wm','density','reset'); sh('setprop','debug.plumen.page','x'); sh('setprop','debug.kind','0'); sh('setprop','debug.cam','""'); start('en',night); tapt('Map'); time.sleep(12); part('Show the map in 3D'); time.sleep(8)
for name,cam in (('nah','53.5762_9.9800_17.0_55_330'),('blick','53.5752_9.9800_16.3_55_20')):
    sh('setprop','debug.cam',cam)
    for k in '0ab': sh('setprop','debug.kind',k); time.sleep(11); pic(f"{name}_{'heute' if k=='0' else '3'+k}_{PART}")
print('RES done')
