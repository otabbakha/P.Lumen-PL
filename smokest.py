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
R='53.115012_9.985908'
CAM=[('5','bild5','53.442726_9.91924_16.6_60_159_-0.2_0.5_165'),('5','bild5b','53.44116_9.920074_17.0_60_154_-0.2_0.5_157'),('5','bild5c','53.442726_9.91924_16.2_55_159_-0.2_0.5_165')]
sh('wm','size','3200x1920'); sh('wm','density','640'); sh('setprop','debug.kind','c')
for sc,n,cam in CAM:
    sh('setprop','debug.scene',sc); sh('setprop','debug.cam',cam); start('en',night); time.sleep(48); big(f'{n}_{PART}')
print('RES log',subprocess.run(['adb','logcat','-d','-s','TmpCity'],capture_output=True,text=True).stdout[-900:].replace(chr(10),' ~ '))
print('RES mbgl',subprocess.run("adb logcat -d | grep -i 'mbgl' | grep -iE 'error|parse| E | W ' | tail -8",shell=True,capture_output=True,text=True).stdout[:1200].replace(chr(10),' ~ '))
print('RES done')
