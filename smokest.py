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

def orte(n,cam,k,night,mode,houses='0',secs=26):
    sh('setprop','debug.drive',mode); sh('setprop','debug.on',houses); sh('setprop','debug.cam',cam); sh('setprop','debug.kind',k); start('de',night); time.sleep(secs); big(f"{n}_{'dunkel' if night else 'hell'}",full=True)
CAR='49.483258_8.465722'; NAH='49.4868_8.4668_121_16.5_'+CAR; FERN='49.4868_8.4668_121_14.5_'+CAR; GANZ='49.4872_8.4662_121_17.6_'+CAR; TIEF='49.483258_8.465722_121_16.8_'+CAR
if PART=='flach':
    for n in (True,False):
        for k in 'ab': orte('nah_'+k,NAH,k,n,'flat'); orte('fern_'+k,FERN,k,n,'flat')
if PART=='rest':
    for n in (True,False):
        orte('tief_a',TIEF,'a',n,'deep'); orte('tief_neue_haeuser_a',TIEF,'a',n,'deep','1',40); orte('ganznah_a',GANZ,'a',n,'flat'); orte('ganznah_b',GANZ,'b',n,'flat'); orte('nah_heute',NAH,'0',n,'flat')
if PART=='fahrt':
    sh('setprop','debug.plumen.page','x')
    for l in ('en','de'):
        for n in (True,False):
            start(l,n); tap(L[l][0],last=True); time.sleep(4); N=nodes(); m=find('Dezember' if l=='de' else 'December',N)
            if m: tapb(m[0])
            for _ in range(8):
                N=nodes(); b=find('Lidl',N)
                if b and b[0][3]<1950: break
                sh('input','swipe','540','1700','540','1200','500'); time.sleep(1.5)
            print('RES lidl',l,b[:1]); show('trips'); big(f"fahrt_{l}_{'dunkel' if n else 'hell'}")
print('RES exits',adb("adb shell dumpsys activity exit-info app.plumen | grep -E 'reason=' | head -12"))
print('RES crash',adb('adb logcat -d -b crash')[-800:])
print('RES done')
