import gzip,json,math,time,sys,collections,urllib.request,urllib.parse
sys.path.insert(0,'tools'); import chargers as C
KINDS=[('wc','["amenity"="toilets"]'),('food','["amenity"~"^(restaurant|fast_food)$"]'),('cafe','["amenity"="cafe"]'),('cafe','["shop"="bakery"]'),
 ('shop','["shop"~"^(supermarket|convenience)$"]'),('shop','["amenity"="fuel"]["shop"]'),('seat','["leisure"="picnic_table"]'),('seat','["amenity"="bench"]'),('play','["leisure"="playground"]'),
 ('wc','["highway"~"^(services|rest_area)$"]["toilets"]'),('wc','["amenity"="fuel"]["toilets"]')]
NAMES=['wc','food','cafe','shop','seat','play']
FAST='["amenity"="charging_station"]'
def q(cc):
    return (f'[out:json][timeout:600][maxsize:1073741824];area["ISO3166-1"="{cc}"]["admin_level"="2"]->.a;'
      f'(nwr{FAST}["socket:type2_combo"]["socket:type2_combo"!="no"](area.a);nwr{FAST}[~"^socket:.*:output$"~"(^|[^0-9.,])([5-9][0-9]|[1-9][0-9][0-9])([.,][0-9]+)? *kW"](area.a);)->.s;'
      '.s out center tags;(' + ''.join(f'nwr{f}(around.s:200);' for _,f in KINDS) + ');out tags bb qt;')
def ask(cc):
    r=urllib.request.Request(C.SERVER,urllib.parse.urlencode({'data':q(cc)}).encode(),{'User-Agent':C.AGENT}); t=time.time()
    raw=urllib.request.urlopen(r,timeout=660).read(); d=json.loads(raw)
    if d.get('remark'): raise RuntimeError(d['remark'][:300])
    return d['elements'],time.time()-t,len(raw)
def kinds(t):
    if t.get('access') in ('private','no'): return set()
    k=set(); a=t.get('amenity'); s=t.get('shop'); l=t.get('leisure')
    if a=='toilets' or (t.get('toilets') in ('yes','customers','public') and (a=='fuel' or t.get('highway') in ('services','rest_area'))): k.add('wc')
    if a in ('restaurant','fast_food'): k.add('food')
    if a=='cafe' or s=='bakery': k.add('cafe')
    if s in ('supermarket','convenience') or (a=='fuel' and s and s!='no'): k.add('shop')
    if l=='picnic_table' or a=='bench': k.add('seat')
    if l=='playground': k.add('play')
    return k
def go(cc):
    els,sec,size=ask(cc); st=[];grid=collections.defaultdict(list)
    for e in els:
        t=e.get('tags',{})
        if t.get('amenity')=='charging_station' and ('center' in e or 'lat' in e):
            r=C.station(e)
            if r and (r[4] in '13' or float(r[3] or 0)>=50): st.append(r[:2])
            continue
        k=kinds(t); b=e.get('bounds') or ({'minlat':e['lat'],'maxlat':e['lat'],'minlon':e['lon'],'maxlon':e['lon']} if 'lat' in e else None)
        if not k or not b or b['maxlat']-b['minlat']>.05: continue
        for y in range(int(b['minlat']*100)-1,int(b['maxlat']*100)+2):
            for x in range(int(b['minlon']*100)-1,int(b['maxlon']*100)+2): grid[y,x].append((b,k))
    st=sorted(set(st)); rows=[]; n=collections.Counter()
    for a,o in st:
        la,lo=a/1e5,o/1e5; f=math.cos(math.radians(la)); k=set()
        for b,kk in grid.get((int(la*100),int(lo*100)),()):
            dy=max(b['minlat']-la,0,la-b['maxlat'])*111200; dx=max(b['minlon']-lo,0,lo-b['maxlon'])*111320*f
            if dx*dx+dy*dy<=200*200: k|=kk
        n.update(k); n['any']+=bool(k)
        if k: rows.append(f"{a}\t{o}\t{sum(1<<NAMES.index(x) for x in k)}\n")
    z=gzip.compress(''.join(rows).encode(),9,mtime=0); p=lambda x:f'{100*n[x]/max(1,len(st)):.0f}%'
    print(f"NEAR {cc}: fast {len(st)}, any {n['any']} {p('any')}, "+', '.join(f'{x} {n[x]} {p(x)}' for x in NAMES)+f", file {len(z)} B, answer {sec:.0f} s, {size//1024} KB",flush=True)
for cc in sys.argv[1:]:
    for i in range(3):
        try: go(cc); break
        except Exception as e: print('NEAR fail',cc,type(e).__name__,str(e)[:300],flush=True); time.sleep(45)
    time.sleep(20)
