exec(open('smokehead.py').read())
def big(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    o=io.BytesIO(); im.save(o,'JPEG',quality=90,subsampling=0); s=base64.b64encode(o.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|p_{n}|{i//4000}|{s[i:i+4000]}')
def sh1(n): show('RES '+n); big(n)
V=(('de',True,'1.0'),('en',False,'1.0'),('fr',True,'1.5'))
def nm(a,l,ni,sc): return f"{a}_{l}_{'dunkel' if ni else 'hell'}"+('_150' if sc!='1.0' else '')
def scroll(): sh('input','swipe','540','1700','540','1000','500'); time.sleep(1.5)
def seite(pg,name,l,ni,sc):
    sh('setprop','debug.plumen.page','nah_'+pg); start(l,ni,sc); n=nm(name,l,ni,sc); time.sleep(1); sh1(n)
    if sc!='1.0' and pg=='undo': scroll(); sh1(n+'_2')
def note(pg,l,ni,sc):
    sh('pm','grant','app.plumen','android.permission.POST_NOTIFICATIONS'); sh('setprop','debug.plumen.page',pg); start(l,ni,sc); time.sleep(5); sh('cmd','statusbar','expand-notifications'); time.sleep(3); sh1(nm({'note':'1_mitteilung','note_after':'1_mitteilung_danach'}.get(pg,'3_keine_mitteilung'),l,ni,sc)); sh('cmd','statusbar','collapse'); sh('am','force-stop','app.plumen')
J=[]
for v in V:
    J+=[(note,('note',)+v),(note,('note_after',)+v)]+[(seite,x+v) for x in (('card','2_karte'),('undo','2_karte_danach'),('none','3_keine'),('auto','4_auto_nachgebaut'))]
J+=[(note,('note_none','de',True,'1.0')),(seite,('card','2_karte','de',False,'1.0')),(seite,('card','2_karte','en',True,'1.0')),(seite,('auto_none','4_auto_nachgebaut_keine','de',True,'1.0'))]
for f,a in J:
    try: f(*a)
    except Exception as e: print('!!',f.__name__,a,e)
print('RES crash',subprocess.run('adb logcat -d -b crash | grep "app.plumen" | head -5',shell=True,capture_output=True,text=True).stdout)
print('RES done')
