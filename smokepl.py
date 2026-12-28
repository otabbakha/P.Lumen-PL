import base64,io,sys
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); o=io.BytesIO(); im.save(o,'JPEG',quality=85); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def part(t,low=False):
    h=[b for x,b in nodes() if t in x]
    if not h: print('RES !! not found',t,[x for x,_ in nodes()][:50]); return False
    b=h[-1 if low else 0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(4); return True
def res(k): print('RES',k,'|',' / '.join(x.replace('\n',' ')[:45] for x,_ in nodes())[:900])
part('Just look around'); time.sleep(8)
def pin():
    tap('Map',last=True); time.sleep(8); sh('input','swipe','400','700','400','700','1200'); time.sleep(5); res('drop')
pin(); pic('1drop'); part('lan route') or part('Route'); time.sleep(2); res('sheet'); pic('2sheet')
b=[b for x,b in nodes() if x=='15 %']; print('RES slider',b)
c=[b for x,b in nodes() if 'at least' in x]
if c: y=c[0][3]+70; sh('input','tap','640',str(y)); time.sleep(1); res('after tap')
pic('3slider')
sh('input','keyevent','4'); time.sleep(3); res('back'); pic('4back')
pin(); part('lan route') or part('Route'); 
c=[b for x,b in nodes() if 'at least' in x]
if c: y=c[0][3]+70; sh('input','tap','640',str(y)); time.sleep(1); res('after tap 2')
n=[b for x,b in nodes() if x=='Plan route']
if n: b=n[-1]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(4); res('plan'); pic('5plan')
part('Without') or part('No') ; time.sleep(25); res('planned'); pic('6planned')
sh('am','force-stop','app.plumen'); sh('settings','put','system','font_scale','1.5'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8)
tap('Map',last=True); time.sleep(3); sh('input','keyevent','4'); time.sleep(2); pin(); part('lan route') or part('Route'); res('again'); pic('7again'); sh('input','swipe','500','1900','500','700','400'); time.sleep(2); pic('8unten'); res('unten')
