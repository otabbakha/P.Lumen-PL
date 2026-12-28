exec(open('smokehead.py').read())
def words(): return [t for t,_ in nodes()]
sh('setprop','debug.plumen.page','rb')
D={'de':'Strecke','en':'Distance'}
for l,n in (('de',True),('en',False)):
    start(l,n); time.sleep(10); k=l+('_dunkel' if n else '_hell'); pic('kacheln_'+k)
    b=[b for t,b in nodes() if t==D[l]]; y=b[0][1]+20 if b else 1000
    sh('input','swipe','500',str(y),'500',str(y+800),'700'); time.sleep(4); pic('kacheln_klein_'+k); print('RES',k,words()[:20])
print('RES done')
