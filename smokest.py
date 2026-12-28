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
    for c in (['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false'],['battery','-e','level','100','-e','plugged','false'],['network','-e','wifi','show','-e','level','4','-e','mobile','hide']): sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c)
def find(part,n): return [b for t,b in n if part in t]
def tapb(b): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3)

def pg(): return [t for t,_ in nodes()]
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,pg()[:40])
sh('cmd','statusbar','expand-notifications'); time.sleep(4); print('RES note',[t for t in pg() if '9.9' in t or 'Play' in t]); pic('upd_mitteilung_en_hell')
sh('am','broadcast','-a','com.android.systemui.demo','-e','command','exit'); time.sleep(3); pic('upd_mitteilung2_en_hell'); sh('cmd','statusbar','collapse')
for l,n,z in (('de',True,'1.0'),('en',False,'1.0'),('fr',True,'1.5'),('pt',False,'1.0')):
    start(l,n,z); sw=lambda a,b:(sh('input','swipe','500',str(a),'500',str(b),'600'),time.sleep(2)); sw(1500,900 if z=='1.0' else 500)
    if z!='1.0': sw(1700,900)
    pic('upd_karte_'+f"{l}_{'dunkel' if n else 'hell'}_{z}"); print('RES card',l,[t for t in pg() if '9.9' in t or 'Play' in t])
start('en',True); sh('input','swipe','500','1500','500','900','600'); time.sleep(2); part('Open Google Play'); time.sleep(5)
print('RES opened',[l.strip()[:160] for l in subprocess.run(['adb','shell','dumpsys activity activities | grep -i resumedactivity'],capture_output=True,text=True).stdout.splitlines()][:3]); pic('upd_offen')
start('en',True); sh('input','swipe','500','1500','500','900','600'); time.sleep(2); part('Close'); time.sleep(3); print('RES after X','Open Google Play' in pg())
start('en',True); sh('input','swipe','500','1500','500','900','600'); time.sleep(2); print('RES after restart','Open Google Play' in pg())
for l,n in (('en',False),('de',True)):
    start(l,n); part('Settings' if l=='en' else 'Einstellungen'); time.sleep(2)
    for _ in range(4):
        if any(t.startswith('Help and about' if l=='en' else 'Hilfe und Info') for t in pg()): break
        sh('input','swipe','500','1700','500','900','500'); time.sleep(2)
    part('Help and about' if l=='en' else 'Hilfe und Info'); time.sleep(2); sh('input','swipe','500','1700','500','500','500'); time.sleep(2); pic('upd_info_'+l); print('RES about',l,pg()[-14:])
show('ende')
