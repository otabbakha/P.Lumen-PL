import subprocess,sys,re,time,html
def sh(*a): return subprocess.run(['adb','shell',*a],capture_output=True,text=True).stdout
def nodes():
    for _ in range(3):
        sh('uiautomator','dump','/sdcard/d.xml'); x=sh('cat','/sdcard/d.xml')
        r=[(html.unescape(t or c),[int(v) for v in b]) for t,c,*b in re.findall(r'<node[^>]*? text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x)]
        r=[n for n in r if n[0]]
        if r: return r
        time.sleep(2)
    return []
def show(name):
    n=nodes(); f=sh('dumpsys','window'); m=re.search(r'mCurrentFocus=.*',f)
    print('--',name,'|',m[0] if m else '','|',' / '.join(t.replace('\n',' ')[:40] for t,_ in n)[:900]); return n
def tap(name,ns=None,last=False):
    hit=[b for t,b in (ns or nodes()) if t==name]
    if not hit: print('!! not found',name); return False
    b=hit[-1 if last else 0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(3); return True
def swipe(): sh('input','swipe','500','1700','500','600','300'); time.sleep(1.5)
n=show('before')
if not any(t.startswith('I agree') for t,_ in n): time.sleep(5); n=show('again')
b=[b for t,b in n if t.startswith('I agree')][0]; sh('input','tap','1000',str((b[1]+b[3])//2)); time.sleep(2); show('after')
