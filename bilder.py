exec(open('smokehead.py').read())
def adb(c): return subprocess.run('adb '+c,shell=True,capture_output=True,text=True).stdout
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=93,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def res(k): print('RES',k,'|',' / '.join(x.replace(chr(10),' ')[:70] for x,_ in nodes())[:1800])
def part(t,wait=4,last=False):
    h=[b for x,b in nodes() if t in x]
    if not h: print('RES !! not found',t); res('there'); return False
    b=h[-1 if last else 0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(wait); return True
def up(a=1500,b=1000): sh('input','swipe','540',str(a),'540',str(b),'600'); time.sleep(2)
sh('settings','put','global','auto_time','0'); sh('setprop','persist.sys.timezone','Europe/Berlin'); sh('date','122910002026.00')
start('en',True); res('home')
# statistics
tap('Statistics',last=True); time.sleep(4)
for i in range(16):
    n=nodes(); h=find('What changes your range',n)
    if h and h[0][1]<700: break
    up(1500,1100)
res('tips'); big('range-tips')
# news
tap('Settings',last=True); time.sleep(3)
for i in range(8):
    n=nodes(); h=[b for t,b in n if t=="What's new" and b[3]<2100]
    if h: break
    up(1700,1000)
if h: tapb(h[0]); time.sleep(3)
else: res('settings')
res('news'); big('whats-new'); up(); big('whats-new-2'); sh('input','keyevent','4'); time.sleep(2)
# route
start('en',True); tap('Map',last=True); time.sleep(8)
part('Where to?'); part('City, address or place',2); sh('input','text','Hambur'); time.sleep(1); sh('input','text','g'); time.sleep(6); sh('input','keyevent','4'); time.sleep(1)
h=[b for x,b in nodes() if x=='Hamburg' and b[1]>600 and b[0]>100]
if h: tapb(h[0])
else: res('search')
part('Adjust',2); part('EnBW',1); sh('input','keyevent','4'); time.sleep(2)
for _ in range(3): up(1700,800)
res('ready'); part('Plan route',4,last=True); part('Not now',60); res('plan'); big('route'); up(1500,1100); big('route-2'); up(1500,1100); res('plan 2'); big('route-3')
h=[(x,b) for x,b in nodes() if 'kW' in x and '→' in x]
if h: print('RES stop',h[0][0]); tapb(h[0][1]); time.sleep(15); res('stop'); big('other-stop'); up(1600,1200); big('other-stop-2'); up(1600,1200); big('other-stop-3'); res('stop 3')
# the houses to try
sh('am','force-stop','app.plumen')
P='/data/data/app.plumen/shared_prefs/settings.xml'; x=sh('cat',P); x=re.sub(r'\s*<boolean name="(map_3d|map_houses)"[^>]*/>','',x).replace('</map>','<boolean name="map_3d" value="true" /><boolean name="map_houses" value="true" /></map>')
open('s.xml','w').write(x); own=sh('stat','-c','%U',P).strip(); adb('push s.xml '+P); sh('chown',own+':'+own,P); sh('restorecon',P)
start('en',True); tap('Map',last=True); time.sleep(40); res('map'); big('houses')
print('RES crash',adb('logcat -d -b crash')[-800:]); print('RES done')
