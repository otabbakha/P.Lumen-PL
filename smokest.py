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
sh('wm','size','1600x960'); sh('wm','density','320'); sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.kind','n'); sh('setprop','debug.scene','1')
R='53.115012_9.985908'
CAM=[('1','bild1','n','53.572478_9.9812_17.2_60_266_-0.2_0.5_270'),('1','bild1b','n','53.572478_9.9812_17.0_58_262_-0.2_0.5_270'),('1','bild1_heute','0','53.572478_9.9812_17.2_60_266_-0.2_0.5_270'),('2','bild2','n',R+'_16.0_60_205_-0.2_0.5_194'),('2','bild2b','n',R+'_16.5_60_205_-0.2_0.5_194'),('3','bild3','n','52.44342_8.61623_6.26_0_0_0.0_0.0_180'),
 ('4','bild4','n','53.572478_9.9812_16.6_60_30_0.0_0.2_30'),('4','bild4b','n','53.5757_9.97745_16.6_58_60_0.0_0.2_345'),('4','bild4_heute','0','53.572478_9.9812_16.6_60_30_0.0_0.2_30')]
sh('setprop','debug.cam',CAM[0][3]); start('en',night); time.sleep(14)
for sc,n,k,cam in CAM:
    sh('setprop','debug.scene',sc); sh('setprop','debug.kind',k); sh('setprop','debug.cam',cam); time.sleep(14); pic(n+'_'+PART)
sh('wm','size','reset'); sh('wm','density','reset'); sh('setprop','debug.plumen.page','x'); sh('setprop','debug.kind','0'); sh('setprop','debug.cam','""'); start('en',night); tapt('Map'); time.sleep(12); part('Show the map in 3D'); time.sleep(8)
for name,cam in (('nah','53.5762_9.9800_17.3_55_330'),('route','53.5757_9.9790_16.5_55_285'),('route_nah','53.5757_9.9790_17.3_55_285')):
    sh('setprop','debug.cam',cam); sh('setprop','debug.way','1' if 'route' in name else '0')
    for k in 'ab': sh('setprop','debug.kind',k); time.sleep(11); pic(f"{name}_3{k}_{PART}")
for z in ('169','170','171','172','179','181'): sh('setprop','debug.cam',f'53.5762_9.9800_{z[:2]}.{z[2]}_55_330'); sh('setprop','debug.way','0'); time.sleep(8); pic(f'zoom{z}_3b_{PART}')
print('RES done')
