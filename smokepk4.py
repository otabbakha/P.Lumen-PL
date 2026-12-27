import base64,io,sys
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for x,b in nodes():
    if x.startswith('Just look around'): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); break
time.sleep(8); show('demo')
sh('settings','put','global','sysui_demo_allowed','1')
for c in (['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false'],['battery','-e','level','100','-e','plugged','false'],['network','-e','wifi','show','-e','level','4','-e','mobile','hide']): sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c)
def shot(page,lang,night,scale='1.0'):
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB'}[lang])
    sh('setprop','debug.plumen.page',page); sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(6)
    pic(f"{page}_{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150'))
import threading
def raw(*a):
    r=subprocess.run(['adb','shell',*a],capture_output=True,text=True); print('RES|prov|',' '.join(a),'|',(r.stdout+r.stderr).strip().replace(chr(10),' ')[:300])
def feed():
    subprocess.run(['adb','root'],capture_output=True); time.sleep(3)
    raw('appops','set','com.android.shell','android:mock_location','allow'); raw('appops','set','0','android:mock_location','allow'); raw('cmd','location','set-location-enabled','true')
    for p in ('fused','network'):
        raw('cmd','location','providers','add-test-provider',p); raw('cmd','location','providers','set-test-provider-enabled',p,'true'); raw('cmd','location','providers','set-test-provider-location',p,'--location','53.55,9.99','--accuracy','500')
    def run():
        while True:
            for p in ('fused','network'): subprocess.run(['adb','shell','cmd','location','providers','set-test-provider-location',p,'--location','53.55,9.99','--accuracy','500'],capture_output=True)
            time.sleep(8)
    threading.Thread(target=run,daemon=True).start()
part=PART
def film(n,sec=16):
    sh('screenrecord','--time-limit',str(sec),'--size','540x1200','--bit-rate','1500000','/sdcard/f.mp4')
    d=subprocess.run(['adb','exec-out','cat','/sdcard/f.mp4'],capture_output=True).stdout; s=base64.b64encode(d).decode()
    for i in range(0,len(s),4000): print(f'FILM|{n}|{i//4000}|{s[i:i+4000]}')
def go(page,lang,night,wait=0):
    sh('settings','put','system','font_scale','1.0'); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB'}[lang])
    sh('setprop','debug.plumen.page',page); sh('am','force-stop','app.plumen'); subprocess.Popen(['adb','shell','am','start','-n','app.plumen/.MainActivity'],stdout=-3); time.sleep(wait)
def real(lang='de'): go('',lang,True,9)
for page in part:
    if page in ('leave','leavenav'):
        for l,n in (('de',True),('en',False)): go(page,l,n,1.5); film(f'{page}_{l}'); pic(f'{page}_{l}_ende')
    elif page in ('pricen','saved'):
        for l,n in (('de',True),('en',False)): go(page,l,n,4); sh('cmd','statusbar','expand-notifications'); time.sleep(2); pic(f'{page}_{l}'); sh('cmd','statusbar','collapse'); sh('cmd','notification','cancel_all')
    elif page=='weather':
        sh('pm','revoke','app.plumen','android.permission.ACCESS_COARSE_LOCATION'); feed(); sh('cmd','location','is-location-enabled'); real(); show('v'); pic('w0')
        tap('Ort wählen'); time.sleep(5); pic('w1'); [ (tap('Mein Standort'), time.sleep(5)) for _ in range(4) if not any(x in ('Gewählt','While using the app') for x,_ in nodes()) ]; show('ask'); pic('w2')
        for t in ('Bei Nutzung der App','Während der Nutzung der App','While using the app','Only this time','Nur dieses Mal'):
            if any(x==t for x,_ in nodes()): tap(t); break
        time.sleep(3); show('after'); pic('w3'); sh('input','keyevent','4'); time.sleep(20); show('page'); print('RES|last|',[l.strip()[:160] for l in sh('dumpsys','location').split(chr(10)) if 'last location' in l or 'plumen' in l][:12]); print('RES|net|',subprocess.run(['adb','shell','ping -c1 -W3 api.open-meteo.com'],capture_output=True,text=True).stdout[-200:].replace(chr(10),' ')); pic('w4')
        print('RES|location|',sh('dumpsys','location')[:0], [l.strip() for l in sh('dumpsys','location').split(chr(10)) if 'plumen' in l][:6])
        sh('pm','revoke','app.plumen','android.permission.ACCESS_COARSE_LOCATION'); real(); show('revoked'); pic('w5')
    elif page=='backup':
        real('en'); sh('am','start','-n','app.plumen/.quick.QuickActivity','--es','plumen.tab','backup'); time.sleep(5); show('b0'); pic('b0')
        tap('Back up automatically'); time.sleep(8); pic('b1'); show('b1'); print('RES|files|',sh('ls','-la','/sdcard/Download/P.Lumen'))
        tap('10'); pic('b2'); print('RES|local|',sh('cat','/data/data/app.plumen/shared_prefs/backup_local.xml'))
        sh('am','start','-n','app.plumen/.MainActivity')
    elif page=='setup':
        for l,n in (('de',True),('en',False)): shot(page,l,n)
    else:
        for lang in ('de','en'):
            for night in (True,False): shot(page,lang,night)
        if page in ('stop','near','doneopen','price'): shot(page,'de',True,'1.5')
