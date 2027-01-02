exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def sh1(n): show('RES '+n); big(n)
def hit(t):
    b=[b for x,b in nodes() if x==t]
    if b: tapb(max(b,key=lambda b:b[1])); return True
def low(t):
    for _ in range(9):
        b=[b for x,b in nodes() if x==t and 250<b[1]<1950]
        if b: time.sleep(1); tapb(next((c for x,c in nodes() if x==t),b[0])); return
        sh('input','swipe','500','1500','500','900','400'); time.sleep(1.5)
    print('!! low',t)
T={'de':('Einstellungen','Sicherheit und Daten','Gespeicherte Daten','Akkumesswerte'),'fr':('Réglages','Sécurité et données','Données enregistrées','Mesures de la batterie')}
def daten(l,sc):
    sh('setprop','debug.plumen.page','x'); start(l,True,sc); t=T[l]; hit(t[0]); low(t[1]); sh1(f'sicher_{l}'); low(t[2]); time.sleep(4); sh1(f'daten_{l}_{sc[2]}'); low(t[3]); time.sleep(2); sh1(f'daten_blatt_{l}_{sc[2]}'); swipe(); sh1(f'daten_blatt2_{l}_{sc[2]}')
def note(l,sc,ni=True):
    n=f"hinweis_{l}_{sc.replace('.','_')}"; sh('setprop','debug.plumen.page','note'); start(l,ni,sc); time.sleep(2); sh1(n); sh('input','swipe','540','1300','540','700','400'); time.sleep(2); sh1(n+'b')
def essen(l,sc):
    sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS'); sh('setprop','debug.plumen.page','essen'); start(l,True,sc); time.sleep(5); sh('cmd','statusbar','expand-notifications'); time.sleep(3); sh1(f"essen_{l}_{sc.replace('.','_')}"); sh('cmd','statusbar','collapse')
def route(l,sc):
    sh('setprop','debug.plumen.page','route'); start(l,True,sc); hit({'de':'Karte','fr':'Carte'}[l]); time.sleep(12); sh1(f"angabe_{l}_{sc.replace('.','_')}")
for f,a in ((daten,('de','1.0')),(daten,('fr','1.5')),(daten,('de','1.5')),(route,('de','1.5')),(route,('fr','1.5')),(route,('de','1.0'))):
    try: f(*a)
    except Exception as e: print('!!',f.__name__,a,e)
print('RES done')
