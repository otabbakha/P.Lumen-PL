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
if PART=='play':
    for nm,size,scale in (('norm','1080x2400','1.0'),('gross','1080x2400','1.5'),('niedrig','1080x1500','1.0')):
        sh('wm','size',size)
        for night in ((True,False) if nm=='norm' else (True,)):
            t='dunkel' if night else 'hell'
            go('card',night=night,scale=scale); shot(f'karte_{nm}_{t}')
            go('aa',night=night,scale=scale); shot(f'aa_{nm}_{t}')
            go('help',night=night,scale=scale); b=seek('Tester in' if False else 'Tester'); shot(f'hilfe_{nm}_{t}')
            if b: 
                b=[y for x,y in nodes() if x.startswith('Tester')][-1]; tapb(b); shot(f'blatt_{nm}_{t}'); swipe2(); shot(f'blatt2_{nm}_{t}')
else:
    for nm,size,scale in (('norm','1080x2400','1.0'),('gross','1080x2400','1.5'),('niedrig','1080x1500','1.0')):
        sh('wm','size',size)
        for night in ((True,False) if nm=='norm' else (True,)):
            t='dunkel' if night else 'hell'
            for page in ('tips','tips0') if nm!='niedrig' else ('tips',):
                go(page,night=night,scale=scale); 
                for _ in range(12): swipe2()
                shot(f'{page}_{nm}_{t}')
                if page=='tips':
                    for w in ('Kälte','Kalt','Schnell','Kurz'):
                        h=[b for x,b in nodes() if x.startswith(w)]
                        if h: tapb(h[-1]); shot(f'{page}_blatt_{nm}_{t}_{w[:4]}'); break
print('RES done')
