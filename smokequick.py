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

def shortcut_open(name):
    kill('open')
    for k in range(3):
        home(); sh('input','swipe','540','2000','540','600','200'); time.sleep(3)
        hit=[b for x,b in nodes() if x=='P.Lumen']; print('icons',hit)
        for b in hit:
            x,y=mid(b); sh('input','swipe',x,y,x,y,'900'); time.sleep(2); c=part(name)
            if c: print('pid',sh('pidof','app.plumen').strip()); sh('input','tap',*mid(c)); after('shortcut_open'); return
            sh('input','keyevent','4'); time.sleep(1)
    show('no menu'); pic('nomenu')
shortcut_open('Climate on')
sh('settings','put','system','font_scale','1.5'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales','fr-FR'); time.sleep(3)
home(); sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8)
b=part('Trajets'); print(b); sh('input','tap',*mid(b)) if b else None; time.sleep(4); show('fr trips'); pic('fr_trips')
