exec(open('smokehead.py').read())
def big(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); im=im.resize((im.width*2//3,im.height*2//3),Image.LANCZOS); o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def swipe2(): sh('input','swipe','540','1500','540','500','400'); time.sleep(2)
def seek(t,n=9):
    for _ in range(n):
        h=[b for x,b in nodes() if x.startswith(t)]
        if h: return h[-1]
        swipe2()
    print('RES !! not found',t)
def go(page,lang='de',night=True,scale='1.0'): sh('setprop','debug.plumen.page',page); start(lang,night,scale); time.sleep(3)
def shot(n): big(n); print('RES',n,[x for x,_ in nodes()][:26])
sh('wm','size','1080x2400')
sh('wm','size','1080x2340')
def tapname(*w):
    for x,b in nodes():
        if any(x.startswith(a) for a in w): tapb(b); return True
    print('RES !! not found',w,[x for x,_ in nodes()][:40])

def bottom(): time.sleep(1)
def pick(*w): tapname(*w)
YEAR=('Year','Jahr','Année','Ano'); ALL=('All','Gesamt','Tout','Tudo')
def scene(name,page,l,n,s,year=False):
    go(page,l,n,s); bottom(); k=f"{name}_{l}_{'dunkel' if n else 'hell'}"+('' if s=='1.0' else '_150')
    shot(k+'_monat')
    if year: pick(*YEAR); time.sleep(1); shot(k+'_jahr')
scene('winter','winter','en',True,'1.0',True)
def film(name,to):
    b=[b for x,b in nodes() if x in to][-1]; x,y=(b[0]+b[2])//2,(b[1]+b[3])//2
    p=subprocess.Popen(['adb','shell','screenrecord','--size','540x1170','--bit-rate','2500000','--time-limit','6','/sdcard/v.mp4']); time.sleep(2); sh('input','tap',str(x),str(y)); p.wait(); time.sleep(1)
    d=subprocess.run(['adb','exec-out','cat','/sdcard/v.mp4'],capture_output=True).stdout; s=base64.b64encode(d).decode(); print('RES film',name,len(d))
    for i in range(0,len(s),4000): print(f'FILM|{name}|{i//4000}|{s[i:i+4000]}')
pick('Month'); time.sleep(1.5); film('monat_jahr',YEAR); film('jahr_monat',('Month',))
scene('winter','winter','en',False,'1.0',True)
scene('sommer','sommer','en',True,'1.0'); scene('mitte','mitte','en',True,'1.0'); scene('duenn','duenn','en',True,'1.0')
scene('leer','leer','en',True,'1.0',True); scene('leer','leer','en',False,'1.0')
scene('winter','winter','de',True,'1.0',True); scene('leer','leer','de',True,'1.0')
scene('winter','winter','de',True,'1.5',True); scene('meilen','wintermi','en',True,'1.0',True); scene('winter','winter','fr',False,'1.0'); scene('winter','winter','pt',True,'1.0')
for l,n in (('en',True),('en',False),('de',True)):
    go('schalter',l,n)
    for _ in range(2): sh('input','swipe','540','1600','540','900','400'); time.sleep(1)
    tapname('New 3D','Neue 3D'); shot('schalter_'+l+('_dunkel' if n else '_hell'))
print('RES done')
