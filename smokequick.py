import subprocess,sys,time
sys.argv=['x','open','start']; exec(open('smoke.py').read())
import base64,re
from PIL import Image
import io
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB').resize((432,960)); o=io.BytesIO(); im.save(o,'PNG'); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|q_{n}|{i//4000}|{s[i:i+4000]}')
def part(t):
    for x,b in nodes():
        if x.startswith(t): return b
def mid(b): return str((b[0]+b[2])//2),str((b[1]+b[3])//2)
def home(): sh('input','keyevent','3'); time.sleep(2)
def pin(): sh('input','text','1111'); time.sleep(1); sh('input','keyevent','66'); time.sleep(3)
def after(n):
    time.sleep(4); show(n); pic(n)
    p='Confirm command' in str(nodes()) or 'BiometricPrompt' in sh('dumpsys','window'); print('   prompt:',p)
    if p: pin(); show(n+' after pin'); pic(n+'_p')
def kill(how):
    home()
    if how=='closed': time.sleep(3); sh('am','kill','app.plumen'); time.sleep(2)
    print('=== app',how,'pid',sh('pidof','app.plumen').strip())
sh('input','tap',*mid(part('Just look around'))); time.sleep(10); show('demo')
home(); sh('am','force-stop','app.plumen')
f='/data/data/app.plumen/shared_prefs/settings.xml'; print(sh('grep','-c','lock_mode',f))
sh("sed -i -e '/name=.lock_mode/d' -e '/name=.lock_grace/d' "+f)
sh("sed -i 's#</map>#<string name=\"lock_mode\">COMMANDS</string><int name=\"lock_grace\" value=\"0\" /></map>#' "+f); print(sh('grep','lock_',f))
print(sh('locksettings','set-pin','1111')); sh('svc','power','stayon','true')
sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(6); show('start with lock')
# From outside: an extra on the main screen does nothing, the entrance is closed for others.
sh('am','start','-n','app.plumen/.MainActivity','--es','plumen.command','CLIMATE_ON'); time.sleep(4); show('extra on main')
print('outside:',subprocess.run("adb shell 'su 2000 am start -n app.plumen/.quick.QuickActivity --es plumen.command CLIMATE_ON'",shell=True,capture_output=True,text=True))
def shortcut(how,name):
    kill(how); sh('input','swipe','540','2000','540','600','200'); time.sleep(3)
    b=part('P.Lumen'); print('icon',b)
    if not b: show('drawer'); pic('drawer'); return
    x,y=mid(b); sh('input','swipe',x,y,x,y,'900'); time.sleep(2)
    c=part(name)
    if not c: show('long press'); pic('longpress'); return
    sh('input','tap',*mid(c)); after(f'shortcut_{how}_{name[:5].strip()}')
shortcut('closed','Climate on')
shortcut('closed','Where is')
sh('cmd','statusbar','add-tile','app.plumen/app.plumen.quick.ClimateTile')
for how in ('closed','open'):
    kill(how); sh('cmd','statusbar','expand-settings'); time.sleep(4); show('tiles'); pic('tiles_'+how)
    time.sleep(1); sh('cmd','statusbar','click-tile','app.plumen/app.plumen.quick.ClimateTile'); after('tile_'+how); sh('cmd','statusbar','collapse')
# Widget
home(); sh('input','swipe','540','2000','540','600','200'); time.sleep(3); b=part('P.Lumen')
if b:
    x,y=mid(b); sh('input','swipe',x,y,x,y,'900'); time.sleep(2); w=part('Widgets')
    if w:
        sh('input','tap',*mid(w)); time.sleep(3); show('widget sheet'); pic('wsheet')
        c=part('P.Lumen large') or part('P.Lumen small')
        if c:
            x,y=mid(c); sh('input','draganddrop',x,str(int(y)-150),'540','900','2500'); time.sleep(6); show('placed'); pic('placed')
# Both locks: one confirmation has to be enough.
def lock(m): home(); sh('am','force-stop','app.plumen'); sh("sed -i 's#lock_mode\">[A-Z]*<#lock_mode\">%s<#' "%m+f); print(sh('grep','lock_mode',f))
lock('BOTH'); shortcut('closed','Climate on')
lock('COMMANDS'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(5)
for how in ('closed','open'):
    kill(how); n=show('home screen'); pic('whome_'+how)
    b=part('P.Lumen large')
    if b:
        # Dichte 420: Knopf 44 dp = 115 px, Rand 14 dp = 37 px
        for dx in (95,235):
            kill(how); print('tap',b[2]-dx,b[3]-95); sh('input','tap',str(b[2]-dx),str(b[3]-95)); after(f'widget_{how}_{dx}')
