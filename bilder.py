exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for nm,pg,lang,night,sc in (('1_lang_en_dunkel','zeitlang','en',True,'1.0'),('1_lang_de_hell','zeitlang','de',False,'1.0'),('1_lang_de_dunkel_150','zeitlang','de',True,'1.5'),('2_ohne_stopp_en_dunkel','zeitkurz','en',True,'1.0'),('2_ohne_stopp_de_hell','zeitkurz','de',False,'1.0'),('3_nur_parkstopp_de_dunkel','zeitpark','de',True,'1.0'),('4_ohne_verbrauch_en_dunkel','zeitohne','en',True,'1.0')):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(3); show('RES '+nm); big(nm)
    for k in range(3 if sc!='1.0' else 1 if 'lang' in nm else 0): sh('input','swipe','540','1900','540','1000','600'); time.sleep(2); big(nm+'_unten%d'%(k+1))
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
