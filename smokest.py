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
CAR='53.552019_9.996597'; NAH='53.5515_9.9962_41_16.5_'+CAR; GANZ='53.55155_9.9968_41_17.5_'+CAR; TIEF='53.552019_9.996597_41_16.8_'+CAR
def blatt(n,at,k,night,scale='1.0'):
    la,lo=at; sh('setprop','debug.drive','flat'); sh('setprop','debug.on','0'); sh('setprop','debug.cam',f'{la-0.0014:.5f}_{lo}_30_16.7_'+CAR); sh('setprop','debug.kind',k); start('de',night,scale); time.sleep(22); big(f"{n}_{'dunkel' if night else 'hell'}{'_150' if scale!='1.0' else ''}",full=True)
RE=(53.55127,9.99681); AL=(53.5541,9.99202); TH=(53.55063,9.99983)
if PART=='karte':
    for n in (True,False):
        orte('nah',NAH,'c',n,'flat'); orte('ladesaeule',GANZ,'c',n,'flat'); orte('3d',TIEF,'c',n,'deep'); orte('3d_neue_haeuser',TIEF,'c',n,'deep','1',45)
if PART=='blatt':
    for n in (True,False):
        blatt('blatt_alles',RE,'sfull',n); blatt('blatt_woche',RE,'sfull.week',n); blatt('blatt_nur_adresse',AL,'saddr',n); blatt('blatt_ohne_adresse',TH,'snoaddr',n)
    blatt('blatt_alles',RE,'sfull',True,'1.5'); blatt('blatt_woche',RE,'sfull.week',False,'1.5')
if PART=='fahrt':
    sh('setprop','debug.plumen.page','x')
    for n,sc,k in ((True,'1.0','x'),(False,'1.0','x'),(True,'1.5','long'),(False,'1.5','long')):
        sh('setprop','debug.kind',k); start('de',n,sc); time.sleep(6)
        if not tap('Fahrten',last=True): time.sleep(8); tap('Fahrten',last=True)
        time.sleep(4); m=find('Dezember',nodes())
        if m: tapb(m[0])
        time.sleep(20); b=None
        want='EDEKA' if k=='long' else 'REWE'
        for _ in range(10):
            N=nodes(); b=[q for q in find(want,N) if 500<q[1] and q[3]<1700]
            if b: break
            sh('input','swipe','540','1700','540','1250','500'); time.sleep(2)
        t=f"{'dunkel' if n else 'hell'}{'_150' if sc!='1.0' else ''}"
        show('list'); big('liste_'+t,full=True)
        if b:
            tapb(b[0]); time.sleep(25); show('day')
            for _ in range(6):
                q=find(want,nodes())
                if q and q[0][3]<1500: break
                sh('input','swipe','540','1700','540','1250','500'); time.sleep(2)
            big('fahrtblatt_'+t,full=True)
print('RES exits',adb("adb shell dumpsys activity exit-info app.plumen | grep -E 'reason=' | head -12"))
print('RES crash',adb('adb logcat -d -b crash')[-800:])
print('RES done')
