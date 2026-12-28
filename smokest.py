exec(open('smokehead.py').read())
import os
def pic2(n):  # full-size for crops
    return Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS')
def go(page,lang,night,scale='1.0'): sh('setprop','debug.plumen.page',page); start(lang,night,scale); time.sleep(3)
def key(lang,night,scale): return f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
D,H=True,False
JOB={'a':[('inv_aa','en',D),('inv_aa','en',H),('inv_aa','en',D,'1.5'),('inv_aa','de',D),('inv_card','en',D),('inv_card','en',H),('inv_card','de',D),('inv_help','en',D),('inv_sheet','en',D),('inv_sheet','de',D),('inv_sheet','en',H,'1.5')],
 'c':[('upd_card','en',D),('upd_card','en',H),('upd_card','de',D),('upd_note','en',D),('upd_note','en',H),('upd_note','de',D),('upd_card','pt',D,'1.5'),('upd_card','fr',H,'1.5'),('upd_note','pt',D,'1.5')],
 'b':[('news_glass','en',D),('news_glass_half','en',D),('news_glass','en',H),('news_glass_half','en',H),('news_glass_half','de',D),('news_glass_half','en',D,'1.5'),('news_glass_noblur_half','en',D)]}[PART]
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
for j in JOB:
    page,lang,night,scale=(j+('1.0',))[:4]
    if page[:3]=='upd':
        sh('wm','size','1080x2160' if scale!='1.0' else 'reset'); sh('wm','density','540' if scale!='1.0' else 'reset'); time.sleep(3)
    go(page,lang,night,scale)
    if page=='upd_note':
        sh('am','broadcast','-a','com.android.systemui.demo','-e','command','exit'); sh('cmd','statusbar','expand-notifications'); time.sleep(4)
        n=nodes(); print('RES note',n[:40]); im=pic2(page); h=[b for t,b in n if '9.9.9' in t]
        if h:
            y=h[0][1]; o=io.BytesIO(); im.crop((0,max(0,y-150),im.width,y+260)).save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
            for i in range(0,len(s),4000): print(f'SHOT|p_{page}_{key(lang,night,scale)}|{i//4000}|{s[i:i+4000]}')
        sh('cmd','statusbar','collapse'); continue
    if page.startswith('tips'): time.sleep(5)
    pic(page+'_'+key(lang,night,scale)); show('RES '+page)
    if page in('inv_card','upd_card') or page=='inv_sheet' and scale!='1.0' or page=='tips_few':
        sh('input','swipe','500','1700','500','900','500'); time.sleep(2); pic(page+'_'+key(lang,night,scale)+'_unten')
if PART=='b':
    go('news_glass','en',D)
    r=subprocess.Popen(['adb','shell','screenrecord','--size','540x1200','--bit-rate','1200000','--time-limit','9','/sdcard/s.mp4']); time.sleep(1.5)
    for a,b in((1500,1100),(1500,900),(1000,1500),(900,1600)): sh('input','swipe','500',str(a),'500',str(b),'900'); time.sleep(.4)
    r.wait(); time.sleep(1); subprocess.run(['adb','pull','/sdcard/s.mp4','s.mp4']); s=base64.b64encode(open('s.mp4','rb').read()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|v_scroll|{i//4000}|{s[i:i+4000]}')
