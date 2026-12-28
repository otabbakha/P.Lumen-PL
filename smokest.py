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
sh('setprop','debug.plumen.page','city'); sh('wm','size','1080x2340'); sh('wm','density','420'); sh('logcat','-c')
night=True
where={'stadt':'53.572478_9.9812_266_17.3','wohnen':'53.6497_10.1660_266_17.3'}[PART]
def out(): return [l.split('TmpCity : ')[-1] for l in subprocess.run(['adb','logcat','-d','-s','TmpCity'],capture_output=True,text=True).stdout.splitlines() if 'TmpCity : ' in l]
sh('setprop','debug.cam',where)
for k in ('0','a','b','c')*3:
    sh('logcat','-c'); sh('setprop','debug.kind',k); sh('setprop','debug.drive','2'); start('en',night)
    t=time.time()
    while time.time()-t<130 and not any('run end' in l for l in out()): time.sleep(3)
    for l in out(): print('RES',PART,k,l)
    def mem(w):
        m=subprocess.run("adb shell dumpsys meminfo app.plumen 2>/dev/null | grep -E 'TOTAL PSS|Native Heap|GL mtrack' | head -4",shell=True,capture_output=True,text=True).stdout
        print('RES mem',PART,k+w,' '.join(m.split())[:260])
    mem('')
    t=time.time()
    while time.time()-t<45 and not any(l.endswith('left') for l in out()): time.sleep(2)
    mem('_weg')
for k in ('0','b'):
    sh('logcat','-c'); sh('setprop','debug.kind',k); sh('setprop','debug.drive','-1'); start('en',night)
    t=time.time()
    while time.time()-t<260 and not any(l.endswith('left') for l in out()): time.sleep(4)
    for l in out():
        if 'leak' in l: print('RES',PART,l)
sh('setprop','debug.drive','0')
for nm,cam in (('ort',where),('grenze','53.572478_9.97559_0_17.6')) if PART=='stadt' else (('ort',where),):
    sh('setprop','debug.cam',cam)
    for k in ('b','c','n'):
        for nn in (True,False):
            sh('setprop','debug.kind',k); start('en',nn); time.sleep(22); big(f'{nm}_{k}_{"dunkel" if nn else "hell"}')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1500:])
print('RES done')
