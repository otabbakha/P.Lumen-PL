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
if PART=='play':
    sh('wm','size','1080x1500'); go('sheet'); b=seek('Tester'); tapb(b)
    for i in range(3): sh('input','swipe','540','1200','540','300','400'); time.sleep(1.5)
    shot('blatt_niedrig_unten')
    go('card'); sh('input','swipe','540','1100','540','300','400'); time.sleep(2); shot('karte_niedrig_unten')
else:
    for s in ('1.0','1.5'):
        go('tips','en',True,s)
        for _ in range(12): swipe2()
        shot('meilen_'+s.replace('.',''))
        for w in ('Cold','Fast','Short'):
            h=[b for x,b in nodes() if x.startswith(w)]
            if h: tapb(h[-1]); shot('meilen_blatt_'+s.replace('.','')); break
print('RES done')
