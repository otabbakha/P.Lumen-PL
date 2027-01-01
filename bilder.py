exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for nm,pg,lang,night,sc in (('1_waze_en_dunkel','sheet','en',True,'1.0'),('1_waze_de_hell','sheet','de',False,'1.0'),('5_ladeziel_erreicht_en_dunkel','hist','en',True,'1.0'),('6_verlauf_offen_en_dunkel','histopen','en',True,'1.0'),('6_verlauf_offen_de_hell','histopen','de',False,'1.0'),('6_verlauf_offen_de_dunkel_150','histopenlong','de',True,'1.5'),('2_waze_de_dunkel_150','sheetlong','de',True,'1.5'),('3_letzter_stopp_de_dunkel','last','de',True,'1.0'),('4_stoppliste_de_dunkel','list','de',True,'1.0'),('4_stoppliste_verlauf_de_dunkel','listhist','de',True,'1.0'),('4_stoppliste_verlauf_de_dunkel_150','listhistlong','de',True,'1.5')):
    sh('setprop','debug.plumen.page','hier_'+pg); start(lang,night,sc); time.sleep(3); show('RES '+nm); big(nm)
    if 'liste' in nm: sh('input','swipe','540','1900','540','900','500'); time.sleep(2); big(nm+'_unten')
print('RES log',subprocess.run('adb logcat -d -s TMPHIER | tail -3',shell=True,capture_output=True,text=True).stdout)
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
