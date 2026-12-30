exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for lang,night,sc,pg,nm in (('en',True,'1.0','alt1','1_normal'),('en',True,'1.0','alt2','2_ein_stopp'),('de',False,'1.0','alt2','2_ein_stopp'),('de',True,'1.5','alt1','1_normal')):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(3)
    show('RES '+nm+lang+sc); big(f"{nm}_{lang}_{'dunkel' if night else 'hell'}{'_150' if sc!='1.0' else ''}_pfeil")
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
