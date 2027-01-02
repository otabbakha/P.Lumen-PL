MODE='neu'
exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def sh1(n): show('RES '+n); big(n)
def tab(t):
    b=[b for x,b in nodes() if x==t]
    if b: tapb(max(b,key=lambda b:b[1]))
    else: print('!! tab',t)
K={'de':('Karte','Zum Auto'),'en':('Map','To the car'),'fr':('Carte','Vers la voiture')}
def ort():
    x=subprocess.run('adb logcat -d -s ORT:I',shell=True,capture_output=True,text=True).stdout.split('ENDE')
    return [l.split(': ',1)[1].split('|') for l in (x[-2] if len(x)>1 else '').splitlines() if '|' in l]
def karte(l,ni,sc,pg):
    sh('setprop','debug.plumen.page',pg); start(l,ni,sc); tab(K[l][0]); time.sleep(6)
    sh('input','tap','980','430') if False else None
    b=[b for x,b in nodes() if x in('Zu meinem Auto','Zum Auto','To my car','To the car','Vers ma voiture')]
    if b: tapb(b[-1])
    time.sleep(8)
def crash(n):
    x=subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout
    for q in x.splitlines():
        if 'pid:' in q or 'signal' in q or '#0' in q or 'Cmdline' in q or 'FATAL' in q or 'Process' in q: print('RES',n,q[:220])
NEU=MODE=='neu'
if NEU:
    for z,ni in (('15.5',True),('16.5',True),('17',False),('18',True)):
        karte('de',ni,'1.0','ort'+z); sh1('ort'+z.replace('.','_')); 
        for o in ort()[:60]: print('RES ort',z,o)
    seen=set(); karte('de',True,'1.0','ort17.5'); first=ort()
    for want in ('SUPERMARKET','MUSEUM','RESTAURANT','PHARMACY','DOCTOR','SIGHT','HOSPITAL'):
        o=[o for o in first if o[0]==want and 60<int(o[1])<1000 and 380<int(o[2])<1900]
        if not o: print('!! none',want); continue
        o=o[0]; sh('input','tap',o[1],o[2]); time.sleep(6); print('RES tap',o); sh1('blatt_'+want.lower())
        u=[b for x,b in nodes() if x.startswith('Heute')]
        if u and want in('SUPERMARKET','MUSEUM'): tapb(u[0]); sh1('woche_'+want.lower())
        sh('input','keyevent','4'); time.sleep(2); b=[b for x,b in nodes() if x=='Zu meinem Auto']
        if b: tapb(b[-1]); time.sleep(6); first=ort() or first
    karte('fr',False,'1.5','ort17.5')
    o=[o for o in ort() if o[0] in('RESTAURANT','SUPERMARKET','MUSEUM') and 60<int(o[1])<1000 and 380<int(o[2])<1700]
    if o: sh('input','tap',o[0][1],o[0][2]); time.sleep(6); sh1('blatt_fr_150')
for ni in (True,False):
    karte('de',ni,'1.0','ort17'); tab('Karte in 3D zeigen'); time.sleep(10); sh1(MODE+'_3d_'+('dunkel' if ni else 'hell'))
for sc in ('1.0','1.5'):
    sh('setprop','debug.plumen.page','route'); start('de',True,sc); tab('Karte'); time.sleep(12); sh1(MODE+'_route_'+sc.replace('.','_'))
crash('x'); print('RES done')
