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
for k in ('1','0') if PART=='base' else '1': drive(STADT,k,5,260)
if 0:
    for k in (('0','1')*3 if PART=='mess' else ('0',)*3): drive(STADT,k,2,150)
    for nm,cam in (('stadt',STADT),('innen',INNEN)): still(cam,'0',True); big(f'aus_{PART}_{nm}',full=False)
if 0:
    for k in ('1','0'): drive(INNEN,k,25,800)
if 0:
    for nm,cam in (('innen',INNEN),('paris',PARIS),('stadt',STADT)):
        for nn in (True,False): still(cam,'1',nn,30); big(f'{nm}_{"dunkel" if nn else "hell"}',full=True)
    for nn in (True,False):
        t='dunkel' if nn else 'hell'
        still(INNEN,'0',nn); aus0=shotim()
        still(INNEN,'t',nn,30); an1=shotim(); big('um1_an_'+t,an1)
        sh('setprop','debug.on','0'); time.sleep(16); aus=shotim(); big('um2_aus_'+t,aus); print('RES off after on against never on',t,diff(aus0,aus))
        sh('setprop','debug.on','1'); time.sleep(20); an2=shotim(); big('um3_an_'+t,an2); print('RES on again against on',t,diff(an1,an2))
        sh('cmd','uimode','night','no' if nn else 'yes'); time.sleep(20); big('um4_farbwechsel_'+t)
    S='/data/data/app.plumen/shared_prefs/'
    def pref(): return adb(f"adb shell cat {S}settings.xml | grep map_houses").strip()+' | '+adb(f"adb shell cat {S}houses.xml | tail -n +3").strip().replace('\n',' ')
    def put():
        sh('am','force-stop','app.plumen'); adb(f"adb shell rm -f {S}houses.xml")
        adb(f"adb shell \"sed -i '/map_houses/d; s#</map>#<boolean name=\\\"map_houses\\\" value=\\\"true\\\" /></map>#' {S}settings.xml\""); print('RES guard set',pref())
    def run(name,end):
        put(); sh('setprop','debug.cam',INNEN); sh('setprop','debug.kind','1'); sh('setprop','debug.drive','0'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(25)
        print('RES guard',name,'shown',pref()); end(); time.sleep(4); print('RES guard',name,'ended',pref())
        sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(3); print('RES guard',name,'next start',pref())
    pid=lambda: adb('adb shell pidof app.plumen').strip()
    run('native crash',lambda: sh('kill','-SEGV',pid()))
    run('killed in front',lambda: sh('kill','-9',pid()))
    run('force stop',lambda: sh('am','force-stop','app.plumen'))
    def home(): sh('input','keyevent','HOME'); time.sleep(3); print('RES guard after home',pref()); sh('kill','-9',pid())
    run('killed in the background',home)
    def back(): sh('input','keyevent','HOME'); time.sleep(3); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(4); print('RES guard back again',pref()); sh('kill','-SEGV',pid())
    run('crash after coming back',back)
print('RES exits',adb("adb shell dumpsys activity exit-info app.plumen | grep -E 'reason=' | head -12"))
print('RES crash',adb('adb logcat -d -b crash')[-800:])
print('RES done')
