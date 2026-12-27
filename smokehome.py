import subprocess,sys,time
sys.argv=['x','open','start']; exec(open('smoke.py').read())
import base64
def demo(*a): sh('am','broadcast','-a','com.android.systemui.demo','-e',*a)
def pic(n):
    s=base64.b64encode(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout).decode()
    for i in range(0,len(s),4000): print(f'SHOT|{n}|{i//4000}|{s[i:i+4000]}')
sh('cmd','uimode','night','yes'); sh('settings','put','global','sysui_demo_allowed','1')
demo('command','enter'); demo('command','clock','-e','hhmm','1000'); demo('command','battery','-e','level','100','-e','plugged','false'); demo('command','notifications','-e','visible','false'); demo('command','network','-e','wifi','show','-e','level','4','-e','fully','true'); demo('command','network','-e','mobile','hide')
time.sleep(3)
for x,b in nodes():
    if x.startswith('Just look around'): sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); break
time.sleep(12); n=show('home'); pic('home_a'); swipe(); time.sleep(2); pic('home_b')
