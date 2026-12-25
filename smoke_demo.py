import subprocess,sys,time
sys.argv=['x','open','start']; exec(open('smoke.py').read())
from PIL import Image
import base64,io
k=0
def pic(n):
    d=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    im=Image.open(io.BytesIO(d)).convert('RGB').resize((432,960)); o=io.BytesIO(); im.save(o,'PNG'); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|d_{n}|{i//4000}|{s[i:i+4000]}')
def part(t):
    for x,b in nodes():
        if x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3); return True
    print('!! not found',t); return False
def tab(t): return tap(t,last=True)
def start(): sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8)
part('Just look around'); time.sleep(4); show('after demo'); pic('home')
for c in ['Climate','Charge','Wake up','Lock','Horn','Lights']:
    ok=part('Lock' if c=='Lock' else c); n=show('cmd '+c)
    for y in ('Unlock','Send','Yes','OK','Sound','Flash'):
        if any(t==y for t,_ in n) and not any(t=='Climate' for t,_ in n): tap(y,n); show('  answered '+y); break
    time.sleep(10); show('  later'); 
    if not any(t=='Settings' for t,_ in nodes()): sh('input','keyevent','4'); time.sleep(2)
pic('commands'); swipe(); show('vehicle lower'); pic('lower')
for t in ['Map','Statistics','Trips','Settings','Vehicle']:
    tab(t); time.sleep(4); show('tab '+t); pic('tab_'+t); swipe(); show('  scrolled '+t)
sh('am','force-stop','app.plumen'); start(); show('reopened'); pic('reopened')
tab('Settings'); sh('input','swipe','500','600','500','1700','300'); time.sleep(2); part('End demo'); time.sleep(5); show('ended'); pic('ended')
tab('Vehicle'); show('vehicle after'); pic('after')
sh('am','force-stop','app.plumen'); start(); show('reopened without demo'); pic('reopened_end')
