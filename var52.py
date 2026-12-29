import sys,json
v=sys.argv[1]; J='app/src/main/assets/map_city.json'; K='app/src/main/java/app/plumen/ui/VectorMap.kt'; T='app/src/main/java/app/plumen/ui/TmpCityPage.kt'
d=json.load(open(J)); s=open(K).read(); t=open(T).read()
def r(a,b):
    global s
    assert s.count(a)==1,(s.count(a),a); s=s.replace(a,b)
a='gaps.clear(); ui = 0.0 }'; assert t.count(a)==1
t=t.replace(a,'gaps.clear(); ui = 0.0; tmpMem("$n $part") }')
t+='''
internal fun tmpMem(w: String) { val i = android.os.Debug.MemoryInfo(); android.os.Debug.getMemoryInfo(i); val q = Runtime.getRuntime()
    tmpLog("heap $w pss ${i.totalPss / 1024} java ${i.getMemoryStat("summary.java-heap").toInt() / 1024} native ${i.getMemoryStat("summary.native-heap").toInt() / 1024} alloc ${android.os.Debug.getNativeHeapAllocatedSize() / 1048576} gl ${i.getMemoryStat("summary.graphics").toInt() / 1024} other ${i.getMemoryStat("summary.private-other").toInt() / 1024} code ${i.getMemoryStat("summary.code").toInt() / 1024} jused ${(q.totalMemory() - q.freeMemory()) / 1048576}") }
'''
S='        style.set("city_walls", drawn.walls); style.set("city_windows", drawn.windows); style.set("city_trees", drawn.trees); style.set("city_tree_shade", drawn.shade)\n'
if v=='notrees': r('val green = if (close)','val green = if (false)')
if v=='noset': r(S,'')
if v=='gc': r(S,S+'        withContext(Dispatchers.Default) { Runtime.getRuntime().gc() }\n')
if v=='shade':
    for k in d['before']: d['before'][k]=[l for l in d['before'][k] if l['id'] not in ('city_shade_low','city_shade_high')]
if v=='nowalls': r('style.set("city_walls", drawn.walls);','')
if v in ('half','halfno'): r('it.away(middle) < reach }','it.away(middle) < reach / 2 }')
if v=='halfno': r('val green = if (close)','val green = if (false)')
if v=='nofill':
    for k in d['before']: d['before'][k]=[l for l in d['before'][k] if not l['id'].startswith(('city_shade_','city_case','city_road','city_middle'))]
if v=='bilder':
    a='VectorMap(map, lines, pins,'; assert t.count(a)==1; t=t.replace(a,'VectorMap(map, lines, if (tmpKind == "p") emptyList() else pins,')
if v=='dreh':
    a='        kotlinx.coroutines.delay(if (runs == 0) 3600000 else 14000)\n'; assert t.count(a)==1
    t=t.replace(a,'''        if (tmpKind == "d") { while (tmpProp("debug.turn") != "1") kotlinx.coroutines.delay(300)
            tmpLog("turn start"); gl.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(gl.cameraPosition).bearing(cam[2] + 180).build()), 1500, false); kotlinx.coroutines.delay(1500); tmpLog("turn end") }
'''+a,1)
if v=='schalter':
    f='app/src/main/java/app/plumen/ui/Root.kt'; q=open(f).read()
    for a,b in (("rememberPagerState(pageCount",'rememberPagerState(initialPage = 4, pageCount'),("mutableStateOf<SettingsPage?>(null) }",'mutableStateOf<SettingsPage?>(SettingsPage.MAP) }')): assert q.count(a)==1; q=q.replace(a,b)
    open(f,'w').write(q)
json.dump(d,open(J,'w')); open(K,'w').write(s); open(T,'w').write(t)
