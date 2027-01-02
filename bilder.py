exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def go(nm,pg,lang,night,sc):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(2); show('RES '+nm); big(nm)
R={'de':'Laden','en':'Charging','fr':'Recharge','pt':'Carregamento'}
def sheet(nm,lang):
    for k in range(4):
        h=[b for x,b in nodes() if x.startswith(R[lang]) and b[1]>900 and b[3]<2200]
        if h: break
        swipe()
    print('RES h',h); h and tapb(h[-1]); big(nm); show('RES '+nm)
go('laden_nacht_de','ladenachtlim80','de',True,'1.0'); sheet('laden_nacht_de_blatt','de')
go('laden_nacht_fr_150','ladenachtlim80','fr',True,'1.5'); sheet('laden_nacht_fr_150_blatt','fr')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
