import sys,time,json,gzip,subprocess
from ui import sh,nodes,show,tap,swipe
def adb(*a): return subprocess.run(['adb',*a],capture_output=True,text=True)
def find(name,n=6,contains=False):
    for _ in range(n):
        ns=nodes(); hit=[b for t,b in ns if t==name or contains and name in t]
        if hit: b=hit[0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3); return True
        swipe()
    print('!! not found',name); show('missing '+name)
    if name not in ('SAVE','Security and data'): sys.exit(1)
    return False
def prefs(done):
    sh('am','force-stop','app.plumen'); uid=sh('stat','-c','%u','/data/data/app.plumen').strip()
    x="<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name='setup_done' value='true'/><int name='terms_accepted' value='11'/><boolean name='notes_asked' value='true'/><string name='language'>ENGLISH</string></map>"
    open('p.xml','w').write(x); adb('push','p.xml','/data/local/tmp/p.xml'); print(sh('ls -lZ /data/data/app.plumen/shared_prefs; cat /data/local/tmp/p.xml > /data/data/app.plumen/shared_prefs/settings.xml; rm -f /data/data/app.plumen/shared_prefs/settings.xml.bak; chown '+uid+':'+uid+' /data/data/app.plumen/shared_prefs/settings.xml; ls -lZ /data/data/app.plumen/shared_prefs'))
def start(): sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(6)
def backup_page():
    find('Settings'); find('Security and data',contains=False); show('security')
    if not any(t=='Restore from file' for t,_ in nodes()): find('Backup',contains=True) 
    show('backup page')
def pick(name):
    find('Restore from file'); show('picker')
    if not any(t==name for t,_ in nodes()):
        tap('Show roots'); show('roots'); ns=nodes(); hit=[b for t,b in ns if t=='Downloads']
        if hit: b=hit[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3)
        show('downloads')
    find(name); show('before restore'); find('Replace data on this phone'); time.sleep(3); show('after restore')
def save(to):
    before=set(sh('ls','/sdcard/Download').split('\n'))
    find('Create backup'); show('save dialog'); find('SAVE',2) or find('Save',2); time.sleep(4); show('saved')
    new=[f for f in sh('ls','/sdcard/Download').split('\n') if f.strip() and f not in before]; print('files',new)
    if new: adb('pull','/sdcard/Download/'+new[0],to)
    return new[0] if new else None
def load(f): return json.load(gzip.open(f))
def compare(a,b,name):
    print('==',name)
    for k in ('trips','charges'):
        key=lambda t:(t.get('start') or t.get('startedAt') or 0,json.dumps(t,sort_keys=True))
        x,y=sorted(a[k],key=key),sorted(b[k],key=key); d={}
        for p,q in zip(x,y):
            for f in set(p)|set(q):
                if p.get(f)!=q.get(f): d.setdefault(f,(p.get(f),q.get(f)))
        print(k,len(x),len(y),'identical' if x==y else 'fields that differ (first example): %s'%d)
    sa,sb=a['settings'],b['settings']; print('settings',len(sa),len(sb),'changed/missing:',{k:(sa[k],sb.get(k)) for k in sa if sa[k]!=sb.get(k)},'new:',sorted(set(sb)-set(sa)))
    ka={x['key']:x['value'] for x in a['kv']}; kb={x['key']:x['value'] for x in b['kv']}
    print('kv',len(ka),len(kb),'changed/missing:',[k for k in ka if ka[k]!=kb.get(k)],'new:',sorted(set(kb)-set(ka)))
adb('push','seed.plumen','/sdcard/Download/seed.plumen'); sh('content','call','--uri','content://media','--method','scan_volume','--arg','external_primary')
def version(): print('\n'.join(l.strip() for l in sh('dumpsys','package','app.plumen').split('\n') if 'versionName' in l or 'versionCode' in l or 'installerPackage' in l or 'signatures=' in l))
print('##### GITHUB VERSION'); print(adb('install','-g','github.apk').stdout); version()
start(); show('fresh'); prefs(True); start(); show('home'); backup_page(); pick('seed.plumen')
f=save('a.plumen')
if f:
    a=load('a.plumen'); compare(load('seed.plumen'),a,'seed -> GitHub version')
    sh('am','force-stop','app.plumen')
    print('##### OVER IT'); print(adb('install','-r','-g','play.apk').stdout); version(); start(); show('after update'); backup_page(); c=save('c.plumen')
    if c: compare(a,load('c.plumen'),'GitHub version -> Play version over it')
    print('##### UNINSTALL'); print(adb('uninstall','app.plumen').stdout, sh('ls','/sdcard/Download'))
    print('##### PLAY VERSION'); print(adb('install','-g','play.apk').stdout); version(); start(); show('fresh play')
    prefs(True); start(); backup_page(); pick(f); g=save('b.plumen')
    if g: compare(a,load('b.plumen'),'GitHub backup -> Play version')
    find('Trips'); show('trips'); find('Statistics'); show('statistics'); find('Vehicle'); show('vehicle')
