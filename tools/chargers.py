#!/usr/bin/env python3
"""Charging stations of each country from OpenStreetMap (ODbL), as one small file per country.

The app downloads only the file of the country the car is in, and those a planned route goes through.
So the public Overpass servers get one question per country and week, instead of one per phone and
look at the map, and nobody is told where the car stands.

  python3 tools/chargers.py OUT [--old DIR] [--part DIR] [--minutes N] [CC ...]

OUT/<CC>.tsv.gz  one station per line: lat, lon (1/100000 degree), charging points, kW, plugs
                 (1 = CCS, 2 = Type 2, 3 = both), name, further names (operator, network, brand);
                 sorted by latitude
OUT/index.json   per country the date, the number of stations and the squares of half a degree with
                 stations in them: that is how the app finds the country of a place, also near a border
A country that no server answers for, or whose answer is suspiciously small, keeps its file from the
--old directory. What is finished is kept in the --part directory: when the servers are busy and the
time (--minutes) runs out, the next run goes on there. A run that cannot reach the server at all
stops at once: GitHub gives the next one another address. Countries published in the last days are not
asked for again, so every run only asks for what is missing or old.
"""
import gzip, json, math, os, re, shutil, socket, sys, time, urllib.error, urllib.parse, urllib.request

COUNTRIES = ("AD AL AT BA BE BG CH CY CZ DE DK EE ES FI FR GB GR HR HU IE IS IT LI LT LU LV MC MD ME MK MT "
             "NL NO PL PT RO RS SE SI SK SM TR UA XK").split()
# Only the main server: another one left out one station in six (Hungary, 24 December 2026).
SERVER = "https://overpass-api.de/api/interpreter"
AGENT = "P.Lumen charger files (+https://github.com/otabbakha/P.Lumen-PL)"
CELL = 2  # squares per degree
VERSION = 1
CONNECT = 15  # seconds until the next address of a server is tried; an answer may take longer
FRESH_DAYS = 6  # so long a published country is not asked for again
STALE_DAYS = 21  # published files older than this make the run fail, so that somebody looks
PART_DAYS = 3  # so long a finished country of a broken-off run counts

_connect = socket.create_connection


def connect(address, timeout=None, *args, **kw):
    try:
        s = _connect(address, CONNECT, *args, all_errors=True, **kw)
    except ExceptionGroup as e:
        # Every address with its own error, not only the last one.
        raise OSError("; ".join(map(str, e.exceptions))) from None
    s.settimeout(timeout)
    return s


socket.create_connection = connect


def ask(cc):
    """All stations of a country; throws when there is no usable answer."""
    q = f'[out:json][timeout:180];area["ISO3166-1"="{cc}"]["admin_level"="2"]->.a;nwr["amenity"="charging_station"](area.a);out center tags;'
    req = urllib.request.Request(SERVER, urllib.parse.urlencode({"data": q}).encode(), {"User-Agent": AGENT})
    with urllib.request.urlopen(req, timeout=240) as r:
        d = json.load(r)
    if d.get("remark"):
        raise RuntimeError(d["remark"][:200])
    if not d["elements"]:
        raise RuntimeError("no stations")
    return d["elements"]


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


def option(args, name, default=None):
    if name not in args:
        return default
    i = args.index(name)
    value = args[i + 1]
    del args[i:i + 2]
    return value


def load(path):
    if not path or not os.path.exists(path):
        return {}
    with open(path) as f:
        return json.load(f).get("countries", {})


def day(ago=0):
    return time.strftime("%Y-%m-%d", time.gmtime(time.time() - ago * 86400))


def fetch(cc, was, part, done):
    """One country into the directory [part], and its entry into [done]."""
    rows = sorted(filter(None, map(station, ask(cc))))
    if was and len(rows) < was["stations"] * 0.8:
        raise RuntimeError(f"only {len(rows)} stations, {was['stations']} before")
    data = "".join("\t".join(map(str, r)) + "\n" for r in rows).encode()
    path = f"{part}/{cc}.tsv.gz"
    with open(path, "wb") as f:
        f.write(gzip.compress(data, 9, mtime=0))
    done[cc] = {"date": day(), "stations": len(rows), "bytes": os.path.getsize(path), "cells": cells(rows)}
    with open(f"{part}/index.json", "w") as f:
        json.dump({"countries": done}, f)
    print(f"{cc}: {len(rows)} stations, {os.path.getsize(path) // 1024} KB, {len(done[cc]['cells'])} squares, "
          f"{sum(r[4] in '13' for r in rows)} CCS, {sum(bool(r[3]) for r in rows)} with kW", flush=True)


def main(args):
    old = option(args, "--old")
    part = option(args, "--part")
    until = time.time() + 60 * float(option(args, "--minutes", "150"))
    out, wanted = args[0], args[1:] or COUNTRIES
    part = part or out + ".part"
    os.makedirs(out, exist_ok=True)
    os.makedirs(part, exist_ok=True)
    before = load(f"{old}/index.json" if old else None)
    done = {cc: e for cc, e in load(f"{part}/index.json").items() if e["date"] > max(day(PART_DAYS), before.get(cc, {}).get("date", ""))
            and os.path.exists(f"{part}/{cc}.tsv.gz")}
    if done:
        print("From the last run:", *done, flush=True)
    # Everybody once, then again those without an answer, later: one that is stuck does not hold up the rest.
    rest = [cc for cc in wanted if cc not in done and before.get(cc, {}).get("date", "") <= day(FRESH_DAYS)]
    turn = unreachable = 0
    while rest and turn < 8 and time.time() < until:
        if turn:
            time.sleep(min(60 * turn, max(0, until - time.time())))
        again = []
        for n, cc in enumerate(rest):
            if unreachable >= 3:
                until = 0
            if time.time() >= until:
                again += rest[n:]
                break
            try:
                fetch(cc, before.get(cc), part, done)
                unreachable = 0
            except Exception as e:
                # HTTPError is an answer of the server, a plain URLError is none.
                unreachable = unreachable + 1 if type(e) is urllib.error.URLError else 0
                print(f"  {cc}: {type(e).__name__} {e}", flush=True)
                again.append(cc)
            time.sleep(5)
        rest = again
        turn += 1
    index = {}
    for cc in wanted:
        source, entry = (part, done[cc]) if cc in done else (old, before.get(cc))
        if entry:
            shutil.copy(f"{source}/{cc}.tsv.gz", f"{out}/{cc}.tsv.gz")
            index[cc] = entry
        if cc in rest:
            print(f"::warning::{cc}: no answer; " + ("the file from before stays" if entry else "no file"), flush=True)
    with open(f"{out}/index.json", "w") as f:
        json.dump({"version": VERSION, "licence": "ODbL 1.0, © OpenStreetMap contributors", "countries": index}, f, separators=(",", ":"), ensure_ascii=False)
    print(f"index.json: {os.path.getsize(out + '/index.json') // 1024} KB, {len(index)} countries, without a new answer: {' '.join(rest) or 'none'}")
    # A country that was never there would look like one without stations: then nothing is published.
    missing = set(wanted) - set(index)
    if os.environ.get("GITHUB_OUTPUT") and not missing and any(cc in done for cc in wanted):
        with open(os.environ["GITHUB_OUTPUT"], "a") as f:
            f.write("publish=true\n")
    return 1 if missing or min(e["date"] for e in index.values()) < day(STALE_DAYS) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
