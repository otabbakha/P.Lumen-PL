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

L={'de':('Fahrten','Standort','Karte','Zum Auto'),'en':('Trips','Location','Map','To the car')}
def start(lang,night,scale='1.0'):
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB','fr':'fr-FR','pt':'pt-PT'}[lang])
    sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(7)
def find(part,n): return [b for t,b in n if part in t]
for lang,night,scale in {"dd":[("de",True,"1.0")],"dh":[("de",False,"1.0")],"eh":[("en",False,"1.0"),("de",True,"1.5")]}[PART]:
    k=f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
    start(lang,night,scale); tr,loc,mp,car=L[lang]
    n=show('RES vehicle')
    for x,b in n:
        if x in ('OK',): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(2)
    for i in range(5):
        n=nodes()
        h=[b for t,b in n if t==loc and b[3]<1950]
        if h: break
        sh('input','swipe','500','1500','500','900','400'); time.sleep(1.5)
    pic('zeile_'+k); tap(loc); show('RES sheet'); pic('standort_'+k); sh('input','keyevent','4'); time.sleep(2)
    tap(tr,last=True); time.sleep(3)
    for i in range(6):
        n=nodes(); h=find('≈ Musterstadt',n)
        if h and h[0][3]<1900: break
        sh('input','swipe','500','1500','500','900','400'); time.sleep(1.5)
    print('RES list', [t for t,_ in n if 'Musterstadt' in t]); pic('liste_'+k)
    if h:
        b=h[0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(6); show('RES day'); pic('tag_'+k)
        sh('input','swipe','500','1600','500','700','400'); time.sleep(2); pic('tag2_'+k); sh('input','keyevent','4'); time.sleep(2)
    tap(mp,last=True); time.sleep(7); show('RES map'); pic('karte_'+k)
show('ende')
