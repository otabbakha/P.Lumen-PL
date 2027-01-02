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
shot('hoehe_strich_fr_150','altnull','fr',True,'1.5',True)
go('ladungen_fr_150','lad','fr',False,'1.5'); go('ladungen_de_150','lad','de',True,'1.5'); go('ladungen_en','lad','en',True,'1.0')
go('stopps_fr_150','hier_liststarlong','fr',True,'1.5'); go('stopps_de','hier_listone','de',False,'1.0')
print('RES crash',subprocess.run('adb logcat -d -b crash',shell=True,capture_output=True,text=True).stdout[-1200:]); print('RES done')
