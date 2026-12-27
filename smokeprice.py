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
for lang,tag,chip in (('en','en-US','0.39'),('de','de-DE','0,39')):
    sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',tag)
    for th in ('light','dark'):
        sh('cmd','uimode','night','yes' if th=='dark' else 'no'); time.sleep(2)
        sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(12)
        show(lang+' '+th); pic(f'{lang}_{th}_top')
        sh('input','swipe','540','1700','540','1330','900'); time.sleep(2); n=show('moved'); pic(f'{lang}_{th}_card')
        hit=[b for x,b in n if chip in x]
        if hit:
            b=hit[0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(.5); pic(f'{lang}_{th}_saved')
sh('settings','put','system','font_scale','1.5')
for tag,t in (('de-DE','Fahrten'),('fr-FR','Trajets'),('pt-PT','Viagens')):
    sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',tag)
    sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(10)
    part(t); time.sleep(4); show(tag); sh('input','swipe','540','1800','540','700','900'); time.sleep(2); show('trips'); pic('big_'+tag[:2]); sh('input','swipe','540','1800','540','700','900'); time.sleep(2); pic('big2_'+tag[:2])
