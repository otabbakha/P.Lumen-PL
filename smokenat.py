import subprocess,sys,time
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
import base64,io
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB').resize((720,1600)); o=io.BytesIO(); im.save(o,'JPEG',quality=85); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'\nSHOT|m_{n}|{i//4000}|{s[i:i+4000]}')
def part(t):
    for x,b in nodes():
        if x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); return True
def tab(t): return tap(t,last=True)
sh('cmd','uimode','night','yes'); time.sleep(3)
part('Just look around'); time.sleep(8); tab('Map'); time.sleep(12)
part('Close') if False else None
V={'z12':'49.4800_8.4700_12_0_0','z15':'49.4835_8.4940_14.6_0_0'}
def run(v,cam):
    sh('setprop','debug.cam',cam); time.sleep(10)
    for mode in ('yes','no'):
        sh('cmd','uimode','night',mode); time.sleep(4)
        for n in ('0','1'):
            sh('setprop','debug.nature',n); time.sleep(11); pic(f"{v}_{'dark' if mode=='yes' else 'light'}_{'new' if n=='1' else 'old'}")
for v,cam in V.items(): run(v,cam)
part('Show the map in 3D'); time.sleep(8)
run('3d','49.4835_8.4925_15.2_58_20')
