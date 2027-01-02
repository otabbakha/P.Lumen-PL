import json,time,urllib.request,urllib.parse,math,gzip,collections
UA={'User-Agent':'P.Lumen-test/1.0'}
def raw(u,d=None):
    for k in range(6):
        try:
            b=urllib.request.urlopen(urllib.request.Request(u,data=d,headers=UA),timeout=60).read()
            return gzip.decompress(b) if b[:2]==b'\x1f\x8b' else b
        except Exception as e: print('ERR',e); time.sleep(15)
import sys
BB,LAT=sys.argv[1],float(sys.argv[2])
q=f'''[out:json][timeout:90];nwr["shop"="supermarket"]["name"]({BB})->.s;.s out geom;way(around.s:60)["amenity"="parking"]["parking"!="street_side"]["parking"!="multi-storey"]["parking"!="underground"];out geom 45;way(around.s:70)["highway"~"^(residential|tertiary|secondary|living_street|unclassified)$"];out geom 60;'''
els=json.loads(raw('https://overpass-api.de/api/interpreter',urllib.parse.urlencode({'data':q}).encode()))['elements']
MX=111320*math.cos(math.radians(LAT)); MY=111320
def xy(la,lo): return (lo*MX,la*MY)
def seg(p,a,b):
    dx,dy=b[0]-a[0],b[1]-a[1]; L=dx*dx+dy*dy; t=0 if L==0 else max(0,min(1,((p[0]-a[0])*dx+(p[1]-a[1])*dy)/L)); return math.hypot(p[0]-a[0]-t*dx,p[1]-a[1]-t*dy)
def dist(p,l): return min((seg(p,a,b) for a,b in zip(l,l[1:])),default=math.hypot(p[0]-l[0][0],p[1]-l[0][1]))
shops=[];parks=[];roads=[]
for e in els:
    t=e.get('tags',{})
    if e['type']=='relation': g=[xy(n['lat'],n['lon']) for m in e['members'] if 'geometry' in m for n in m['geometry']]
    else: g=[xy(n['lat'],n['lon']) for n in e['geometry']] if 'geometry' in e else [xy(e['lat'],e['lon'])]
    if t.get('shop')=='supermarket': shops.append((t['name'],g))
    elif t.get('amenity')=='parking': parks.append(g)
    elif 'highway' in t: roads.append(g)
print('shops',len(shops),'parks',len(parks),'roads',len(roads))
# --- tiles
def var(b,i):
    r=s=0
    while True:
        c=b[i]; i+=1; r|=(c&127)<<s; s+=7
        if c<128: return r,i
def fields(b):
    i=0
    while i<len(b):
        k,i=var(b,i); w=k&7
        if w==0: v,i=var(b,i)
        elif w==2: n,i=var(b,i); v=b[i:i+n]; i+=n
        elif w==5: v=b[i:i+4]; i+=4
        else: v=b[i:i+8]; i+=8
        yield k>>3,v
def pk(b):
    o=[];i=0
    while i<len(b): v,i=var(b,i); o.append(v)
    return o
zz=lambda n:(n>>1)^-(n&1)
def geom(c):
    i=0;x=y=0;L=[];cur=None
    while i<len(c):
        k,n=c[i]&7,c[i]>>3; i+=1
        for _ in range(n):
            if k==7: continue
            x+=zz(c[i]); y+=zz(c[i+1]); i+=2
            if k==1: cur=[]; L.append(cur)
            cur.append((x,y))
    return L
base=json.loads(raw('https://tiles.openfreemap.org/planet'))['tiles'][0]; print(base)
cache={}; sizes=[]
def tile(X,Y):
    if (X,Y) in cache: return cache[X,Y]
    b=raw(base.replace('{z}','14').replace('{x}',str(X)).replace('{y}',str(Y))); sizes.append(len(b)); pois=[];lines=[]
    for f,v in fields(b):
        if f!=3: continue
        name=None;keys=[];vals=[];feats=[];ext=4096
        for g,w in fields(v):
            if g==1: name=w.decode()
            elif g==2: feats.append(w)
            elif g==3: keys.append(w.decode())
            elif g==4:
                for h,u in fields(w): vals.append(u.decode() if h==1 else u)
            elif g==5: ext=w
        if name not in('poi','transportation'): continue
        for w in feats:
            a=dict(); 
            d=dict(fields(w)); tg=pk(d.get(2,b'')); a={keys[tg[i]]:vals[tg[i+1]] for i in range(0,len(tg),2)}
            def ll(p):
                n=2**14; lo=(X+p[0]/ext)/n*360-180; la=math.degrees(math.atan(math.sinh(math.pi*(1-2*(Y+p[1]/ext)/n)))); return xy(la,lo)
            for l in geom(pk(d[4])):
                l=[ll(p) for p in l]
                (pois if name=='poi' else lines).append((a,l,d.get(1)))
    cache[X,Y]=(pois,lines); return cache[X,Y]
def near(p):
    lo,la=p[0]/MX,p[1]/MY; n=2**14; fx=(lo+180)/360*n; fy=(1-math.asinh(math.tan(math.radians(la)))/math.pi)/2*n
    pois=[];lines=[]; w=90/(MX*360/n)
    for X in {int(fx-w),int(fx+w)}:
        for Y in {int(fy-w),int(fy+w)}: a,b=tile(X,Y); pois+=a; lines+=b
    return pois,lines
GOOD={'supermarket','department_store','museum','zoo','mall','doityourself','garden_centre','furniture'}
NAMED=set()
def pick(p,aisle=15,far=80,ratio=1.5):
    pois,lines=near(p)
    a=min((dist(p,l) for t,l,_ in lines if t.get('service')=='parking_aisle'),default=1e9)
    r=min((dist(p,l) for t,l,_ in lines if t.get('class') in('motorway','trunk','primary','secondary','tertiary','minor','busway') ),default=1e9)
    c=sorted({t['name']:math.hypot(p[0]-l[0][0],p[1]-l[0][1]) for t,l,_ in sorted(pois,key=lambda q:-math.hypot(p[0]-q[1][0][0],p[1]-q[1][0][1])) if t.get('subclass') in GOOD and t.get('name')}.items(),key=lambda q:q[1])
    NAMED.update(t['name'] for t,l,_ in pois if t.get('subclass') in('supermarket','museum','zoo','castle') and t.get('name'))
    why=None
    if a>aisle: why=f'aisle {a:.0f}'
    elif a>=r: why=f'road {r:.0f} nearer than aisle {a:.0f}'
    elif not c or c[0][1]>far: why='no shop' if not c else f'shop {c[0][1]:.0f}'
    elif c[0][0] not in NAMED: why='other kind'
    elif r<12: why=f'road {r:.0f}'
    elif len(c)>1 and c[1][1]<ratio*c[0][1]: why=f'two: {c[0]} {c[1]}'
    return (None if why else c[0][0]),why,a,r,c[:2]
def truth(p):
    d=sorted((dist(p,g),n) for n,g in shops); return d[:3]
def cen(g): return (sum(x for x,_ in g[:-1])/max(1,len(g)-1),sum(y for _,y in g[:-1])/max(1,len(g)-1))
hits=[]
def res0(g,kind,ok,q): return g is not None and g in ok and kind=='lot' and len(hits)<3
def run(kind,pts,show=True):
    for A,F,Q in((15,80,1.5),):
        c=collections.Counter()
        for p in pts:
            for dx,dy in((0,0),(10,0),(-10,0),(0,10),(0,-10)):
                q=(p[0]+dx,p[1]+dy); g,why,a,r,cs=pick(q,A,F,Q); t=truth(q)
                ok={n for d,n in t if d<=t[0][0]+12}
                m=(0,0)==(dx,dy); 
                if res0(g,kind,ok,q): hits.append((g,q[1]/MY,q[0]/MX))
                res='none' if g is None else 'right' if kind=='lot' and g in ok else 'wrong'
                c[res+('' if m else '~')]+=1
                if A==15 and Q==1.5 and m or res=='wrong': print(f'  {kind} {A}/{F}/{Q} {res} got={g} why={why} aisle={a:.0f} road={r:.0f} cand={[(n,round(d)) for n,d in cs]} true={[(round(d),n) for d,n in t[:2]]}')
        print('==',kind,A,F,Q,dict(c))
lots=[cen(g) for g in parks if truth(cen(g))[0][0]<60]
print('lots',len(lots)); run('lot',lots)
kerb=[]
for g in roads:
    m=g[len(g)//2]
    if truth(m)[0][0]<80: kerb.append(m)
print('kerb',len(kerb)); run('kerb',kerb[:40])
print('tiles',len(sizes),'max',max(sizes),'mean',sum(sizes)//len(sizes))
print('services',collections.Counter(t.get('service') for v in cache.values() for t,_,_ in v[1]).most_common(8))

print('HITS',hits)
