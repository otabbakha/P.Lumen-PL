import json,time,urllib.request,urllib.parse
UA={'User-Agent':'P.Lumen-test/1.0'}
def get(u,d=None):
    for k in range(3):
        try: return json.loads(urllib.request.urlopen(urllib.request.Request(u,data=d,headers=UA),timeout=60).read())
        except Exception as e: print('ERR',e); time.sleep(10)
# public car parks beside supermarkets, and kerbs of ordinary streets
q='[out:json][timeout:50];way["shop"="supermarket"](53.54,9.90,53.62,10.10)->.s;way(around.s:60)["amenity"="parking"]["parking"!="street_side"];out center 14;way["highway"="residential"]["name"](53.57,9.98,53.575,10.0);out center 6;'
r=get('https://overpass-api.de/api/interpreter',urllib.parse.urlencode({'data':q}).encode()) or {'elements':[]}
print('n',len(r['elements']))
for e in r['elements']:
    c=e['center']; t=e['tags']; print('\n##',t.get('amenity') or 'street',t.get('name'),t.get('operator'),t.get('access'),t.get('parking'))
    for v in ('zoom=18','zoom=18&layer=poi','zoom=18&layer=address,poi'):
        time.sleep(1.2); j=get(f"https://nominatim.openstreetmap.org/reverse?format=jsonv2&{v}&lat={c['lat']}&lon={c['lon']}&addressdetails=1&extratags=1&accept-language=de") or {}
        a=j.get('address',{})
        import math
        d=math.hypot((float(j.get('lat',0))-c['lat'])*111320,(float(j.get('lon',0))-c['lon'])*66000) if 'lat' in j else -1
        print(f"{v:28} | {j.get('category')}/{j.get('type')} | {j.get('name')!r} | {a.get('road')} {a.get('house_number')} | {round(d)} m | keys {[k for k in a if k in('shop','amenity','building','tourism','leisure','office','retail')]} {[a[k] for k in a if k in('shop','amenity','building')]} op={ (j.get('extratags') or {}).get('operator')}")
