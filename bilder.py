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

def log(): print('RES',subprocess.run('adb logcat -d -s NAMEN:I | tail -2',shell=True,capture_output=True,text=True).stdout)
for z in ('17','16'):
    for v in ('n','b','o','p','z'):
        karte('de',False,'1.0',v+'_'+z); 
        if not [1 for x,b in nodes() if x=='2D']: 
            print('RES tap 3D'); b=[b for x,b in nodes() if '3D' in x]; b and tapb(b[-1])
        time.sleep(14); sh1(f'name_{v}_{z}'); log()
b=[x for x,_ in nodes()]; print('RES',b)
b=[b for x,b in nodes() if 'ebäude' in x or 'äuser' in x]
if b: tapb(b[-1]); time.sleep(25); sh1('name_haus_16'); log()
print('RES done')
