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
if sys.argv[1]=='list': show(sys.argv[2])
else:
    for t in ['Map','Statistics','Trips','Vehicle']:
        if tap(t,last=True): time.sleep(3); show(t); swipe(); show(t+' down')
    for page in ['Car','Navigation and map','Reminders','Remote control','Account connection','Saved data','Prices','Units','App log','Help and about','Report a problem','About','Appearance','Updates','Backup','Widgets']:
        sh('am','force-stop','app.plumen'); sh('am','start','-W','-n','app.plumen/.MainActivity'); time.sleep(5)
        tap('Settings',last=True); time.sleep(1)
        if page=='Car': s=show('Settings'); swipe(); s=show('Settings down'); swipe(); show('Settings end'); continue
        for _ in range(4):
            n=nodes()
            if any(t==page for t,_ in n): tap(page,n); show(page); break
            swipe()
        else: print('-- (no row)',page)
