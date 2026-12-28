import base64,io,sys
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for x,b in nodes():
    if x.startswith('Just look around'): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); break
time.sleep(8); show('demo')
sh('settings','put','global','sysui_demo_allowed','1')
for c in (['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false'],['battery','-e','level','100','-e','plugged','false'],['network','-e','wifi','show','-e','level','4','-e','mobile','hide']): sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c)

L={'de':('Fahrten','Standort','Karte','Zum Auto'),'en':('Trips','Location','Map','To the car')}
def start(lang,night,scale='1.0'):
    sh('settings','put','system','font_scale',scale); sh('cmd','uimode','night','yes' if night else 'no'); sh('cmd','locale','set-app-locales','app.plumen','--user','0','--locales',{'de':'de-DE','en':'en-GB','fr':'fr-FR','pt':'pt-PT'}[lang])
    sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(7)
def find(part,n): return [b for t,b in n if part in t]
def tapb(b): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3)
JOB=[('page','st_'+x,l,n,z) for x,l,n,z in {'a':[('list','en',False,'1.0'),('list100','en',True,'1.0'),('list100','en',False,'1.5'),('listnone','en',True,'1.0'),('sheet','en',True,'1.0'),('sheet','en',False,'1.0'),('sheet','en',True,'1.5'),('route','en',True,'1.0'),('route','en',False,'1.0'),('route','en',True,'1.5')],'b':[('undo','en',True,'1.0'),('undo','en',False,'1.5'),('sheet','de',True,'1.0'),('route','de',True,'1.0'),('undo','de',True,'1.0'),('list100','de',True,'1.0'),('route','fr',False,'1.0'),('sheet','pt',False,'1.0')],'c':[],'d':[('list100','en',False,'1.5')]}[PART]]
sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS')
W={'de':('Fahrten','Standort','Einstellungen','Erweitert','Dezember','Karte'),'en':('Trips','Location','Settings','Advanced','December','Map'),'fr':('Trajets','','','','cembre','')}
for kind,page,lang,night,scale in JOB:
    k=f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
    sh('setprop','debug.plumen.page',page); start(lang,night,scale); time.sleep(2)
    if kind=='page':
        if page=='st_notif': sh('cmd','statusbar','expand-notifications'); time.sleep(3)
        pic(page+'_'+k)
        if page in('st_sheet','st_sheetno','st_food') and scale!='1.0': sh('input','swipe','500','1700','500','900','500'); time.sleep(2); pic(page+'_'+k+'_unten')
        if page=='st_notif': sh('cmd','statusbar','collapse')
        continue
    w=W[lang]
    def seek(part,low=1850):
        for i in range(8):
            n=nodes(); h=[b for b in find(part,n) if b[3]<low and b[1]>150]
            if h: return h[0]
            sh('input','swipe','500','1500','500','900','500'); time.sleep(1.5)
        print('RES !! not seen',part,k,[t for t,_ in n][:60]); return None
    if kind=='trip':
        tap(w[0],last=True); time.sleep(2)
        b=seek(w[4]); 
        if b: tapb(b)
        b=seek('≈ Musterstadt',1800)
        pic('liste_'+k)
        if b:
            tapb(b); time.sleep(5); show('RES day'); pic('tag_'+k)
            sh('input','swipe','500','1600','500','800','500'); time.sleep(2); pic('tag2_'+k)
    if kind=='adv':
        tap(w[2],last=True); b=seek(w[3])
        if b: tapb(b)
        seek('Ergänzte Temp'); pic('erweitert_'+k)
    if kind=='loc':
        seek(w[1],1950); pic('zeile_'+k); tap(w[1]); pic('standort_'+k); sh('input','keyevent','4'); time.sleep(2)
        tap(w[5],last=True); time.sleep(7); pic('karte_'+k)
show('ende')

print('RES log',sh('logcat','-d','-s','TMPSTOPS')[-3000:].replace('\n','\nRES '))
if PART=='c':
    sh('setprop','debug.plumen.page','none'); sh('settings','put','global','auto_time','0'); sh('setprop','persist.sys.timezone','UTC')
    print('RES date',sh('date','122810302026.00'))
    start('en',True); 
    def part(t,wait=4,last=False):
        h=[b for x,b in nodes() if t in x]
        if not h: print('RES !! not found',t,'|',' / '.join(x.replace(chr(10),' ')[:40] for x,_ in nodes())[:700]); return False
        b=h[-1 if last else 0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(wait); return True
    def res(k): print('RES',k,'|',' / '.join(x.replace(chr(10),' ')[:70] for x,_ in nodes())[:1800])
    tap('Map',last=True); time.sleep(8)
    part('Nearby charging stations',5); pic('e1_liste'); part('100 kW+',2); pic('e2_liste100'); res('list'); tap('Close'); time.sleep(2)
    part('Where to?'); res('planner')
    part('City, address or place',2); sh('input','text','Hambur'); time.sleep(1); sh('input','text','g'); time.sleep(6); sh('input','keyevent','4'); time.sleep(1); res('search')
    h=[b for x,b in nodes() if 'Hamburg' in x]; print('RES hits',h)
    h=[b for x,b in nodes() if x=='Hamburg' and b[1]>600 and b[0]>100]
    if h: tapb(h[0])
    part('Adjust',2); part('EnBW',1); sh('input','keyevent','4'); time.sleep(2)
    for _ in range(3): sh('input','swipe','500','1700','500','800','300'); time.sleep(1)
    res('ready'); part('Plan route',4,last=True); part('Not now',45); res('plan'); pic('e3_route')
    sh('input','swipe','500','1500','500','1100','400'); time.sleep(2)
    def top(k): 
        for _ in range(3): sh('input','swipe','500','1000','500','1700','200'); time.sleep(1)
        n=[x for x,_ in nodes()]; print('RES total',k,n[n.index('incl. charging')+1] if 'incl. charging' in n else n[:20])
        sh('input','swipe','500','1500','500','1100','400'); time.sleep(2)
    res('card'); part('Change stop',15); res('changed'); pic('e4_geaendert'); top('changed'); part('Undo',4); res('undone'); top('undone'); pic('e5_zurueck')
    h=[b for x,b in nodes() if 'kW' in x and '→' in x]
    if h: tapb(h[0]); time.sleep(1); res('sheet early'); time.sleep(12); res('sheet'); pic('e6_blatt')
    h=[(x,b) for x,b in nodes() if ' min' in x and 'kW' in x and '→' not in x]
    if h: print('RES pick',h[0][0]); tapb(h[0][1]); time.sleep(12); res('picked'); pic('e7_gewaehlt'); top('picked')
    part('Close',4,last=True); res('closed card'); pic('e8_x')
