exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for lang,night,sc,pg,nm in (('en',True,'1.0','alt5','3_zwei_stopps_zu'),('en',True,'1.0','alt5open','3_zwei_stopps_offen'),('de',False,'1.0','alt5open','3_zwei_stopps_offen')):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(3)
    if sc!='1.0':
        for _ in range(3): sh('input','swipe','540','1700','540','800','500'); time.sleep(1)
    show('RES '+nm+lang+sc); big(f"{nm}_{lang}_{'dunkel' if night else 'hell'}{'_150' if sc!='1.0' else ''}_pfeil")
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
