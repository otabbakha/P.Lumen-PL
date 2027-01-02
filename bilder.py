exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def go(nm,pg,lang,night,sc):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(2); show('RES '+nm); big(nm)

def op():
    for _ in range(4):
        h=[b for x,b in nodes() if x in('Altitude','Höhe') and b[1]<2150]
        if h: return h[0]
        swipe()
def shot(nm,pg,lang,night,sc,tapit=False):
    go(nm,pg,lang,night,sc); h=op()
    if tapit and h: tapb(h); time.sleep(1); swipe()
    big(nm)

T={'de':('Karte','Einstellungen','Navigation und Karte','Arbeitswege als Steuer','Frühere Fahrten einstufen','Einstufen','Fahrten','Erste Fahrt am Tag'),'en':('Map','Settings','Navigation and map','Mark commutes as Tax','Mark past trips','Mark','Trips','First of the day'),'fr':('Carte','Réglages','Navigation et carte','Trajets domicile-travail en Fiscal','Classer les anciens trajets','Classer','Trajets','Premier du jour')}
def sh1(n): show('RES '+n); big(n)
def tab(t): 
    b=[b for x,b in nodes() if x==t]
    if b: tapb(max(b,key=lambda b:b[1]))
    else: print('!! tab',t)
def low(t,n=6):
    for _ in range(n):
        b=[b for x,b in nodes() if x==t and 300<b[1]<1900]
        if b:
            time.sleep(1.5); return next((c for x,c in nodes() if x==t),b[0])
        sh('input','swipe','500','1500','500','900','400'); time.sleep(1.5)
    print('!! low',t)

def weg(l,ni,sc,on):
    sh('setprop','debug.plumen.page','weg'); start(l,ni,sc); tab(T[l][1]); tapb(low(T[l][2])); time.sleep(3); b=low(T[l][3])
    if on and b: tapb(b); time.sleep(3)
    sh1('weg0_'+l)
    if sc!='1.0': sh('input','swipe','500','1400','500','900','600'); time.sleep(2)
    sh1('weg1_'+l)
def crash(n):
    x=subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout
    for q in x.splitlines():
        if 'pid:' in q or 'signal' in q or '#0' in q or 'Cmdline' in q or 'FATAL' in q or 'Process' in q: print('RES',n,q[:220])
crash('vorher')
def ziehen(y1,y2): sh('input','swipe','540',str(y1),'540',str(y2),'700'); time.sleep(2)
for sc,l in (('1.5','fr'),('1.0','de')):
    sh('setprop','debug.plumen.page','echt'); start(l,True,sc); time.sleep(6)
    ziehen(1000,300); sh1('echtA_'+l); ziehen(1750,900); sh1('echtB_'+l); ziehen(1750,900); sh1('echtC_'+l)
crash('a')
for l,ni,sc in (('fr',True,'1.5'),('en',False,'1.0')):
    try:
        weg(l,ni,sc,True); tapb(low(T[l][4])); sh1('weg3_'+l)
    except Exception as e: print('!!',e); sh1('wegx_'+l)
crash('b'); print('RES done')
