exec(open('smokehead.py').read())
sh('settings','put','global','hide_error_dialogs','1')
for t,b in nodes():
    if t=='Wait': tapb(b); break
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB').resize((720,1600))
    o=io.BytesIO(); im.save(o,'JPEG',quality=82); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
print('RES sdk',subprocess.run('adb shell getprop ro.build.version.release; adb shell getprop ro.build.version.sdk',shell=True,capture_output=True,text=True).stdout.split())
def texts(): return [t for t,b in nodes() if t]
for w in ('small','large'):
    sh('setprop','debug.plumen.pin',w); start('en',False); time.sleep(3); big('pin_'+w)
    n=nodes(); b=[x for t,x in n if t.lower() in('add to home screen','add automatically','add','add widget')]
    print('RES pin',w,[t for t,_ in n][:8]); 
    if b: tapb(b[0])
sh('setprop','debug.plumen.pin','""'); sh('dumpsys','deviceidle','disable')
k=[0]; bad=[0,0]
def put(st,soc): k[0]+=1; sh('setprop','debug.plumen.car',f'{k[0]}:{st}:{soc}')
def look(tag,soc,shot=False):
    t=texts()
    for d in (1,-1,-1):
        if 'P.Lumen small' in t: break
        sh('input','swipe','900' if d>0 else '180','1500','180' if d>0 else '900','1500','250'); time.sleep(2); t=texts()
     hit=sum(1 for x in t if x.strip()==str(soc)); bad[0]+=1
    if hit<2 or shot:
        if hit<2: bad[1]+=1
        if hit<2 and bad[1]<15: print('RES miss',tag,soc,'found',hit,'|',' / '.join(t)[:260])
        if shot or bad[1]<12: big(tag)
sh('input','keyevent','KEYCODE_HOME'); time.sleep(3); big('home'); print('RES home',texts())
for dark in (False,True):
    sh('cmd','uimode','night','yes' if dark else 'no'); time.sleep(4)
    for p in ('0','1'):
        sh('setprop','debug.plumen.pic',p); tag=('dark' if dark else 'light')+('_pic' if p=='1' else '')
        for j,(st,soc) in enumerate((('park',70),('charge',71),('drive',69),('park',68),('charge','x'),('drive','x'))):
            put(st,soc); time.sleep(9); look(f'{tag}_{j}{st}_{soc}','–' if soc=='x' else soc,True)
print('RES states done',bad)
# two readings shortly after each other
q=[0,0]
for j in range(12):
    put('park',20+2*j); time.sleep(2+j%3); put('charge' if j%2 else 'park',21+2*j); time.sleep(7)
    b=bad[1]; look(f'pair{j}',21+2*j); q[0]+=1; q[1]+=bad[1]>b
print('RES pairs',q)
sh('cmd','uimode','night','no')
for j in range(36):
    st='charge' if j<18 else 'drive'; put(st,40+j); time.sleep(50 if j%3 else 4); look(f'long{j}',40+j,j%9==8)
print('RES long done',bad)
print('RES err',subprocess.run('adb logcat -d | grep -iE "glance|AppWidget|RemoteViews|TMPW.*E |exceeds" | grep -v "TMPW" | grep -iE " [EW] " | grep -i "plumen\\|glance\\|exceed\\|error" | cut -c1-220 | sort -k6 | uniq -f5 -c | head -30',shell=True,capture_output=True,text=True).stdout.replace('\n','\nRES '))
print('RES crash',subprocess.run('adb logcat -d -b crash | grep "app.plumen" | head -5',shell=True,capture_output=True,text=True).stdout)
print('RES done')
