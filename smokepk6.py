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
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB'}[lang])
    sh('setprop','debug.plumen.page',page); sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(6)
    pic(f"{page}_{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150'))

for n,t in (('kurz','Musterstadt'),('lang','Neustadt_an_der_Beispielstraße'),('ohne','none')):
    sh('setprop','debug.plumen.town',t)
    for lang,night,sc in ((('de',True,'1.0'),('en',False,'1.0'),('de',True,'1.5')) if n!='ohne' else (('de',True,'1.0'),)):
        shot('""',lang,night,sc); pic(f"{n}_{lang}"+('_150' if sc!='1.0' else ''))
show('ende')
