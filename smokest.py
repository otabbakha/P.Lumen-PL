exec(open('smokehead.py').read())
def shotim():
    return Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
def big(n,im=None,full=False):
    im=im or shotim()
    if not full: im=im.resize((im.width*2//3,im.height*2//3),Image.LANCZOS)
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def adb(c): return subprocess.run(c,shell=True,capture_output=True,text=True).stdout
sh('settings','put','secure','immersive_mode_confirmations','confirmed')
sh('setprop','debug.plumen.page','city'); sh('wm','size','1080x2340'); sh('wm','density','420')
STADT='53.572478_9.9812_266_17.3'; INNEN='53.5511_9.9990_60_17.3'; PARIS='48.8708_2.3320_30_17.3'
def out(): return [l.split('TmpCity : ')[-1] for l in adb('adb logcat -d -s TmpCity').splitlines() if 'TmpCity : ' in l]
def mem(w): print('RES mem',PART,w,' '.join(adb("adb shell dumpsys meminfo app.plumen 2>/dev/null | grep -E 'TOTAL PSS|Native Heap|GL mtrack' | head -4").split())[:260])
def drive(cam,k,n,wait):
    sh('logcat','-c'); sh('setprop','debug.cam',cam); sh('setprop','debug.kind',k); sh('setprop','debug.drive',str(n)); start('en',True)
    t=time.time(); after=0
    while time.time()-t<wait and not any('run end' in l for l in out()): time.sleep(5)
    for l in out(): print('RES',PART,k,l)
    mem(k); t=time.time()
    while time.time()-t<45 and not any(l.endswith('left') for l in out()): time.sleep(2)
    mem(k+'_weg')
def still(cam,k,night,secs=24,on='1'): sh('setprop','debug.on',on); sh('setprop','debug.cam',cam); sh('setprop','debug.kind',k); sh('setprop','debug.drive','0'); start('en',night); time.sleep(secs)
def diff(a,b):
    from PIL import ImageChops
    h=ImageChops.difference(a,b).convert('L').histogram(); t=sum(h); return 'pixels off by more than 8: %.4f %%'%(100*sum(h[9:])/t)
if PART in ('mess','mess2','paris','paris2','weit'):
    for k in ("1110" if PART=="paris" else "111"): drive({'mess':STADT,'mess2':INNEN,'paris':PARIS,'paris2':PARIS,'weit':'53.5511_9.9990_60_16.4'}[PART],k,5,300)
if PART.startswith("lang"): drive(INNEN if PART=="lang" else PARIS,"0" if PART=="langp0" else "1",25,900)
if PART=='bilder':
    for nm,cam in (('innen',INNEN),('paris',PARIS),('stadt',STADT)):
        for nn in (True,False): still(cam,'1',nn,30); big(f'{nm}_{"dunkel" if nn else "hell"}',full=True)
    for nm,cam in (('raus','53.5511_9.9990_60_16.1'),('weitraus','53.5511_9.9990_60_15.2')): still(cam,'1',True,30); big(nm+'_dunkel',full=True)
    for nn in (True,False): still(STADT,'p',nn,30); big(f'klein_{"dunkel" if nn else "hell"}',full=True)
if PART=='schalter':
    sh('setprop','debug.plumen.page','x')
    for l,n,sc in (('en',True,'1.0'),('en',False,'1.0'),('de',True,'1.0'),('de',True,'1.5'),('de',False,'1.0'),('pt',True,'1.0')):
        start(l,n,sc); time.sleep(3)
        for _ in range(4): sh('input','swipe','540','1700','540','700','500'); time.sleep(1)
        big(f"schalter_{l}_{'dunkel' if n else 'hell'}"+('_150' if sc=='1.5' else ''))
print('RES exits',adb("adb shell dumpsys activity exit-info app.plumen | grep -E 'reason=' | head -12"))
print('RES crash',adb('adb logcat -d -b crash')[-800:])
print('RES done')
