exec(open('smokehead.py').read())
def words(): return [t for t,_ in nodes()]
D={'de':'Strecke','en':'Distance','fr':'Distance','pt':'Distância'}
for l,n,z in (('de',True,'1.0'),('en',False,'1.0'),('fr',True,'1.0'),('pt',False,'1.0'),('de',True,'1.5'),('fr',True,'1.5')):
    k=l+('_dunkel' if n else '_hell')+('' if z=='1.0' else '_150')
    sh('setprop','debug.plumen.page','rb'); start(l,n,z); time.sleep(10); pic('route_'+k)
    b=[b for t,b in nodes() if t==D[l]]; y=b[0][1]+20 if b else 1000
    sh('input','swipe','500',str(y),'500',str(y+800),'700'); time.sleep(4); pic('route_klein_'+k); print('RES',k,words()[:20])
    sh('setprop','debug.plumen.page','laden'); start(l,n,z); time.sleep(3); pic('ladungen_'+k); print('RES',k,words()[:20])
print('RES done')
