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

start('1.0'); part('Statistik'); time.sleep(6); w=top(); tap(420,1063,6); print('RES charge open',top()!=w); down(1000)
tap(300,2121,6); pic('keyb'); print('RES ime',re.findall(r'mInputShown=\w+',sh('dumpsys','input_method'))[:1])
start('1.0'); time.sleep(4); tapt('Wartung'); tapt('Eintrag hinzufügen'); part('Reifen'); part('Details'); down(1000); time.sleep(2)
tap(300,1735,6); sh('input','text','abc'); time.sleep(3); pic('svckeyb'); print('RES ime',re.findall(r'mInputShown=\w+',sh('dumpsys','input_method'))[:1])
back(); time.sleep(2); pic('svcback1'); w=top(); back(); time.sleep(3); pic('leave'); print('RES still open',top())
sh('input','swipe','540','250','540','1500','500'); time.sleep(3); pic('swiped')
