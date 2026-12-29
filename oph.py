import json
for e in json.load(open('hh.json'))['elements']:
    t=e['tags']; c=e.get('center',e); print(t.get('shop') or t.get('tourism') or t.get('amenity'),'|',t.get('name'),'|',t.get('addr:street'),t.get('addr:housenumber'),t.get('addr:postcode'),'|',t.get('opening_hours'),'|',t.get('phone') or t.get('contact:phone'),'|',t.get('website') or t.get('contact:website'),'|',round(c['lat'],5),round(c['lon'],5))
