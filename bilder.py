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
tap('Statistics',last=True); time.sleep(4)
for i in range(16):
    n=nodes(); h=[q for t,q in n if t.upper()=='WHAT CHANGES YOUR RANGE' and q[3]<1900]
    if h: break
    up(1500,1000)
up(1700,900); res('tips'); part('All',3); up(1700,900); res('tips all'); big('range-tips')
part('Cold',4); res('cold'); big('range-tips-cold'); sh('input','keyevent','4'); time.sleep(2)
tap('Settings',last=True); time.sleep(3)
for i in range(6):
    h=[b for t,b in nodes() if t=='Help and about' and b[3]<2050]
    if h: break
    up(1700,1000)
tapb(h[0]); time.sleep(2); res('help')
for i in range(6):
    h=[b for t,b in nodes() if t=="What's new" and b[3]<2050]
    if h: break
    up(1700,1000)
if h: tapb(h[0]); time.sleep(3)
res('news'); big('whats-new'); sh('input','keyevent','4'); time.sleep(2)
# the houses to try
sh('am','force-stop','app.plumen')
P='/data/data/app.plumen/shared_prefs/settings.xml'; x=sh('cat',P); x=re.sub(r'\s*<boolean name="(map_3d|map_houses)"[^>]*/>','',x).replace('</map>','<boolean name="map_3d" value="true" /><boolean name="map_houses" value="true" /></map>')
open('s.xml','w').write(x); own=sh('stat','-c','%U',P).strip(); adb('push s.xml '+P); sh('chown',own+':'+own,P); sh('restorecon',P)
start('en',True); tap('Map',last=True); time.sleep(40); res('map'); big('houses')
print('RES crash',adb('logcat -d -b crash')[-800:]); print('RES done')
