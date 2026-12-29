import sqlite3,os,json,xml.etree.ElementTree as ET
exec(open('smoke.py').read().replace('show(sys.argv[2])','')); import io,base64
from PIL import Image
def adb(c): return subprocess.run('adb '+c,shell=True,capture_output=True,text=True).stdout
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB').resize((720,1560))
    o=io.BytesIO(); im.save(o,'JPEG',quality=85); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def res(k): print('RES',k,'|',' / '.join(x.replace('\n',' ')[:60] for x,_ in nodes())[:1500])
def go(): sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(12)
def stop(): sh('am','force-stop','app.plumen'); time.sleep(2)
def pull(d):
    stop(); os.makedirs(d,exist_ok=True)
    for f in ('databases/plumen.db','databases/plumen.db-wal','databases/plumen.db-shm','shared_prefs/settings.xml','shared_prefs/secure.xml','shared_prefs/backup_local.xml','shared_prefs/news.xml'): adb(f'pull /data/data/app.plumen/{f} {d}/')
    db=sqlite3.connect(d+'/plumen.db'); db.row_factory=sqlite3.Row
    r={t:{x[k]:dict(x) for x in db.execute(f'select * from {t}')} for t,k in (('trips','id'),('charges','id'),('kv','key'))}
    r['v']=db.execute('pragma user_version').fetchone()[0]; r['ok']=db.execute('pragma integrity_check').fetchone()[0]
    r['sum']=[db.execute(q).fetchone()[0] for q in ('select count(*) from trips','select sum(distanceKm) from trips','select sum(kwh) from trips','select count(*) from charges','select sum(kwh) from charges','select sum(kwh*pricePerKwh) from charges')]
    for n in ('settings','secure','backup_local','news'):
        p=f'{d}/{n}.xml'; r[n]={e.get('name'):(e.get('value') or e.text or sorted(x.text for x in e)) for e in ET.parse(p).getroot()} if os.path.exists(p) else None
    print('RES',d,'db',r['v'],r['ok'],r['sum']); return r
def cmp(a,b):
    for t in ('trips','charges'):
        x,y=a[t],b[t]; ch=[(i,c,x[i][c],y[i].get(c)) for i in x if i in y for c in x[i] if x[i][c]!=y[i].get(c)]
        print('RES',t,'before',len(x),'after',len(y),'gone',len(set(x)-set(y)),'new',len(set(y)-set(x)),'changed cells',len(ch),ch[:4])
    print('RES kv gone',sorted(set(a['kv'])-set(b['kv'])),'new',sorted(set(b['kv'])-set(a['kv'])),'changed',[k for k in a['kv'] if k in b['kv'] and a['kv'][k]!=b['kv'][k]])
    for n in ('settings','secure','backup_local'):
        x,y=a[n] or {},b[n] or {}
        d=[k for k in x if k in y and x[k]!=y[k]]
        print('RES',n,len(x),len(y),'gone',len(set(x)-set(y)),'new',len(set(y)-set(x)),'changed',len(d),'' if n=='secure' else [(k,x[k],y[k]) for k in d],'' if n=='secure' else sorted(set(y)-set(x)))
    print('RES news',b['news'])
def ver(): print('RES version',' '.join(re.findall(r'version(?:Code|Name)=\S+',sh('dumpsys','package','app.plumen')))) 
def tour(k):
    for t in ('Trips','Statistics','Map','Settings','Vehicle'):
        n=nodes(); h=[b for x,b in n if x==t]
        if not h: print('RES !! no tab',t); continue
        b=h[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(6); res(k+' '+t); big(k+'_'+t.lower())
sh('svc','wifi','disable'); sh('svc','data','disable'); time.sleep(3)
sh('pm','clear','app.plumen'); sh('logcat','-c'); sh('cmd','uimode','night','yes')
ver(); go(); print('RES seed',adb('logcat -d -s PROBE').splitlines()[-1:]); res('old start'); big('alt_start'); tour('alt'); time.sleep(3)
a=pull('old')
print('RES install',adb('install -r new.apk')); ver()
sh('logcat','-c'); go(); res('new first'); big('neu_1_datenschutz')
sh('input','swipe','500','1500','500','900','400'); time.sleep(2); big('neu_1b'); 
b=pull('mid'); print('RES before accepting:'); cmp(a,b)
go(); res('again, not accepted yet')
N=nodes(); hit=[(x,q) for x,q in N if x in('I agree','Agree','Accept','OK','I accept','Agree and continue')]; print('RES buttons',hit)
for x,q in hit[-1:]: sh('input','tap',str((q[0]+q[2])//2),str((q[1]+q[3])//2)); time.sleep(5)
res('after accept'); big('neu_2_neuerungen')
for x,q in [n for n in nodes() if n[0]=='OK'][-1:]: sh('input','tap',str((q[0]+q[2])//2),str((q[1]+q[3])//2)); time.sleep(4)
res('after news'); big('neu_3_danach'); stop(); go(); res('second start'); tour('neu')
c=pull('new'); print('RES at the end:'); cmp(a,c)
print('RES login state shown', [x for x,_ in nodes()][:3])
print('RES crash',adb('logcat -d -b crash')[-1500:]); print('RES exits',sh('dumpsys','activity','exit-info','app.plumen').count('reason=4'))
