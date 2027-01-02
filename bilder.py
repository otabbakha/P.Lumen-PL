MODE='neu'
exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def sh1(n): show('RES '+n); big(n)
def tab(t):
    b=[b for x,b in nodes() if x==t]
    if b: tapb(max(b,key=lambda b:b[1]))
    else: print('!! tab',t)
T={'de':'Fahrten','en':'Trips','fr':'Trajets'}
def liste(l,ni,sc):
    start(l,ni,sc); tab(T[l]); time.sleep(25); swipe(); time.sleep(8); sh1(f'markt_liste_{l}_{sc}'.replace('.','_')); swipe(); time.sleep(6); sh1(f'markt_liste2_{l}_{sc}'.replace('.','_'))
for l,ni,sc in (('de',True,'1.0'),('en',False,'1.0'),('de',True,'1.5'),('fr',False,'1.5')): liste(l,ni,sc)
start('de',True,'1.0'); tab('Fahrten'); time.sleep(5); swipe(); time.sleep(4)
b=[b for x,b in nodes() if 'Aldi' in x]
if b: tapb(b[0]); time.sleep(8); sh1('markt_blatt1'); swipe(); time.sleep(2); sh1('markt_blatt2')
else: print('!! kein Markt')
print('RES done')
