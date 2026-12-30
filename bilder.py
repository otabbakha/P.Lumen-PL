exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
for nm,pg,lang,night,sc in (('hinweis_en_dunkel','soc','en',True,'1.0'),('hinweis_de_hell','soc','de',False,'1.0'),('hinweis_de_dunkel_150','soc','de',True,'1.5'),('nach_x_de_dunkel','soczu','de',True,'1.0'),('hybrid_de_dunkel','sochybrid','de',True,'1.0')):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(4); show('RES '+nm); big(nm)
    if nm=='nach_x_de_dunkel':
        h=[b for x,b in nodes() if x=='Akku']; print('RES tap',h[:2]); h and tapb(h[0]); show('RES after tap'); print('RES reopened',bool(find('Kein Akkustand',nodes())))
    if sc!='1.0': sh('input','swipe','540','1700','540','1000','500'); time.sleep(2); big(nm+'_unten')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
