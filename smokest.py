exec(open('smokehead.py').read())
def tapt(*t):
    h=[b for x,b in nodes() if x in t]
    print('RES tap',t,h)
    if h: b=h[0]; sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2))
for night in(False,True):
    start('en',night); time.sleep(3)
    pic('glow_laden_'+('d' if night else 'h'))
    tapt('Wake up')
    for i in range(3): time.sleep(0.8); pic(f"glow_{'d' if night else 'h'}{i}")
