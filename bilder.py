exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def go(nm,pg,lang,night,sc):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(2); show('RES '+nm); big(nm)
go('normal_en_dunkel','klima','en',True,'1.0'); go('normal_de_hell','klima','de',False,'1.0')
go('kabel_en_dunkel','klimacable','en',True,'1.0'); go('kabel_de_hell','klimacable','de',False,'1.0')
go('nur_zeit_de_dunkel','klimatime','de',True,'1.0'); go('normal_de_dunkel_150','klima','de',True,'1.5'); go('kabel_de_dunkel_150','klimacable','de',True,'1.5')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
