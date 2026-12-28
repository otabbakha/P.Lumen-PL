exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
night=PART=='dunkel'
sh('settings','put','secure','immersive_mode_confirmations','confirmed')
sh('wm','size','1600x960'); sh('wm','density','320'); sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.kind','b'); sh('setprop','debug.cam','53.572478_9.9812_17.2_60_276_0.375_0.55_270'); start('en',night); time.sleep(15); part('Got it') if any(t=='Got it' for t,_ in nodes()) else None
for n,cam in (('1','53.572478_9.9812_17.2_60_276_0.375_0.55_270'),('1b','53.572478_9.9812_17.0_60_272_0.35_0.5_270'),('1c','53.57355_9.97761_17.1_60_345_0.375_0.55_342'),('1d','53.572490_9.9830_16.7_60_278_0.375_0.55_270')):
    sh('setprop','debug.cam',cam)
    for k in 'b0': sh('setprop','debug.kind',k); time.sleep(11); pic(f"navi{n}_{'heute' if k=='0' else '3b'}_{PART}")
sh('wm','size','reset'); sh('wm','density','reset'); sh('setprop','debug.plumen.page','x'); sh('setprop','debug.kind','0'); sh('setprop','debug.cam','""'); start('en',night); tapt('Map'); time.sleep(12); part('Show the map in 3D'); time.sleep(8)
for name,cam in (('nah','53.5762_9.9800_17.0_55_330'),('gedreht','53.5762_9.9800_17.0_55_150'),('blick','53.5752_9.9800_16.3_55_20'),('route','53.5757_9.9790_16.5_55_285')):
    sh('setprop','debug.cam',cam); sh('setprop','debug.way','1' if name=='route' else '0')
    for k in '0ab': sh('setprop','debug.kind',k); time.sleep(11); pic(f"{name}_{'heute' if k=='0' else '3'+k}_{PART}")
print('RES done')
