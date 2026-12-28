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
    for k in '0ab': sh('setprop','debug.kind',k); time.sleep(14); pic(f"{name}_{'heute' if k=='0' else '3'+k}_{PART}")
sh('setprop','debug.kind','b'); sh('setprop','debug.way','0')
for z in ('16.4','16.9','17.1','17.6','18.2'): sh('setprop','debug.cam',f'53.5762_9.9800_{z}_55_330'); time.sleep(9); pic(f"zoom{z.replace('.','')}_3b_{PART}")
for k in '0ab':
    sh('setprop','debug.kind',k); sh('setprop','debug.cam','53.5762_9.9800_16.5_55_330'); time.sleep(10); sh('dumpsys','gfxinfo','app.plumen','reset')
    for _ in range(6): sh('input','swipe','540','1500','400','900','600'); time.sleep(.3)
    o=subprocess.run(['adb','shell','dumpsys','gfxinfo','app.plumen'],capture_output=True,text=True).stdout
    print('RES gfx',k,[l.strip() for l in o.splitlines() if 'Total frames' in l or 'Janky frames:' in l or '50th' in l or '90th' in l][:4])
print('RES done')
