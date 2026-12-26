import subprocess,sys,time
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
import base64,io
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB'); o=io.BytesIO(); im.save(o,'JPEG',quality=90); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'\nSHOT|m_{n}|{i//4000}|{s[i:i+4000]}')
def part(t):
    for x,b in nodes():
        if x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); return True
    print('!! not found',t); return False
def tab(t): return tap(t,last=True)
sh('cmd','uimode','night','yes'); time.sleep(3)
part('Just look around'); time.sleep(8); tab('Map'); time.sleep(12)
part('Show the map in 3D'); time.sleep(15); pic('rel_car')
V={'west':'49.4853_8.4600_15.1_58_250','sw':'49.4845_8.4610_15.1_58_205','north':'49.4900_8.4700_15.1_58_20','close':'49.4862_8.4630_15.6_58_235'}
for k,c in V.items(): sh('setprop','debug.cam',c); time.sleep(15); pic('rel_'+k)
