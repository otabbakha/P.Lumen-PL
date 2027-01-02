exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=92,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def go(nm,pg,lang,night,sc):
    sh('setprop','debug.plumen.page',pg); start(lang,night,sc); time.sleep(2); show('RES '+nm); big(nm)

def op():
    for _ in range(4):
        h=[b for x,b in nodes() if x in('Altitude','Höhe') and b[1]<2150]
        if h: return h[0]
        swipe()
def shot(nm,pg,lang,night,sc,tapit=False):
    go(nm,pg,lang,night,sc); h=op()
    if tapit and h: tapb(h); time.sleep(1); swipe()
    big(nm)
shot('hoehe_1_en','alt1','en',True,'1.0'); shot('hoehe_1_de_150','alt1','de',True,'1.5')
shot('hoehe_2_de','alt2','de',False,'1.0'); shot('hoehe_2_de_150','alt2','de',True,'1.5')
shot('hoehe_5_zu_en','alt5','en',True,'1.0'); shot('hoehe_5_auf_de','alt5','de',False,'1.0',True)
shot('hoehe_strich_fr_150','altnull','fr',True,'1.5',True); shot('hoehe_strich_pt','altnull','pt',False,'1.0',True)
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
