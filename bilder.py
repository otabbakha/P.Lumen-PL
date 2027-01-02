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
go('proof_en','proof','en',True,'1.0'); go('proof_de','proof','de',False,'1.0'); go('proof_fr_150','proof','fr',True,'1.5'); go('proof_pt_150','proof','pt',False,'1.5')
go('laden_80_de','ladecare','de',True,'1.0'); sheet('laden_80_de_blatt','de')
go('laden_ungefaehr_en','ladelim80','en',True,'1.0'); sheet('laden_ungefaehr_en_blatt','en')
go('laden_limit100_de','ladevolllim100','de',False,'1.0'); sheet('laden_limit100_de_blatt','de')
go('laden_nacht_de','ladenachtlim80','de',True,'1.0'); sheet('laden_nacht_de_blatt','de')
go('laden_nacht_fr_150','ladenachtlim80','fr',True,'1.5'); sheet('laden_nacht_fr_150_blatt','fr')
go('laden_ohnezeit_en','ladenull','en',True,'1.0')
go('kein_en','soc','en',True,'1.0'); go('kein_de','soc','de',False,'1.0')
go('kein_fr_150','soclang','fr',True,'1.5'); swipe(); big('kein_fr_150_unten')
go('kein_pt_150','soclang','pt',False,'1.5'); swipe(); big('kein_pt_150_unten')
go('kein_hybrid_fr','sochybridlang','fr',True,'1.0')
go('kein_hybrid_de','sochybrid','de',True,'1.0')
h=find('Schließen',nodes()); print('RES x',h); h and tapb(h[0]); big('kein_hybrid_de_zu'); show('RES zu')
h=[b for x,b in nodes() if x in('–','Warum fehlt der Akkustand?')]; print('RES wieder',h); h and tapb(h[0]); big('kein_hybrid_de_wieder'); show('RES wieder')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
