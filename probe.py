import json,gzip,urllib.request,time,collections,math,sys
UA={'User-Agent':'P.Lumen/0.3.10 (Android app)'}
def get(u,t=120):
    s=time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(u,headers=UA),timeout=t) as r: b=r.read(); return r.status,b,time.time()-s
    except urllib.error.HTTPError as e: return e.code,e.read(),time.time()-s
    except Exception as e: return 0,str(e).encode(),time.time()-s
for l in open('probe_urls.txt'):
    p=l.strip(); c,b,t=get('https://routing.openstreetmap.de/routed-car/route/v1/driving/'+p+'?overview=false&steps=false&continue_straight=false')
    print('OSRM places',p.count(';')+1,'url',len(p),'->',c,'%.2fs'%t,len(b),b[:60]); time.sleep(3)
c,b,t=get('https://opendata.ndw.nu/'); print('index',c,len(b))
import re
for m in re.findall(r'[^\n]*charging[^\n]*',b.decode('utf8','replace'))[:20]: print('  ',m[:300])
c,b,t=get('https://opendata.ndw.nu/charging_point_locations.geojson.gz'); print('geojson',c,len(b),'%.1fs'%t)
g=json.loads(gzip.decompress(b)); print({k:(v if not isinstance(v,(list,dict)) else type(v).__name__) for k,v in g.items()}); F=g['features']; print('features',len(F))
ams=[f for f in F if f['geometry'] and abs(f['geometry']['coordinates'][0]-4.89)<.02 and abs(f['geometry']['coordinates'][1]-52.37)<.01]
for f in ams[:2]: print(json.dumps(f)[:1500])
keys=collections.Counter(k for f in F for k in f['properties']); print(keys)
c,b,t=get('https://opendata.ndw.nu/charging_point_locations_ocpi.json.gz'); print('ocpi',c,len(b),'%.1fs'%t)
O=json.loads(gzip.decompress(b)); print(type(O).__name__, list(O)[:5] if isinstance(O,dict) else len(O))
L=O if isinstance(O,list) else next(v for v in O.values() if isinstance(v,list))
print('locations',len(L)); print(collections.Counter(k for x in L for k in x))
def co(x): return float(x['coordinates']['latitude']),float(x['coordinates']['longitude'])
s=[x for x in L if abs(co(x)[0]-52.37)<.01 and abs(co(x)[1]-4.89)<.02]
print(json.dumps(s[0])[:2500])
def kw(k):
    p=k.get('max_electric_power') or 0
    if not p: p=(k.get('max_voltage') or k.get('voltage') or 0)*(k.get('max_amperage') or k.get('amperage') or 0)*(3 if k.get('power_type')=='AC_3_PHASE' else 1)
    return p/1000
n=collections.Counter(); std=collections.Counter(); st=collections.Counter(); ops=collections.Counter(); cc=collections.Counter()
fast=[];alk=[0,0]
for x in L:
    E=x.get('evses') or []; cc[x.get('country')]+=1; n['evses']+=len(E); pub=x.get('publish'); st['publish %s'%pub]+=1; st['access %s'%x.get('parking_type')]+=0
    for e in E: st['status '+str(e.get('status'))]+=1
    ks=[k for e in E for k in e.get('connectors') or []]
    for k in ks: std[(k.get('standard'),k.get('power_type'))]+=1
    ccs=any('COMBO' in str(k.get('standard')) for k in ks); m=max([kw(k) for k in ks] or [0])
    n['ccs']+=ccs; n['>=50']+=m>=50; n['>=100']+=m>=100; n['no kw']+=m==0; n['no evses']+=not E
    if ccs or m>=50: ops[(x.get('operator') or {}).get('name')]+=1; fast.append((co(x),m,(x.get('operator') or {}).get('name'),len(E)))
    if x.get('city','').lower()=='alkmaar': alk[0]+=1; alk[1]+=len(E)
print(n); print(std.most_common(15)); print(st); print(ops.most_common(30)); print(cc)
c,b,t=get('https://raw.githubusercontent.com/otabbakha/P.Lumen-PL/chargers/NL.tsv.gz')
osm=[l.split('\t') for l in gzip.decompress(b).decode().splitlines()]; print('osm',len(osm),'points',sum(int(o[2] or 0) for o in osm))
def cell(la,lo): return (round(la*200),round(lo*120))
def idx(p):
    d=collections.defaultdict(list)
    for la,lo in p: d[cell(la,lo)].append((la,lo))
    return d
def near(d,la,lo):
    y,x=cell(la,lo); return min([math.hypot((la-a)*111200,(lo-b)*111200*math.cos(math.radians(la))) for i in(-1,0,1) for j in(-1,0,1) for a,b in d.get((y+i,x+j),())] or [9e9])
N=[co(x) for x in L]; OS=[(int(o[0])/1e5,int(o[1])/1e5) for o in osm]
dn=idx(N); do=idx(OS)
for r in (25,40,60,100): print('within',r,'m: osm with ndw',sum(near(dn,*p)<=r for p in OS),'ndw with osm',sum(near(do,*p)<=r for p in N))
of=[(int(o[0])/1e5,int(o[1])/1e5) for o in osm if int(o[4] or 0)&1 or float(o[3] or 0)>=50]; dff=idx([f[0] for f in fast])
print('fast osm',len(of),'fast ndw',len(fast)); 
for r in (40,100,200): print('fast osm with fast ndw within',r,sum(near(dff,*p)<=r for p in of))
print('Alkmaar ndw',alk,'dups at same place',len(N)-len(set(N)))
c,b,t=get('https://docs.ndw.nu/algemeen/data-gebruiksvoorwaarden'); tx=re.sub(r'<[^>]+>',' ',b.decode('utf8','replace')); print('terms',c)
for m in re.finditer(r'CC0|CC-0|Creative|bronvermelding|laadpunt|laadinfra',tx): print('  ',re.sub(r'\s+',' ',tx[max(0,m.start()-150):m.end()+200]))
