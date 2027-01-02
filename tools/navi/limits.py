"""What the map services say about the speed limits on a way, the same questions as in the app."""
import json, sys, time, urllib.parse, urllib.request

UA = {"User-Agent": "P.Lumen/test (+https://github.com/otabbakha/P.Lumen-PL)"}
way = ";".join(",".join(reversed(p.split(","))) for p in sys.argv[1].split(";"))
r = json.load(urllib.request.urlopen(urllib.request.Request(f"https://routing.openstreetmap.de/routed-car/route/v1/driving/{way}?overview=full&geometries=polyline6&steps=true&annotations=nodes,distance", headers=UA), timeout=30))
a = r["routes"][0]["legs"][0].get("annotation", {}); n = a.get("nodes", []); print("nodes", len(n), "distances", len(a.get("distance", [])))
q = f"[out:json][timeout:20];node(id:{','.join(map(str, dict.fromkeys(n[:500])))});way(bn)[highway][maxspeed];out body;"
for u in ("https://overpass.private.coffee/api/interpreter", "https://overpass-api.de/api/interpreter"):
    t = time.time()
    try: w = json.load(urllib.request.urlopen(urllib.request.Request(u, data=urllib.parse.urlencode({"data": q}).encode(), headers=UA), timeout=40))["elements"]
    except Exception as e: print("limits", u, repr(e), round(time.time() - t, 1)); continue
    print("limits", u, len(w), "ways", round(time.time() - t, 1), "s")
    e = {}
    for x in w:
        for p, s in zip(x["nodes"], x["nodes"][1:]): e[p, s] = x["tags"]; e.setdefault((s, p), x["tags"])
    km = 0; last = 0
    for p, s, m in zip(n, n[1:], a["distance"]):
        v = {k: v for k, v in e.get((p, s), {}).items() if k.startswith("maxspeed")}
        if v != last: print("limits", round(km, 2), v); last = v
        km += m / 1000
    break
