exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def go(nm,pg,lang,night,sc):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(2); show('RES '+nm); big(nm)

def op():
    for _ in range(4):
        h=[b for x,b in nodes() if x in('Altitude','Höhe') and b[1]<2150]
        if h: return h[0]
        swipe()
def shot(nm,pg,lang,night,sc,tapit=False):
    go(nm,pg,lang,night,sc); h=op()
    if tapit and h: tapb(h); time.sleep(1); swipe()
    big(nm)

shot('hoehe_strich_fr_150','altnull','fr',True,'1.5',True); big('hoehe_strich2_fr_150')
go('klima_de','klima','de',True,'1.0'); go('klima_en','klima','en',False,'1.0'); go('klima_fr','klima','fr',True,'1.0'); go('klima_pt','klima','pt',False,'1.0')
go('klima_de_150a','klimaa','de',True,'1.5'); go('klima_de_150b','klimab','de',True,'1.5'); go('klima_fr_150a','klimaa','fr',False,'1.5')
T={'de':('Karte','Einstellungen','Navigation und Karte','Arbeitswege als Steuer','Frühere Fahrten einstufen','Einstufen','Fahrten','Erste Fahrt am Tag'),'en':('Map','Settings','Navigation and map','Mark commutes as Tax','Mark past trips','Mark','Trips','First of the day'),'fr':('Carte','Réglages','Navigation et carte','Trajets domicile-travail en Fiscal','Classer les anciens trajets','Classer','Trajets','Premier du jour')}
def sh1(n): show('RES '+n); big(n)
def tab(t): 
    b=[b for x,b in nodes() if x==t]
    if b: tapb(max(b,key=lambda b:b[1]))
    else: print('!! tab',t)
def low(t,n=6):
    for _ in range(n):
        b=[b for x,b in nodes() if x==t and 300<b[1]<1900]
        if b: return b[0]
        sh('input','swipe','500','1500','500','900','400'); time.sleep(1.5)
    print('!! low',t)
for l,ni,sc in (('de',True,'1.0'),('en',False,'1.0'),('fr',True,'1.5')):
    sh('setprop','debug.plumen.page','ohneort'); start(l,ni,sc); tab(T[l][0]); time.sleep(6); sh1('ohneort_'+l)
sh('setprop','debug.plumen.page','weg2'); start('de',True); tab(T['de'][1]); tapb(low(T['de'][2])); low(T['de'][3]); sh1('weg2_de')
def weg(l,ni,sc,on):
    sh('setprop','debug.plumen.page','weg'); start(l,ni,sc); tab(T[l][1]); tapb(low(T[l][2])); time.sleep(2); b=low(T[l][3])
    if on: tapb(b); time.sleep(2)
    low(T[l][4]); sh1('weg1_'+l)
weg('de',True,'1.0',True); tapb(low(T['de'][7])); time.sleep(2); sh1('weg5_de')
tapb(low(T['de'][4])); sh1('weg3_de'); tapb(low(T['de'][5])); time.sleep(4); sh1('weg_danach_de')
weg('en',False,'1.0',False); weg('fr',True,'1.5',False)
sh('setprop','debug.plumen.page','x'); start('de',True); tab(T['de'][6]); sh1('fahrten1'); swipe(); sh1('fahrten2')
b=[b for x,b in nodes() if x=='Steuer' or x=='Arbeit']
if b: tapb(b[0]); time.sleep(2); sh1('fahrten3'); swipe(); sh1('fahrten4')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
