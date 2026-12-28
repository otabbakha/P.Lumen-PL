exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
night=PART=='dunkel'
def big(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); print('RES size',n,im.size); im=im.resize((im.width*2//3,im.height*2//3),Image.LANCZOS); o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
sh('settings','put','secure','immersive_mode_confirmations','confirmed')
sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.scene','1')
R='53.115012_9.985908'
C1='53.572478_9.9812_17.2_55_266_0.0_0.2_270'
sh('wm','size','1080x2340'); sh('wm','density','420'); sh('setprop','debug.scene','1'); sh('setprop','debug.cam',C1); sh('setprop','debug.drive','20'); sh('logcat','-c')
for k,lv in (('0','x'),('c','x'),('c','r'),('c','R'),('c','Rw'),('c','Rwf'),('c','Rwf3'),('c','Rwf32'),('c','Rwf32T'),('c','Rwf32Ts'),('c','rwts'),('0','x')):
    sh('setprop','debug.kind',k); sh('setprop','debug.lvl',lv); start('en',night); time.sleep(52)
    if k=='c' and lv in('x','Rwf32Ts','rwts'): big(f'tempo_{lv}_{PART}')
    o=subprocess.run(['adb','logcat','-d','-s','TmpCity'],capture_output=True,text=True).stdout.splitlines()
    m=subprocess.run("adb shell dumpsys meminfo app.plumen 2>/dev/null | grep -E 'TOTAL PSS|TOTAL:|Native Heap|GL mtrack|EGL' | head -4",shell=True,capture_output=True,text=True).stdout
    print('RES tempo',k,lv,[l.split('TmpCity : ')[-1] for l in o if 'drive' in l][-1:],[l.split('TmpCity : ')[-1] for l in o if 'houses' in l][-1:],' '.join(m.split())[:260])
print('RES done')
