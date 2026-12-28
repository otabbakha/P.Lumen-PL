import sys,json,collections,time,base64,re,subprocess
sys.path.insert(0,'tools'); import chargers as c
t=time.time(); reg=c.ask_register(); print('RES load',len(reg),round(time.time()-t,1))
C=collections.Counter
print('RES keys',C(k for l in reg for k in l).most_common(40))
print('RES ekeys',C(k for l in reg for e in l.get('evses')or[] for k in e).most_common(40))
print('RES ckeys',C(k for l in reg for e in l.get('evses')or[] for x in e.get('connectors')or[] for k in x).most_common(40))
print('RES status',C(e.get('status') for l in reg for e in l.get('evses')or[]))
print('RES restr',C(str(e.get('parking_restrictions')) for l in reg for e in l.get('evses')or[]).most_common(15))
print('RES park',C(str(l.get('parking_type')) for l in reg).most_common(10), C(str(l.get('publish')) for l in reg))
print('RES allowed',C(str(l.get('publish_allowed_to'))[:80] for l in reg).most_common(5))
print('RES names',C(str(l.get('name'))[:3] for l in reg).most_common(8),[l.get('name') for l in reg[::9000]])
print('RES open',C(str((l.get('opening_times')or{}).get('twentyfourseven')) for l in reg))
ids=C(re.sub('[^A-Z0-9]','',(e.get('evse_id')or'').upper()) for l in reg for e in l.get('evses')or[] if e.get('status')not in('REMOVED','PLANNED'))
print('RES evse ids',len(ids),'empty',ids[''],'twice',sum(v>1 for k,v in ids.items() if k))
pw=C(); 
for l in reg:
  for e in l.get('evses')or[]:
    for x in e.get('connectors')or[]:
      w=x.get('max_electric_power'); pw['none' if not w else '<1000' if w<1000 else '>1MW' if w>1e6 else 'ok']+=1
      if x.get('power_type','').startswith('AC') and (w or 0)>44000: pw['ac>44 '+str(w)]+=1
      if c.power(x)==0: pw['zero']+=1
print('RES power',pw.most_common(30))
rows=c.registered(reg); print('RES rows',len(rows),'fast',sum(map(c.fast,rows)),'points',sum(int(r[2]) for r in rows))
pos=collections.defaultdict(list)
for r in rows: pos[r[:2]].append(r)
two=[v for v in pos.values() if len(v)>1]; print('RES same place, more operators',len(two),C(tuple(sorted(r[5][:18] for r in v)) for v in two).most_common(15))
print('RES ops',C(r[5] for r in rows).most_common(60)); print('RES second',C((r[5],r[6]) for r in rows if r[6]).most_common(20))
subprocess.run('git fetch -q --depth 1 origin chargers && mkdir -p old new part && git --work-tree=old checkout FETCH_HEAD -- . && ls -l old | head -3',shell=True)
t=time.time(); e=c.fetch_more('NL',{},'old','old/NL.tsv.gz','part'); print('RES more',{k:v for k,v in e.items() if k!='cells'},len(e['cells']),round(time.time()-t))
osm=c.read('old/NL.tsv.gz'); new=c.read('part/NL.ndw.tsv.gz'); print('RES osm',len(osm),'kept',len(set(new)-set(rows)),'fast kept',sum(c.fast(r) for r in set(new)-set(rows)))
for f in ('NL.ndw','NL.ndw.near'):
  try: b=base64.b64encode(open(f'part/{f}.tsv.gz','rb').read()).decode()
  except OSError: continue
  for i in range(0,len(b),3000): print(f'DATA|{f}|{i//3000}|{b[i:i+3000]}')
emp=[l for l in reg if not (l.get('operator')or{}).get('name')]
print('RES emptyop owners',C((l.get('owner')or{}).get('name') for l in emp).most_common(12), C(l.get('party_id') for l in emp).most_common(8))
print('RES opwords',C(w for r in rows for w in (r[5]+' '+r[6]).lower().split() if w in('prive','privé','private','besloten','afgesloten','terrein','test','intern')))
for v in two[:0]+[v for v in two if len(v)==2][:8]: print('RES two',v)
print('RES two equal points',sum(v[0][2]==v[1][2] and v[0][4]==v[1][4] for v in two if len(v)==2))
byid=collections.defaultdict(list)
for l in reg: byid[(round(float(l['coordinates']['latitude'])*1e5),round(float(l['coordinates']['longitude'])*1e5))].append(l)
for v in [v for v in two if {'Velian'}<={r[5] for r in v}][:4]:
  print('RES velian',[((l.get('operator')or{}).get('name'),l.get('last_updated'),[(e['evse_id'],e['status'],e['last_updated']) for e in l['evses']]) for l in byid[v[0][:2]]])
