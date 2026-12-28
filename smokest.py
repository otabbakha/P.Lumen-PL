exec(open('smokehead.py').read())
def part(t):
    for x,b in nodes():
        if x.startswith(t): tapb(b); return True
    print('RES !! not found',t,[x for x,_ in nodes()][:30])
def tapt(t):
    h=[b for x,b in nodes() if x==t]
    if h: tapb(h[-1])
night=PART=='dunkel'
def big(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); print('RES size',n,im.size); im=im.resize((1600,960),Image.LANCZOS); o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
sh('settings','put','secure','immersive_mode_confirmations','confirmed')
sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.scene','1')
CAM=[('neu','53.572478_9.9812_17.2_60_266_-0.2_0.5_270'),('weiter','53.572478_9.9812_16.9_60_264_-0.2_0.5_270')]
for w,d,t in (('3200x1920','640','glatt'),('1600x960','320','normal')):
    sh('wm','size',w); sh('wm','density',d); sh('setprop','debug.kind','c'); sh('setprop','debug.cam',CAM[0][1]); start('en',night); time.sleep(20)
    for n,cam in CAM[:2 if t=='glatt' else 1]:
        sh('setprop','debug.cam',cam); time.sleep(40 if t=='glatt' else 25); big(f'eigen_{n}_{t}_{PART}')
    print('RES log',subprocess.run(['adb','logcat','-d','-s','TmpCity'],capture_output=True,text=True).stdout[-900:].replace(chr(10),' ~ '))
print('RES mbgl',subprocess.run("adb logcat -d | grep -i 'mbgl\|maplibre' | grep -iE 'warn|error| E | W ' | tail -8",shell=True,capture_output=True,text=True).stdout[:1200].replace(chr(10),' ~ '))
print('RES done')
