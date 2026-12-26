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
    print('!! not found',t); return False
def tab(t): return tap(t,last=True)
def mem(n): print('MEM',n,[l for l in subprocess.run(['adb','shell','dumpsys','meminfo','app.plumen'],capture_output=True,text=True).stdout.splitlines() if 'TOTAL PSS' in l or 'TOTAL:' in l][:1])
sh('cmd','uimode','night','yes'); time.sleep(3)
part('Just look around'); time.sleep(8); tab('Map'); time.sleep(12); show('map'); pic('2d_dark'); mem('2d')
part('Show the map in 3D'); time.sleep(.45); pic('glide'); time.sleep(14); show('3d'); pic('3d_dark'); mem('3d')
part('Turn the map back to north'); time.sleep(6); show('north'); pic('north_dark')
sh('input','swipe','540','1200','300','900','600'); time.sleep(6); pic('moved')
part('Go to my car'); time.sleep(6); pic('car_again')
for k in range(12): part('Show the map'); time.sleep(1.5)
mem('after switching'); show('switched')
sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8); tab('Map'); time.sleep(12); show('reopened'); pic('reopened')
sh('cmd','uimode','night','no'); time.sleep(12); pic('3d_light')
part('Show the map from above'); time.sleep(6); pic('2d_light')
sh('input','swipe','760','900','760','900','1200'); time.sleep(4); show('pin'); pic('pin')
part('Route here'); time.sleep(4); part('Not now'); time.sleep(20); show('route'); pic('route_2d')
part('Show the map in 3D'); time.sleep(14); pic('route_3d'); show('route3d')
sh('cmd','uimode','night','yes'); time.sleep(12); pic('route_3d_dark')
part('Show the map from above'); time.sleep(6); pic('route_back')
