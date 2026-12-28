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
sh('setprop','debug.plumen.page','navi'); sh('setprop','debug.way','0'); sh('setprop','debug.drive','0')
C1='53.572478_9.9812_17.2_60_266_-0.2_0.5_270'
sh('wm','size','3200x1920'); sh('wm','density','640'); sh('setprop','debug.scene','4'); sh('setprop','debug.kind','c')
for n,cam in (('bild4','53.572478_9.9812_16.7_60_30_0.0_0.2_30'),('bild4b','53.5757_9.97745_16.7_58_60_0.0_0.2_345')):
    sh('setprop','debug.cam',cam); start('en',night); time.sleep(50); big(n+'_'+PART)
sh('setprop','debug.scene','1'); sh('setprop','debug.cam',C1); sh('setprop','debug.drive','20'); sh('logcat','-c')
for w,d in (('1600x960','320'),('3200x1920','640')):
    sh('wm','size',w); sh('wm','density',d)
    for k in '0c':
        sh('setprop','debug.kind',k); start('en',night); time.sleep(52)
        print('RES drive',w,k,[l.split('TmpCity : ')[-1] for l in subprocess.run(['adb','logcat','-d','-s','TmpCity'],capture_output=True,text=True).stdout.splitlines() if 'drive' in l][-1:])
print('RES done')
