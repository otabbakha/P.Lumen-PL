#!/usr/bin/env python3
"""Charging stations of each country from OpenStreetMap (ODbL), as one small file per country.
For the Netherlands also from the official register.

The app downloads only the file of the country the car is in, and those a planned route goes through.
So the public Overpass servers get one question per country and week, instead of one per phone and
look at the map, and nobody is told where the car stands.

  python3 tools/chargers.py OUT [--old DIR] [--part DIR] [--minutes N] [CC ...]

OUT/<CC>.tsv.gz  one station per line: lat, lon (1/100000 degree), charging points, kW, plugs
                 (1 = CCS, 2 = Type 2, 3 = both), name, further names (operator, network, brand);
                 sorted by latitude
OUT/<CC>.near.tsv.gz  what is within 200 m of the fast ones: lat, lon as above, and the sum of
                 1 toilets, 2 food, 4 café, 8 shop, 16 seating, 32 playground; stations without any are left out.
                 A file of its own, because older versions of the app only read lines with exactly seven fields.
OUT/index.json   per country the date, the number of stations and the squares of half a degree with
                 stations in them: that is how the app finds the country of a place, also near a border;
                 "near" is the date of the second file; "more" the same for a file with an official register
OUT/NL.ndw.tsv.gz, OUT/NL.ndw.near.tsv.gz  the Netherlands out of the official register (NDW, CC0), together with
                 the stations that only OpenStreetMap knows. Files of their own: older versions of the app stay with
                 NL.tsv.gz, because they would show too few stations where there are now many.
A country that no server answers for, or whose answer is suspiciously small, keeps its file from the
--old directory. What is finished is kept in the --part directory: when the servers are busy and the
time (--minutes) runs out, the next run goes on there. A run that cannot reach the server at all
stops at once: GitHub gives the next one another address. Countries published in the last days are not
asked for again, so every run only asks for what is missing or old.
"""
import collections, gzip, json, math, os, re, shutil, socket, sys, time, urllib.error, urllib.parse, urllib.request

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
NEAR_M = 200
KINDS = ("toilets", "food", "cafe", "shop", "seating", "playground")
NDW = "https://opendata.ndw.nu/charging_point_locations_ocpi.json.gz"
MORE = {"NL": "NL.ndw"}  # countries with a register, and the names of their files
CLOSED = "afgesloten terrein"  # how some say in the name that a station is behind a gate
SILENT_DAYS = 60  # so long without any news, an entry of the register may be a left-over
MAX_AC_KW = 44  # more is a mistake: a Type 2 socket cannot do it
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


def overpass(q, timeout):
    req = urllib.request.Request(SERVER, urllib.parse.urlencode({"data": q}).encode(), {"User-Agent": AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        d = json.load(r)
    if d.get("remark"):
        raise RuntimeError(d["remark"][:200])
    return d["elements"]


def ask(cc):
    """All stations of a country; throws when there is no usable answer."""
    found = overpass(f'[out:json][timeout:180];area["ISO3166-1"="{cc}"]["admin_level"="2"]->.a;nwr["amenity"="charging_station"](area.a);out center tags;', 240)
    if not found:
        raise RuntimeError("no stations")
    return found


def ask_near(cc):
    """The fast stations of a country, what is around them, and the outlines of service areas with toilets."""
    station = 'nwr["amenity"="charging_station"]'
    around = "".join(f"nwr{f}(around.s:{NEAR_M});" for f in (
        '["amenity"~"^(toilets|restaurant|fast_food|cafe|bench)$"]', '["shop"~"^(bakery|supermarket|convenience)$"]',
        '["amenity"="fuel"]["shop"]', '["amenity"="fuel"]["toilets"]', '["leisure"~"^(picnic_table|playground)$"]'))
    return overpass(
        f'[out:json][timeout:600][maxsize:1073741824];area["ISO3166-1"="{cc}"]["admin_level"="2"]->.a;'
        f'({station}["socket:type2_combo"]["socket:type2_combo"!="no"](area.a);'
        f'{station}[~"^socket:.*:output$"~"(^|[^0-9.,])([5-9][0-9]|[1-9][0-9][0-9])([.,][0-9]+)? *kW"](area.a);)->.s;'
        f'.s out center tags;({around});out tags bb qt;way["highway"~"^(services|rest_area)$"]["toilets"](around.s:{NEAR_M});out tags geom qt;', 660)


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


def kinds(t):
    """What an entry offers, as places in KINDS."""
    if t.get("access") in ("private", "no"):
        return set()
    a, s, l = t.get("amenity"), t.get("shop"), t.get("leisure")
    return {KINDS.index(k) for k, yes in (
        ("toilets", a == "toilets" or t.get("toilets") in ("yes", "customers", "public") and (a == "fuel" or t.get("highway") in ("services", "rest_area"))),
        ("food", a in ("restaurant", "fast_food")), ("cafe", a == "cafe" or s == "bakery"),
        ("shop", s in ("supermarket", "convenience") or a == "fuel" and s not in (None, "no")),
        ("seating", l == "picnic_table" or a == "bench"), ("playground", l == "playground")) if yes}


def inside(lat, lon, ring):
    """Whether a place lies in an outline of (lat, lon)."""
    odd = False
    for (a, o), (b, u) in zip(ring, ring[1:]):
        if (a > lat) != (b > lat) and lon < (u - o) * (lat - a) / (b - a) + o:
            odd = not odd
    return odd


def fast(row):
    return row[4] in ("1", "3") or float(row[3] or 0) >= 50


def surroundings(elements, places=()):
    """The lines of the second file: lat, lon and what is near, for the stations (and [places]) that have anything."""
    stations, grid, areas = set(places), collections.defaultdict(list), []
    for e in elements:
        t = e.get("tags", {})
        if t.get("amenity") == "charging_station":
            r = station(e)
            if r and fast(r):
                stations.add(r[:2])
            continue
        k = kinds(t)
        if not k:
            continue
        if t.get("highway"):
            # The toilets of a service area can be far from its edge: only for a station inside.
            ring = [(g["lat"], g["lon"]) for g in e.get("geometry", []) if g]
            if len(ring) > 3 and ring[0] == ring[-1]:
                areas.append((ring, k))
            continue
        b = e.get("bounds") or {"minlat": e["lat"], "maxlat": e["lat"], "minlon": e["lon"], "maxlon": e["lon"]}
        if b["maxlat"] - b["minlat"] > 0.05 or b["maxlon"] - b["minlon"] > 0.1:
            continue
        for y in range(math.floor(b["minlat"] * 100) - 1, math.floor(b["maxlat"] * 100) + 2):
            for x in range(math.floor(b["minlon"] * 100) - 1, math.floor(b["maxlon"] * 100) + 2):
                grid[y, x].append((b, k))
    lines = []
    for r in sorted(stations):
        lat, lon = r[0] / 1e5, r[1] / 1e5
        wide = 111320 * math.cos(math.radians(lat))
        near = set()
        for b, k in grid.get((math.floor(lat * 100), math.floor(lon * 100)), ()):
            dy = max(b["minlat"] - lat, 0, lat - b["maxlat"]) * 111200
            dx = max(b["minlon"] - lon, 0, lon - b["maxlon"]) * wide
            if math.hypot(dx, dy) <= NEAR_M:
                near |= k
        for ring, k in areas:
            if not k <= near and inside(lat, lon, ring):
                near |= k
        if near:
            lines.append(f"{r[0]}\t{r[1]}\t{sum(1 << k for k in near)}\n")
    return lines


def power(connector):
    """The kW of one connector of the register, or 0 when what is entered cannot be true."""
    ac = "AC" in (connector.get("power_type") or "")
    volts, amps = connector.get("max_voltage") or 0, connector.get("max_amperage") or 0
    entered = connector.get("max_electric_power") or 0
    # In watts, but some enter kilowatts.
    for kw in (entered / 1000 if entered >= 1000 else entered,
               volts * amps * (3 if connector.get("power_type") == "AC_3_PHASE" else 1) / 1000):
        if 1 <= kw <= (MAX_AC_KW if ac else 1000):
            return kw
    return 0


def registered(locations):
    """The lines of the stations in the register that are open to everybody and in use, one per place and operator."""
    found, seen = {}, set()

    def last(l):
        return max(x.get("last_updated") or "" for x in (l, *(l.get("evses") or [])))
    # The newest first: of a point that is reported twice, that one counts.
    for l in sorted(locations, key=last, reverse=True):
        at = l.get("coordinates") or {}
        try:
            lat, lon = float(at["latitude"]), float(at["longitude"])
        except (KeyError, TypeError, ValueError):
            continue
        if l.get("publish") is False or not (50.7 < lat < 53.7 and 3.2 < lon < 7.3):
            continue
        points = []
        for e in l.get("evses") or []:
            # Some points are reported by two operators.
            i = re.sub(r"[^A-Z0-9]", "", (e.get("evse_id") or "").upper())
            if e.get("status") in ("REMOVED", "PLANNED") or i and i in seen:
                continue
            seen.add(i)
            points.append(e)
        if not points:
            continue
        name, second = (clean((l.get(k) or {}).get("name") or "") for k in ("operator", "suboperator"))
        if CLOSED in (name + second).lower():
            continue
        name, second = name or second, second if name and second.lower() not in name.lower() else ""
        connectors = [c for e in points for c in e.get("connectors") or []]
        plugs = {c.get("standard") for c in connectors}
        s = found.setdefault((round(lat * 1e5), round(lon * 1e5), name.lower()), [0, 0, 0, name, second, "", False])
        s[0] += len(points)
        s[1] = max(s[1], max(map(power, connectors), default=0))
        s[2] |= (1 if "IEC_62196_T2_COMBO" in plugs else 0) | (2 if "IEC_62196_T2" in plugs else 0)
        s[5] = max(s[5], *((x.get("last_updated") or "")[:10] for x in (l, *points)))
        s[6] = s[6] or any(e.get("status") not in ("INOPERATIVE", "OUTOFORDER") for e in points)
    now, before = [], []
    for (lat, lon, _), (n, kw, plugs, name, second, last, works) in found.items():
        row = (lat, lon, str(n), f"{round(kw, 1):g}" if kw else "", str(plugs), name, second)
        if not last or last > day(SILENT_DAYS):
            now.append(row)
        elif works:
            before.append(row)
    # When a station changes hands, its old entry often stays beside the new one, without any news.
    near = nearby(now)
    return now + [r for r in before if not any(taken_over(r, o) for o in near(r))]


def taken_over(old, new):
    """Whether two entries look like the same station: as large, as strong when it is a fast one, and in the same spot."""
    if old[2] != new[2] or old[4] != new[4] or fast(old) != fast(new):
        return False
    if not fast(old):
        return metres(old, new) <= 25
    a, b = float(old[3] or 0), float(new[3] or 0)
    return metres(old, new) <= 60 and abs(a - b) <= 0.1 * max(a, b)


def nearby(rows):
    """Finds those of [rows] around a place, at least all within 200 m."""
    grid = collections.defaultdict(list)
    for r in rows:
        grid[r[0] // 400, r[1] // 400].append(r)
    return lambda at: [r for y in range(-1, 2) for x in range(-1, 2) for r in grid.get((at[0] // 400 + y, at[1] // 400 + x), ())]


def words(name):
    return re.findall(r"[^\W_]+", name.lower().replace(".", ""))


def same_operator(a, b):
    """"EnBW" and "EnBW Energie" are the same, as in Chargers.places; any of the names of a line counts."""
    def names(r):
        # "Essent | E.ON Drive Public" are two names.
        return [w for w in map(words, (*r[5].split(" · ")[0].split(" | "), r[6])) if w]
    return any(x[:min(len(x), len(y))] == y[:min(len(x), len(y))] for x in names(a) for y in names(b))


def metres(a, b):
    return math.hypot((a[0] - b[0]) * 1.112, (a[1] - b[1]) * 1.1132 * math.cos(math.radians(a[0] / 1e5)))


def crosses(a, b, road):
    """Whether the straight line between two places crosses a road, given as points (lat, lon)."""
    def turn(p, q, r):
        return (q[0] - p[0]) * (r[1] - p[1]) > (q[1] - p[1]) * (r[0] - p[0])
    return any(turn(a, c, d) != turn(b, c, d) and turn(a, b, c) != turn(a, b, d) for c, d in zip(road, road[1:]))


def together(official, osm, roads):
    """
    The stations of the register, and those of OpenStreetMap that it does not have: a slow one with none of the
    register within 100 m; a fast one with no fast one of the same operator within 200 m on this side of a
    motorway, or within 100 m when nobody has entered the operator. [roads] finds the motorways at some places.
    """
    near = nearby(official)
    keep, ask_roads = [], []
    for r in osm:
        around = [o for o in near(r) if metres(r, o) <= 200]
        if fast(r):
            around = [o for o in around if fast(o)]
            if words(r[5]):
                around = [o for o in around if same_operator(r, o)]
                if around and all(metres(r, o) > 25 for o in around):
                    ask_roads.append((r, around))
                    continue
            else:
                around = [o for o in around if metres(r, o) <= 100]
        else:
            around = [o for o in around if metres(r, o) <= 100]
        if not around:
            keep.append(r)
    lines = roads([r[:2] for r, _ in ask_roads]) if ask_roads else []
    for r, around in ask_roads:
        if all(any(crosses(r, o, w) for w in lines) for o in around):
            keep.append(r)
    return sorted(official + keep)


def ask_places(places, what, out):
    """Asks the server about circles of 200 m around many [places], some at a time."""
    found = {}
    for n in range(0, len(places), 200):
        q = "".join(f"{w}(around:{NEAR_M},{lat / 1e5:.5f},{lon / 1e5:.5f});" for lat, lon in places[n:n + 200] for w in what)
        for wait in (30, 60, 120, 240, 0):
            try:
                answer = overpass(f"[out:json][timeout:180];({q});{out}", 240)
                break
            except urllib.error.HTTPError as e:
                # Too many questions in a row, or busy: a little later again.
                if e.code not in (429, 504) or not wait:
                    raise
                time.sleep(wait)
        for e in answer:
            found[e.get("type"), e.get("id")] = e
        time.sleep(5)
    return list(found.values())


def ask_roads(places):
    """The motorways within 200 m of some places, each as points (lat, lon) in 1/100000 degree."""
    ways = ask_places(places, ['way["highway"~"^(motorway|trunk)$"]'], "out geom qt;")
    return [[(g["lat"] * 1e5, g["lon"] * 1e5) for g in w.get("geometry", []) if g] for w in ways]


def ask_around(places):
    """What is around some places, like [ask_near]."""
    things = ('nwr["amenity"~"^(toilets|restaurant|fast_food|cafe|bench|fuel)$"]', 'nwr["shop"~"^(bakery|supermarket|convenience)$"]',
              'nwr["leisure"~"^(picnic_table|playground)$"]')
    return (ask_places(places, things, "out tags bb qt;") +
            ask_places(places, ['way["highway"~"^(services|rest_area)$"]["toilets"]'], "out tags geom qt;"))


def ask_register():
    with urllib.request.urlopen(urllib.request.Request(NDW, headers={"User-Agent": AGENT}), timeout=240) as r:
        return json.loads(gzip.decompress(r.read()))


def read(path):
    with gzip.open(path, "rt", encoding="utf-8", newline="\n") as f:
        return [(int(a), int(b), *rest) for a, b, *rest in (l.rstrip("\n").split("\t") for l in f)]


def write(path, lines):
    with open(path, "wb") as f:
        f.write(gzip.compress("".join(lines).encode(), 9, mtime=0))
    return os.path.getsize(path)


def fetch_more(cc, was, old, osm, part):
    """The stations of the register and of the file [osm] into the directory [part]; the entry for the list."""
    name = MORE[cc]
    rows = together(registered(ask_register()), read(osm), ask_roads)
    if len(rows) < was.get("stations", 0) * 0.8:
        raise RuntimeError(f"only {len(rows)} stations, {was['stations']} before")
    size = write(f"{part}/{name}.tsv.gz", ("\t".join(map(str, r)) + "\n" for r in rows))
    entry = {"file": name, "date": day(), "stations": len(rows), "bytes": size, "cells": cells(rows)}
    print(f"{name}: {len(rows)} stations, {size // 1024} KB, {sum(map(fast, rows))} fast", flush=True)
    try:
        lines = surroundings(ask_around(sorted({r[:2] for r in rows if fast(r)})), {r[:2] for r in rows if fast(r)})
        if len(lines) < (count(f"{old}/{name}.near.tsv.gz") if old else 0) * 0.8:
            raise RuntimeError(f"only {len(lines)} stations with something near")
        write(f"{part}/{name}.near.tsv.gz", lines)
        entry["near"] = day()
        print(f"{name}: something near {len(lines)} fast stations", flush=True)
    except Exception as e:
        # The stations are complete without it; what was near before is still there.
        print(f"  {name}, what is near: {type(e).__name__} {e}", flush=True)
        if was.get("near"):
            shutil.copy(f"{old}/{name}.near.tsv.gz", f"{part}/{name}.near.tsv.gz")
            entry["near"] = was["near"]
    return entry


def cells(rows):
    return sorted({f"{math.floor(r[0] / 1e5 * CELL)},{math.floor(r[1] / 1e5 * CELL)}" for r in rows})


def option(args, name, default=None):
    if name not in args:
        return default
    i = args.index(name)
    value = args[i + 1]
    del args[i:i + 2]
    return value


def load(path, what="countries"):
    if not path or not os.path.exists(path):
        return {}
    with open(path) as f:
        return json.load(f).get(what, {})


def keep(part, done, near, more=None):
    more = load(f"{part}/index.json", "more") if more is None else more
    with open(f"{part}/index.json", "w") as f:
        json.dump({"countries": done, "near": near, "more": more}, f)


def day(ago=0):
    return time.strftime("%Y-%m-%d", time.gmtime(time.time() - ago * 86400))


def fetch(cc, was, part, done, near):
    """The stations of one country into the directory [part], and its entry into [done]."""
    rows = sorted(filter(None, map(station, ask(cc))))
    if was and len(rows) < was["stations"] * 0.8:
        raise RuntimeError(f"only {len(rows)} stations, {was['stations']} before")
    data = "".join("\t".join(map(str, r)) + "\n" for r in rows).encode()
    path = f"{part}/{cc}.tsv.gz"
    with open(path, "wb") as f:
        f.write(gzip.compress(data, 9, mtime=0))
    done[cc] = {"date": day(), "stations": len(rows), "bytes": os.path.getsize(path), "cells": cells(rows)}
    keep(part, done, near)
    print(f"{cc}: {len(rows)} stations, {os.path.getsize(path) // 1024} KB, {len(done[cc]['cells'])} squares, "
          f"{sum(r[4] in '13' for r in rows)} CCS, {sum(bool(r[3]) for r in rows)} with kW", flush=True)


def count(path):
    if not os.path.exists(path):
        return 0
    with gzip.open(path) as f:
        return sum(1 for _ in f)


def fetch_near(cc, old, part, done, near):
    """What is around the fast stations of one country into the directory [part], and its date into [near]."""
    lines = surroundings(ask_near(cc))
    was = count(f"{old}/{cc}.near.tsv.gz") if old else 0
    if len(lines) < was * 0.8:
        raise RuntimeError(f"only {len(lines)} stations with something near, {was} before")
    path = f"{part}/{cc}.near.tsv.gz"
    with open(path, "wb") as f:
        f.write(gzip.compress("".join(lines).encode(), 9, mtime=0))
    near[cc] = day()
    keep(part, done, near)
    print(f"{cc}: something near {len(lines)} fast stations, {os.path.getsize(path) // 1024} KB", flush=True)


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
    near = {cc: d for cc, d in load(f"{part}/index.json", "near").items() if d > max(day(PART_DAYS), before.get(cc, {}).get("near", ""))
            and os.path.exists(f"{part}/{cc}.near.tsv.gz")}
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
                fetch(cc, before.get(cc), part, done, near)
                unreachable = 0
            except Exception as e:
                # HTTPError is an answer of the server, a plain URLError is none.
                unreachable = unreachable + 1 if type(e) is urllib.error.URLError else 0
                print(f"  {cc}: {type(e).__name__} {e}", flush=True)
                again.append(cc)
            time.sleep(5)
        rest = again
        turn += 1
    # What is near comes after all stations, so it never holds them up; without an answer the next run asks again.
    late = [cc for cc in wanted if cc not in near and before.get(cc, {}).get("near", "") <= day(FRESH_DAYS)]
    for cc in late:
        if unreachable >= 3 or time.time() >= until:
            break
        try:
            fetch_near(cc, old, part, done, near)
            unreachable = 0
        except Exception as e:
            unreachable = unreachable + 1 if type(e) is urllib.error.URLError else 0
            print(f"  {cc}, what is near: {type(e).__name__} {e}", flush=True)
        time.sleep(5)
    more = {cc: e for cc, e in load(f"{part}/index.json", "more").items()
            if e["date"] > max(day(PART_DAYS), (before.get(cc, {}).get("more") or {}).get("date", ""))}
    for cc in [cc for cc in wanted if cc in MORE and (cc in done or cc in before)]:
        was = before.get(cc, {}).get("more") or {}
        # Again also when what is near is still missing.
        if cc in more or min(was.get("date", ""), was.get("near", "")) > day(FRESH_DAYS):
            continue
        try:
            more[cc] = fetch_more(cc, was, old, f"{part if cc in done else old}/{cc}.tsv.gz", part)
            keep(part, done, near, more)
        except Exception as e:
            print(f"::warning::{MORE[cc]}: {type(e).__name__} {e}; " + ("the file from before stays" if was else "no file"), flush=True)
    index = {}
    for cc in wanted:
        source, entry = (part, done[cc]) if cc in done else (old, before.get(cc))
        if entry:
            shutil.copy(f"{source}/{cc}.tsv.gz", f"{out}/{cc}.tsv.gz")
            index[cc] = {k: v for k, v in entry.items() if k not in ("near", "more")}
            source, date = (part, near[cc]) if cc in near else (old, before.get(cc, {}).get("near"))
            if date:
                shutil.copy(f"{source}/{cc}.near.tsv.gz", f"{out}/{cc}.near.tsv.gz")
                index[cc]["near"] = date
            source, entry = (part, more[cc]) if cc in more else (old, before.get(cc, {}).get("more"))
            if entry:
                for name in [entry["file"]] + ([entry["file"] + ".near"] if entry.get("near") else []):
                    shutil.copy(f"{source}/{name}.tsv.gz", f"{out}/{name}.tsv.gz")
                index[cc]["more"] = entry
        if cc in rest:
            print(f"::warning::{cc}: no answer; " + ("the file from before stays" if entry else "no file"), flush=True)
    with open(f"{out}/index.json", "w") as f:
        json.dump({"version": VERSION, "licence": "ODbL 1.0, © OpenStreetMap contributors; NL.ndw also with data from NDW (CC0 1.0)", "countries": index}, f, separators=(",", ":"), ensure_ascii=False)
    print(f"index.json: {os.path.getsize(out + '/index.json') // 1024} KB, {len(index)} countries, without a new answer: {' '.join(rest) or 'none'}")
    # A country that was never there would look like one without stations: then nothing is published.
    missing = set(wanted) - set(index)
    if os.environ.get("GITHUB_OUTPUT") and not missing and any(cc in done or cc in near or cc in more for cc in wanted):
        with open(os.environ["GITHUB_OUTPUT"], "a") as f:
            f.write("publish=true\n")
    return 1 if missing or min(x["date"] for e in index.values() for x in (e, e.get("more") or e)) < day(STALE_DAYS) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
