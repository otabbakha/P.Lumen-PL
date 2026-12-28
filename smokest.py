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

def vid(n,secs,f):
    r=subprocess.Popen(['adb','shell','screenrecord','--size','540x1200','--bit-rate','1500000','--time-limit',str(secs),'/sdcard/s.mp4']); time.sleep(1.5); f(); r.wait(); time.sleep(1)
    subprocess.run(['adb','pull','/sdcard/s.mp4','s.mp4']); s=base64.b64encode(open('s.mp4','rb').read()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|v_{n}|{i//4000}|{s[i:i+4000]}')
def sw(a,b,ms=350): sh('input','swipe','500',str(a),'500',str(b),str(ms))
def key(l,n,z): return f"{l}_{'dunkel' if n else 'hell'}"+('' if z=='1.0' else '_150')
def size(w=None):
    if w: sh('wm','size',w[0]); sh('wm','density',w[1])
    else: sh('wm','size','reset'); sh('wm','density','reset')
    time.sleep(3)
JOB=[]
if PART=='e':
    JOB=[('bt','411',l,n,z) for l,n,z in (('de',True,'1.0'),('de',False,'1.0'),('en',True,'1.5'),('de',True,'1.5'))]+[('bt_on','411',l,True,'1.0') for l in ('fr','pt','de')]+[('bt','360',l,n,'1.0') for l,n in (('de',True),('de',False),('en',True))]+[('bt_on','360',l,n,'1.0') for l,n in (('fr',True),('pt',False),('de',True))]+[('bt_on','360','fr',False,'1.5'),('bt_on','360','pt',True,'1.5')]
    last=None
    for page,w,l,n,z in JOB:
        if w!=last: size(('1080x2400','480') if w=='360' else None); last=w
        sh('setprop','debug.plumen.page',page); start(l,n,z); time.sleep(1)
        if w=='360' or z!='1.0': sh('input','swipe','500','1500','500','900' if z=='1.0' else '700','600'); time.sleep(1.5)
        pic(f"knoepfe_{page[2:].strip('_') or 'normal'}_{w}_{key(l,n,z)}")
    print('RES log',sh('logcat','-d','-s','TMPROUND')[-2500:].replace(chr(10),chr(10)+'RES '))
if PART=='f':
    for v in 'AB':
        for l,n,z in (('de',True,'1.0'),('de',False,'1.0'),('de',True,'1.5')):
            sh('setprop','debug.plumen.page','rb_'+v); start(l,n,z); time.sleep(9)
            if v=='A': pic('blatt_normal_'+key(l,n,z))
            b=[b for t,b in nodes() if t in('Strecke','Distance')]; y=b[0][1]+20 if b else 1000; print('RES tile',b)
            sw(y,y+800,700); time.sleep(5)
            if any(t in('LADESTOPPS','CHARGING STOPS') for t,_ in nodes()): print('RES again'); sw(y,y+800,900); time.sleep(5)
             pic(f'blatt_{v}_klein_'+key(l,n,z)); show('RES small')
    def tour():
        time.sleep(1); b=[b for t,b in nodes() if t in('Strecke','Distance')]; y=b[0][1]+20 if b else 1000
        sw(y,y+800,700); time.sleep(2.2); sw(2010,1200,700); time.sleep(2); sh('input','tap','300','600'); time.sleep(2.4); sh('input','tap','500','1850'); time.sleep(2)
    for v in 'AB': sh('setprop','debug.plumen.page','rb_'+v); start('de',True); time.sleep(9); vid('blatt_'+v,17,tour)
show('ende')
