exec(open('smokehead.py').read())
import os
def pic2(n):  # full-size for crops
    return Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS')
def go(page,lang,night,scale='1.0'): sh('setprop','debug.plumen.page',page); start(lang,night,scale); time.sleep(3)
def key(lang,night,scale): return f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
D,H=True,False
JOB={'c':[('upd_card','pt',D,'1.5'),('upd_card','fr',H,'1.5'),('upd_card','de',D,'1.5')],'d':[]}[PART]
if PART=='b':
    for lang in('en','de'):
        for night in(D,H):
            for id,page in((24,'st_sheet'),(22,'st_list100')):
                go(page,lang,night); im=pic2(page); pic('src_'+page+'_'+key(lang,night,'1.0'))
                n=nodes(); print('RES src',page,lang,[(t[:30],b) for t,b in n][:40])
                want=('Other stations','Andere Stationen','Andere Ladestationen','Other charging stations') if id==24 else ('100 kW+','Ab 100 kW')
                hit=[b for t,b in n if any(t.startswith(w) for w in want)]
                y=(hit[0][1]-24) if hit else 900
                y=max(0,min(y,im.height-500)); f=f"n_{id}_{'dunkel' if night else 'hell'}_{lang}.webp"
                (im.crop((22,972,1058,1430)) if id==24 else im.crop((100,1418,1052,1876))).save(f,'WEBP',quality=80); print('RES size',f,os.path.getsize(f))
                subprocess.run(['adb','push',f,'/data/data/app.plumen/files/'+f],capture_output=True)
    print('RES',sh('chmod','666','/data/data/app.plumen/files/n_22_hell_en.webp'),sh('sh','-c','"chmod 666 /data/data/app.plumen/files/n_*; restorecon -R /data/data/app.plumen/files; ls -lZ /data/data/app.plumen/files | tail -9"'))
if PART=='d':
    sh('setprop','debug.plumen.page','none')
    def part(t):
        for x,b in nodes():
            if x.startswith(t): tapb(b); return True
        print('RES !! not found',t,[x for x,_ in nodes()][:30])
    for night in(D,H):
        sh('setprop','debug.cam',''); sh('setprop','debug.way','0'); sh('setprop','debug.kind','0'); start('en',night); tap('Map',last=True); time.sleep(12); part('Show the map in 3D'); time.sleep(10)
        for name,cam in(('blick','53.5752_9.9800_16.3_55_20'),('nah','53.5762_9.9800_17.0_55_330')):
            sh('setprop','debug.cam',cam)
            for k in '0AB': sh('setprop','debug.kind',k); time.sleep(16 if k=='0' else 11); pic(f"karte_{name}_{'heute' if k=='0' else k}_{'dunkel' if night else 'hell'}")
        sh('setprop','debug.cam','53.5757_9.9790_16.5_55_285'); sh('setprop','debug.way','1')
        for k in '0A': sh('setprop','debug.kind',k); time.sleep(16); pic(f"karte_route_{'heute' if k=='0' else k}_{'dunkel' if night else 'hell'}")
for j in JOB:
    page,lang,night,scale=(j+('1.0',))[:4]
    if page[:3]=='upd':
        sh('wm','size','1080x2160' if scale!='1.0' else 'reset'); sh('wm','density','540' if scale!='1.0' else 'reset'); time.sleep(3)
    go(page,lang,night,scale)
    if page=='upd_note':
        sh('am','broadcast','-a','com.android.systemui.demo','-e','command','exit'); sh('cmd','statusbar','expand-notifications'); time.sleep(4)
        n=nodes(); print('RES note',n[:40]); im=pic2(page); h=[b for t,b in n if '9.9.9' in t]
        if h:
            y=h[0][1]; o=io.BytesIO(); im.crop((0,max(0,y-(230 if scale!='1.0' else 150)),im.width,y+(620 if scale!='1.0' else 260))).save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
            for i in range(0,len(s),4000): print(f'SHOT|p_{page}_{key(lang,night,scale)}|{i//4000}|{s[i:i+4000]}')
        sh('cmd','statusbar','collapse'); continue
    if page.startswith('tips'): time.sleep(5)
    pic(page+'_'+key(lang,night,scale)); show('RES '+page)
    if page=='upd_card' and scale!='1.0': sh('input','swipe','500','1500','500','700','600'); time.sleep(1.5)
    if page=='upd_card' and lang=='pt': sh('input','swipe','500','1500','500','1100','600'); time.sleep(1.5)
    if page in('inv_card','upd_card') or page=='inv_sheet' and scale!='1.0' or page=='tips_few':
        sh('input','swipe','500','1700','500','900','500'); time.sleep(2); pic(page+'_'+key(lang,night,scale)+'_unten')
if PART=='b':
    go('news_glass','en',D)
    r=subprocess.Popen(['adb','shell','screenrecord','--size','540x1200','--bit-rate','1200000','--time-limit','9','/sdcard/s.mp4']); time.sleep(1.5)
    for a,b in((1500,1100),(1500,900),(1000,1500),(900,1600)): sh('input','swipe','500',str(a),'500',str(b),'900'); time.sleep(.4)
    r.wait(); time.sleep(1); subprocess.run(['adb','pull','/sdcard/s.mp4','s.mp4']); s=base64.b64encode(open('s.mp4','rb').read()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|v_scroll|{i//4000}|{s[i:i+4000]}')
