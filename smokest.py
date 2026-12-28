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

def klima(pg,l,n,s='1.0'): go(pg,l,n,s); sh('input','swipe','540','1500','540','1250' if s=='1.0' else '1000','400'); time.sleep(2); shot(f"{pg}_{l}_{'dunkel' if n else 'hell'}"+('' if s=='1.0' else '_150'))
for l,n in (('en',True),('en',False),('de',True)):
    for pg in ('klima1','klima2','klima3','klima4'): klima(pg,l,n)
    go('ohneort',l,n); time.sleep(10); shot('ohneort_'+l+('_dunkel' if n else '_hell'))
for l in ('de','en'): klima('klima3',l,True,'1.5')
klima('klima1','de',True,'1.5'); klima('klima4','de',True,'1.5')
print('RES done')
