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
for SH in ('170_30',):
    sh('setprop','debug.shift',SH)
    # route
    start('en',True); tap('Map',last=True); time.sleep(8)
    part('Where to?'); part('City, address or place',2); sh('input','text','Hambur'); time.sleep(1); sh('input','text','g'); time.sleep(6); sh('input','keyevent','4'); time.sleep(1)
    h=[b for x,b in nodes() if x=='Hamburg' and b[1]>600 and b[0]>100]
    if h: tapb(h[0])
    else: res('search')
    part('Adjust',2); part('EnBW',1); sh('input','keyevent','4'); time.sleep(2)
    for _ in range(3): up(1700,800)
    res('ready'); part('Plan route',4,last=True); part('Not now',60); res('plan'); 
    for c in (['exit'],['enter'],['clock','-e','hhmm','1000'],['notifications','-e','visible','false'],['battery','-e','level','100','-e','plugged','false'],['network','-e','wifi','show','-e','level','4','-e','mobile','hide']): sh('am','broadcast','-a','com.android.systemui.demo','-e','command',*c); time.sleep(1)
    big('route'); h=[(x,b) for x,b in nodes() if 'kW' in x and '→' in x]
    if h: tapb(h[0][1]); time.sleep(15); res('stop'); big('other-stop')
print('RES crash',adb('logcat -d -b crash')[-800:]); print('RES done')
