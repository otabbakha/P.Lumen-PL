import base64,io
sys_argv=['x','open','start']; import sys; sys.argv=sys_argv; exec(open('smoke.py').read())
from PIL import Image
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def part(t,n=None):
    for x,b in (n or nodes()):
        if x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3.5); return True
    print('!! not found',t); return False
def down(n=1000): sh('input','swipe','540','1800','540',str(1800-n),'700'); time.sleep(1.2)
def find(t,k=7):
    for _ in range(k):
        n=nodes()
        if any(x.startswith(t) and b[3]<2150 for x,b in n): return part(t,n)
        down(800)
    print('!! no',t); show('missing '+t); return False
def start(scale,night='yes',old='0'):
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night',night); sh('setprop','debug.plumen.old',old)
    sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(11)
back=lambda: (sh('input','keyevent','4'),time.sleep(2))
part('Just look around'); time.sleep(8); show('demo')
sh('settings','put','global','sysui_demo_allowed','1'); sh('settings','put','secure','show_ime_with_hard_keyboard','1')
for c in (['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false']):
    sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c)
sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales','de-DE')
def charges(k):
    part('Statistik'); time.sleep(4); pic('all'+k); down(900); pic('scr'+k)
start('1.0'); charges('100')
start('1.5'); charges('150'); down(-900)
# a charge, its price field with the keyboard
sh('input','tap','420','1180'); time.sleep(4); show('charge'); down(900); n=nodes()
f=[b for t,b in n if t in('0,30','0,28') or t.startswith('Preis (')]
print('price',f)
if f: b=f[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2))
time.sleep(3); pic('keyb')
for old in '10':
    start('1.0',old=old); find('Standort'); pic('short'+old)
    n=show('short'+old); top=min([b[1] for t,b in n if t=='Standort'] or [0]); print('title at',top)
    if old=='0':
        sh('input','tap','540',str(top-150)); time.sleep(2); show('after tap above, sheet should be gone')
start('1.0'); find('Wartung'); find('Eintrag hinzufügen'); show('entry'); find('Details hinzufügen'); down(900); pic('svc0'); n=nodes()
f=[b for t,b in n if t.startswith('Notiz')]
if f: b=f[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3)
sh('input','text','abc'); time.sleep(1); pic('svckeyb'); back(); back(); show('back asks first'); pic('leave')
start('1.0','no'); part('Einstellungen'); find('Hilfe und Info'); find('Updates'); time.sleep(6); find('Alle Änderungen'); pic('notes'); sh('input','swipe','540','300','540','700','600'); time.sleep(2); pic('drag'); back(); show('notes closed')
