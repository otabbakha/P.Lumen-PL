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

def top(): m=re.search(r'mCurrentFocus=(.*)',sh('dumpsys','window')); return m[1] if m else ''
def tapt(t,ok=None):
    """Tap a text until another window is in front."""
    for _ in range(4):
        w=top(); n=[b for x,b in nodes() if x.startswith(t) and b[3]<2330]
        if n: b=n[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(4)
        else: down(700); continue
        if top()!=w: return True
    print('!! no window after',t); return False
def tap(x,y,s=4): sh('input','tap',str(x),str(y)); time.sleep(s)
sh('svc','power','stayon','true')
for old in '10':
    start('1.0',old=old); time.sleep(6); page=top(); tapt('Standort'); time.sleep(3); pic('short'+old); w=top(); print('RES sheet window',old,w!=page)
    # the sheet's upper edge, from the picture: the colour changes on the left third
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB'); H=im.height
    hs=[y for y in range(200,H) if im.getpixel((540,y))[0]>110 and all(im.getpixel((x,y))[0]>110 for x in range(505,575,10))]; y=hs[0] if hs else 0; print('RES handle at',old,y,[im.getpixel((540,k)) for k in (y-60,y-30)])
    tap(540,y-70); pic('tapped'+old); print('RES closed by a tap 70 px above the handle',old,top()!=w)
start('1.0'); part('Statistik'); time.sleep(6); w=top(); tap(420,1063,6); print('RES charge open',top()!=w); down(1000); pic('price0')
n=nodes(); f=[b for t,b in n if t.startswith('Preis (') or t in('0,30','0,28')]; print('RES price field',f)
b=f[-1] if f else [80,1950,900,2050]; tap(300,(b[1]+b[3])//2,5); pic('keyb')
start('1.0'); time.sleep(4); tapt('Wartung'); tapt('Eintrag hinzufügen'); pic('svc1'); part('Reifen'); part('Details'); down(1000); time.sleep(2); pic('svc2')
n=nodes(); f=[b for t,b in n if t.startswith('Notiz')]; print('RES note field',f)
if f: b=f[-1]; tap(300,(b[1]+b[3])//2,5)
sh('input','text','abc'); time.sleep(2); pic('svckeyb'); back(); time.sleep(2); w=top(); back(); time.sleep(3); pic('leave')
