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
for l,n,s in (('de',True,'1.0'),('en',False,'1.0'),('de',True,'1.5')):
    k=f"{l}_{'dunkel' if n else 'hell'}_{s.replace('.','')}"
    go('car',l,n,s); shot('fahrzeug_'+k)
    if s=='1.0': tapname('Wake up','Wecken','Aufwecken'); shot('befehl_'+k)
    go('help',l,n,s)
    for _ in range(4):
        h=[b for x,b in nodes() if x.startswith('What') and 'new' in x or x.startswith('Neuerungen') or x.startswith('Was ist neu')]
        if h: tapb(h[-1]); break
        sh('input','swipe','540','1700','540','900','400'); time.sleep(2)
    shot('neu_oben_'+k); sh('input','swipe','540','1700','540','1100','500'); time.sleep(2); shot('neu_mitte_'+k)
    go('tips',l,n,s)
    for _ in range(12): swipe2()
    shot('tipps_'+k)
print('RES done')
