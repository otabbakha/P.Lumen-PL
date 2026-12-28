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

sh('setprop','debug.plumen.page','none'); sh('settings','put','global','auto_time','0'); sh('setprop','persist.sys.timezone','UTC')
print('RES date',sh('date','122810302026.00'))
def part(t,wait=4,last=False):
    h=[b for x,b in nodes() if t in x]
    if not h: print('RES !! not found',t,'|',' / '.join(x.replace(chr(10),' ')[:40] for x,_ in nodes())[:700]); return False
    b=h[-1 if last else 0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(wait); return True
def res(k): print('RES',k,'|',' / '.join(x.replace(chr(10),' ')[:60]+str(b[1:4:2]) for x,b in nodes())[:1500])
def plan(first,wait):
    tap('Map',last=True); time.sleep(6)
    tap('Close'); part('Where to?')
    part('City, address or place',2); sh('input','text','Hambur'); time.sleep(1); sh('input','text','g'); time.sleep(6); sh('input','keyevent','4'); time.sleep(1)
    h=[b for x,b in nodes() if x=='Hamburg' and b[1]>500 and b[0]>60]
    print('RES hits',h)
    if h: tapb(h[0])
    for _ in range(4): sh('input','swipe','500','1500','500','700','300'); time.sleep(1)
    part('Plan route',1,last=True)
    if first: part('Not now',1)
    time.sleep(wait)
if PART=='c':
    start('en',False); plan(True,3); pic('r1_frueh'); time.sleep(40); pic('r2_ganz'); res('ganz')
    part('3D',4); pic('r3_schraeg'); part('from above',5); pic('r4_zurueck'); res('zurueck')
    sh('input','swipe','500','600','300','400','400'); time.sleep(2); pic('r5_geschoben')
    part('Go to my car',3); pic('r6_auto')
    tap('Close'); time.sleep(2); plan(False,2); sh('input','swipe','500','600','300','450','300'); pic('r7_frueh_geschoben'); time.sleep(40); pic('r8_bleibt'); res('bleibt')
if PART=='d':
    sh('wm','size','1080x1920'); sh('wm','density','480'); start('en',True,'1.5'); plan(True,45); pic('s1_klein150'); res('klein')
    sh('wm','size','reset'); sh('wm','density','reset'); start('de',True); time.sleep(3); tap('Karte',last=True); time.sleep(8); pic('s2_neustart'); res('neu')
show('ende')
