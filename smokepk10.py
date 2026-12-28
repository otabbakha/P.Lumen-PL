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
def shot(page,lang,night,scale='1.0'):
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB','fr':'fr-FR','pt':'pt-PT'}[lang])
    sh('setprop','debug.plumen.page',page); sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(6)
    pic(f"{page}_{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150'))




G={'stat':(('months',(('de',True,'1.0'),('en',False,'1.0'),('de',True,'1.5'),('pt',True,'1.5'))),('cycles',(('de',True,'1.0'),('en',False,'1.0'))),('day',(('de',True,'1.0'),('de',False,'1.0')))),
'news':(('news',(('de',True,'1.0'),('en',False,'1.0'),('fr',True,'1.0'),('pt',False,'1.0'),('de',True,'1.5'))),('news3',(('de',True,'1.0'),)))}
if 'flow' in PART:
    def go(page,name):
        sh('setprop','debug.plumen.page',page); sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8); return show('RES '+name)
    sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales','en-GB')
    has=lambda n: any(x.startswith("What's new in P.Lumen") for x,_ in n)
    n=go('flow1','after update'); pic('flow'); print('RES popup shown',has(n))
    n=go('flow2','not closed'); print('RES again until closed',has(n))
    tap('OK',n); time.sleep(2); print('RES closed',not has(show('closed')))
    n=go('flow2','next start'); print('RES gone',not has(n))
    n=go('flow0','terms first'); print('RES terms first',not has(n) and any(x=='OK' for x,_ in n)); tap('OK',n); time.sleep(2); print('RES then news',has(show('after terms')))
    sh('input','keyevent','4'); time.sleep(2); print('RES back closes',not has(show('back')))
    go('flow1','prepare'); sh('am','force-stop','app.plumen'); sh('setprop','debug.plumen.page','flow2')
    sh('am','start','-W','-a','android.intent.action.VIEW','-d','geo:52.52,13.40?q=52.52,13.40','app.plumen'); time.sleep(9); print('RES not over a shared place',not has(show('RES shared')))
    sh('input','keyevent','3'); time.sleep(2); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(5); print('RES next opening',has(show('RES later')))
for g in PART:
    for pg,l in G.get(g,()):
        for a in l: shot(pg,*a)
show('ende')
