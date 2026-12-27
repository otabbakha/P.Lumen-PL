import subprocess,sys,time,re,io,base64
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); print(n,im.size); o=io.BytesIO(); im.save(o,'JPEG',quality=93,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def part(t):
    for x,b in nodes():
        if x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); return True
    print('!! not found',t); return False
part('Just look around'); time.sleep(10); show('demo')
sh('settings','put','global','sysui_demo_allowed','1')
for c in (['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false'],['network','-e','wifi','show','-e','level','4','-e','mobile','hide'],['battery','-e','level','100','-e','plugged','false']):
    sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c)
sh('settings','put','system','font_scale','1.5'); sh('cmd','uimode','night','yes')
sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales','de-DE')
sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(10)
def down(n=1100): sh('input','swipe','540','1700','540',str(1700-n),'900'); time.sleep(1.5)
part('Statistik'); time.sleep(5)
for i in range(5): show(f's{i}'); pic(f'st{i}'); down()
hit=False
for i in range(8):
    if any(t.startswith('Alle Ladungen') for t,_ in nodes()): hit=True; break
    down(700)
print('all charges',hit)
if hit:
    part('Alle Ladungen'); time.sleep(4); n=show('all'); pic('ac0')
    c=[b for t,b in n if '%' in t and '→' in t or t.startswith('+')]; print('rows',c[:3])
    if not c: down(600); n=show('all2'); pic('ac1'); c=[b for t,b in n if 'kWh' in t]
    if c: b=c[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(4); show('charge'); pic('ch0'); down(800); show('charge2'); pic('ch1')
