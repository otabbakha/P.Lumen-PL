exec(open('smokehead.py').read())
import os
def full(): return Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS')
def go(page,lang,night,scale='1.0'): sh('setprop','debug.plumen.page',page); start(lang,night,scale); time.sleep(3)
def key(lang,night,scale='1.0'): return f"{lang}_{'dunkel' if night else 'hell'}"+('' if scale=='1.0' else '_150')
for lang in('en','de'):
    for night in(True,False):
        go('st_sheet',lang,night); im=full(); n=nodes(); hit=[b for t,b in n if t in('ALTERNATIVES','ALTERNATIVEN')]
        print('RES src',lang,[(t[:30],b) for t,b in n][:24])
        y=hit[0][3]+30 if hit else 985
        f=f"news_24_{'dark' if night else 'light'}_{lang}.webp"; im.crop((28,y+6,1052,y+684)).resize((900,596),Image.LANCZOS).save(f,'WEBP',quality=82,method=6)
        s=base64.b64encode(open(f,'rb').read()).decode(); print('RES size',f,os.path.getsize(f))
        for i in range(0,len(s),4000): print(f'SHOT|w_{f[:-5]}|{i//4000}|{s[i:i+4000]}')
        subprocess.run(['adb','push',f,'/data/data/app.plumen/files/'+f],capture_output=True)
print('RES',sh('sh','-c','"chmod 666 /data/data/app.plumen/files/news_*; restorecon -R /data/data/app.plumen/files; ls -lZ /data/data/app.plumen/files | tail -6"'))
for page,lang,night,scale in(('news','en',False,'1.0'),('news','de',True,'1.0'),('news','en',True,'1.5'),('news_old','de',True,'1.0'),('sheet','en',True,'1.0'),('sheet','en',False,'1.0')):
    go(page,lang,night,scale); pic(page+'_'+key(lang,night,scale)); show('RES '+page)
    sh('input','swipe','500','1500','500','1330','700'); time.sleep(1.5); pic(page+'_halb_'+key(lang,night,scale))
print('RES crashes',sh('sh','-c','"logcat -d | grep -c FATAL"'))
