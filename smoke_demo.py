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
        if x==t or t.startswith('Just') and x.startswith(t): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3); return True
    print('!! not found',t); return False
def tab(t): return tap(t,last=True)
def start(): sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(8)
part('Just look around'); time.sleep(4)
def button(name):
    # The round button carries its name twice, icon and words, right below each other; the state above and the row below only once.
    hit=[b for t,b in nodes() if t==name]
    for i in range(len(hit)-1):
        if abs((hit[i][0]+hit[i][2])-(hit[i+1][0]+hit[i+1][2]))<60 and hit[i+1][1]-hit[i][1]<260:
            b=hit[i]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); return True
    print('!! no button',name,hit); return False
for a,b in [('Charge','Charging'),('Charging','Charge'),('Locked','Unlocked'),('Charge','Charging'),('Charging','Charge'),('Unlocked','Locked')]:
    ok=button(a); time.sleep(6); n=[t for t,_ in nodes()]; print('-- tapped',a,ok,'| expect',b,'|',n.count(b)>=2,'| lock:',[t for t in n if t in('Locked','Unlocked')][:1],'|',n[1])
pic('end2')
