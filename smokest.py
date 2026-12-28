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
JOB={'a':[('page','st_list','en',True,'1.0'),('page','st_list100','en',True,'1.0'),('page','st_listnone','en',True,'1.0'),('page','st_sheet','en',True,'1.0'),('page','st_sheetno','en',True,'1.0'),('page','st_route','en',True,'1.0'),('page','st_undo','en',True,'1.0'),('page','st_food','en',True,'1.0'),('page','st_notif','en',True,'1.0'),('page','st_list','en',False,'1.5'),('page','st_listnone','en',False,'1.5'),('page','st_sheetno','en',False,'1.5'),('page','st_undo','en',False,'1.5'),('page','st_notif','en',False,'1.5'),('page','st_list100','de',True,'1.0'),('page','st_route','de',True,'1.0')],'b':[('page','st_list','en',False,'1.0'),('page','st_list100','en',False,'1.0'),('page','st_listnone','en',False,'1.0'),('page','st_sheet','en',False,'1.0'),('page','st_sheetno','en',False,'1.0'),('page','st_route','en',False,'1.0'),('page','st_undo','en',False,'1.0'),('page','st_food','en',False,'1.0'),('page','st_notif','en',False,'1.0'),('page','st_list100','en',True,'1.5'),('page','st_sheet','en',True,'1.5'),('page','st_route','en',True,'1.5'),('page','st_food','en',True,'1.5')]}[PART]
sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS')
W={'de':('Fahrten','Standort','Einstellungen','Erweitert','Dezember','Karte'),'en':('Trips','Location','Settings','Advanced','December','Map'),'fr':('Trajets','','','','cembre','')}
for kind,page,lang,night,scale in JOB:
    k=f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
    sh('setprop','debug.plumen.page',page); start(lang,night,scale)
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
