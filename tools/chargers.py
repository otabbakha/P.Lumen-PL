#!/usr/bin/env python3
"""Charging stations of each country from OpenStreetMap (ODbL), as one small file per country.

The app downloads only the file of the country the car is in, and those a planned route goes through.
So the public Overpass servers get one question per country and week, instead of one per phone and
look at the map, and nobody is told where the car stands.

  python3 tools/chargers.py OUT [--old DIR] [CC ...]

OUT/<CC>.tsv.gz  one station per line: lat, lon (1/100000 degree), charging points, kW, plugs
                 (1 = CCS, 2 = Type 2, 3 = both), name, further names (operator, network, brand);
                 sorted by latitude
OUT/index.json   per country the date, the number of stations and the squares of half a degree with
                 stations in them: that is how the app finds the country of a place, also near a border
A country that no server answers for, or whose answer is suspiciously small, keeps its file from DIR.
"""
import gzip, json, math, os, re, shutil, sys, time, urllib.parse, urllib.request

COUNTRIES = ("AD AL AT BA BE BG CH CY CZ DE DK EE ES FI FR GB GR HR HU IE IS IT LI LT LU LV MC MD ME MK MT "
             "NL NO PL PT RO RS SE SI SK SM TR UA XK").split()
SERVERS = ["https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter"]
AGENT = "P.Lumen charger files (+https://github.com/otabbakha/P.Lumen-PL)"
CELL = 2  # squares per degree
VERSION = 1


def ask(cc):
    q = f'[out:json][timeout:300];area["ISO3166-1"="{cc}"]["admin_level"="2"]->.a;nwr["amenity"="charging_station"](area.a);out center tags;'
    last = None
    for attempt in range(6):
        url = SERVERS[attempt % len(SERVERS)]
        try:
            req = urllib.request.Request(url, urllib.parse.urlencode({"data": q}).encode(), {"User-Agent": AGENT})
            with urllib.request.urlopen(req, timeout=360) as r:
                d = json.load(r)
            if d.get("remark"):
                raise RuntimeError(d["remark"][:200])
            if not d["elements"]:
                raise RuntimeError("no stations")
            return d["elements"]
        except Exception as e:
            last = e
            print(f"  {cc}: {urllib.parse.urlparse(url).hostname}: {type(e).__name__} {e}", flush=True)
            time.sleep(20 * (attempt + 1))
    raise RuntimeError(f"no answer ({last})")


def number(v):
    m = re.match(r"\s*(\d+)", v or "")
    return int(m[1]) if m else 0


def has(tags, *sockets):
    return any(tags.get(f"socket:{s}") == "yes" or number(tags.get(f"socket:{s}")) > 0 for s in sockets)


def clean(s):
    return re.sub(r"\s+", " ", s).strip()


def station(e):
    """One line of the file, or None for a station that is not open to cars. The names as in Chargers.parse."""
    t = e.get("tags", {})
    at = e.get("center", e)
    if "lat" not in at or t.get("access") in ("private", "no") or "no" in (t.get("motorcar"), t.get("car"), t.get("motor_vehicle")):
        return None
    kw = [float(m[1].replace(",", ".")) for k, v in t.items() if k.endswith(":output")
          for m in [re.search(r"(\d+(?:[.,]\d+)?)\s*kW", v, re.I)] if m]
    kw = max((k for k in kw if k <= 1500), default=0)
    first = t.get("operator") or t.get("network") or t.get("brand") or ""
    extra = t.get("name", "")
    name = clean(" · ".join(x for x in (first, extra if extra != t.get("operator") else "") if x))
    more = clean(" ".join(dict.fromkeys(x for x in (t.get("operator"), t.get("network"), t.get("brand")) if x and x not in name)))
    points = number(t.get("capacity"))
    return (round(at["lat"] * 1e5), round(at["lon"] * 1e5), str(points or ""), f"{kw:g}" if kw else "",
            str((1 if has(t, "type2_combo") else 0) + (2 if has(t, "type2", "type2_cable") else 0)), name, more)


def cells(rows):
    return sorted({f"{math.floor(r[0] / 1e5 * CELL)},{math.floor(r[1] / 1e5 * CELL)}" for r in rows})


def main(args):
    old = None
    if "--old" in args:
        i = args.index("--old"); old = args[i + 1]; del args[i:i + 2]
    out, wanted = args[0], args[1:] or COUNTRIES
    os.makedirs(out, exist_ok=True)
    before = {}
    if old and os.path.exists(f"{old}/index.json"):
        with open(f"{old}/index.json") as f:
            before = json.load(f).get("countries", {})
    index = {}
    failed = []
    for cc in wanted:
        was = before.get(cc)
        try:
            rows = sorted(filter(None, map(station, ask(cc))))
            if was and len(rows) < was["stations"] * 0.8:
                raise RuntimeError(f"only {len(rows)} stations, {was['stations']} before")
            data = "".join("\t".join(map(str, r)) + "\n" for r in rows).encode()
            path = f"{out}/{cc}.tsv.gz"
            with open(path, "wb") as f:
                f.write(gzip.compress(data, 9, mtime=0))
            index[cc] = {"date": time.strftime("%Y-%m-%d", time.gmtime()), "stations": len(rows), "bytes": os.path.getsize(path), "cells": cells(rows)}
            print(f"{cc}: {len(rows)} stations, {os.path.getsize(path) // 1024} KB, {len(index[cc]['cells'])} squares, "
                  f"{sum(r[4] in '13' for r in rows)} CCS, {sum(bool(r[3]) for r in rows)} with kW", flush=True)
        except Exception as e:
            print(f"::warning::{cc}: {e}; " + ("the file from before stays" if was else "no file"), flush=True)
            failed.append(cc)
            if was:
                shutil.copy(f"{old}/{cc}.tsv.gz", f"{out}/{cc}.tsv.gz")
                index[cc] = was
        time.sleep(5)
    with open(f"{out}/index.json", "w") as f:
        json.dump({"version": VERSION, "licence": "ODbL 1.0, © OpenStreetMap contributors", "countries": index}, f, separators=(",", ":"), ensure_ascii=False)
    print(f"index.json: {os.path.getsize(out + '/index.json') // 1024} KB, {len(index)} countries, without a new answer: {' '.join(failed) or 'none'}")
    # A country that was never there would look like one without stations: then nothing is published.
    return 1 if set(wanted) - set(index) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
