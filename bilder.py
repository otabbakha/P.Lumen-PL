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

W=('SUPERMARKET','MUSEUM','RESTAURANT','PHARMACY','DOCTOR','HOSPITAL','PARKING','STORE','CAFE')
def log(): print('RES',subprocess.run('adb logcat -d -s NAMEN:I | tail -1',shell=True,capture_output=True,text=True).stdout)
def drei(v,ni,l='de',sc='1.0'):
    karte(l,ni,sc,v+'_17')
    b=[b for x,b in nodes() if x in('Karte in 3D zeigen','Show map in 3D')]
    if b: tapb(b[-1])
    time.sleep(14); n=f"name_{v}_{'dunkel' if ni else 'hell'}"; sh1(n); log(); return n
def auf(l,ni,sc,want,zs,post=''):
    for z in zs:
        karte(l,ni,sc,'m_'+z); o=[o for o in ort() if o[0]==want and 60<int(o[1])<880 and 380<int(o[2])<1750]
        if not o: continue
        o=o[0]; sh('input','tap',o[1],str(int(o[2])+126)); time.sleep(7); print('RES tap',want,z,o); sh1('blatt_'+want.lower()+post)
        u=[b for x,b in nodes() if x.startswith(('Heute',"Aujourd",'Today'))]
        if u: tapb(u[0]); time.sleep(1); sh1('woche_'+want.lower()+post)
        return
    print('!! none',want)
def haus(v,ni):
    n=drei(v,ni); sh('input','tap','984','1568'); time.sleep(30); sh1(n+'_haeuser'); log()
auf('en',False,'1.0','RESTAURANT',('16','17'),'_en')
haus('h',False); haus('c',False); haus('h',True)
print('RES done')
