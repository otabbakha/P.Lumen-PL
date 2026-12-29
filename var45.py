import sys,json
v=sys.argv[1]; J='app/src/main/assets/map_city.json'; K='app/src/main/java/app/plumen/ui/CityShapes.kt'
d=json.load(open(J)); s=open(K).read()
def most(n):
    global s
    a='const val MOST = 1800'; assert a in s; s=s.replace(a,f'const val MOST = {n}')
def drop(f):
    for k in d['before']: d['before'][k]=[l for l in d['before'][k] if not f(l['id'])]
if v=='m1000': most(1000)
if v=='m0': most(1)
if v=='zoom': 
    for n,z in (('city_walls',14),('city_windows',15),('city_trees',15),('city_tree_shade',15)): d['sources'][n]['maxzoom']=z
if v=='roads': drop(lambda i: i.startswith(('city_case','city_road','city_middle')))
if v=='shade': drop(lambda i: i in ('city_shade_low','city_shade_high'))
if v=='both':
    most(1000)
    for n,z in (('city_walls',14),('city_windows',15),('city_trees',15),('city_tree_shade',15)): d['sources'][n]['maxzoom']=z
json.dump(d,open(J,'w')); open(K,'w').write(s)
