"""Moves the GPS of the emulator: to a charging stop, a break there, on, a wrong turn, then a while without any position."""
import json, math, subprocess, time, urllib.request

A = "app.plumen.navi"
START, STOP, GOAL, WRONG = (48.1390, 11.5660), (48.1438, 11.5722), (48.1500, 11.5810), (48.1400, 11.5800)


def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout


def shot(name):
    with open(f"look/{name}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def way(*p):
    at = ";".join(f"{lon},{lat}" for lat, lon in p)
    u = f"https://routing.openstreetmap.de/routed-car/route/v1/driving/{at}?overview=full&geometries=geojson"
    time.sleep(2)
    r = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "P.Lumen/test (+https://github.com/otabbakha/P.Lumen-PL)"}), timeout=30)
    return [(b, a) for a, b in json.load(r)["routes"][0]["geometry"]["coordinates"]]


def metres(a, b): return math.hypot((a[0] - b[0]) * 110540, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))


def fix(p, v, toward):
    """A position the way a receiver tells it, with its direction."""
    def deg(x, wide): return f"{int(x):0{wide}d}{(x - int(x)) * 60:07.4f}"
    t = time.gmtime(); clock = time.strftime("%H%M%S", t)
    for s in (f"GPGGA,{clock},{deg(p[0], 2)},N,{deg(p[1], 3)},E,1,09,0.9,500.0,M,0.0,M,,", f"GPRMC,{clock},A,{deg(p[0], 2)},N,{deg(p[1], 3)},E,{v * 1.944:.1f},{toward:.1f},{time.strftime('%d%m%y', t)},,,A"):
        c = 0
        for x in s: c ^= ord(x)
        adb("emu", "geo", "nmea", f"${s}*{c:02X}")


def go(line, v, most=1e9):
    """Along [line] with [v] m/s, a position each second; where it ended."""
    due = time.time(); left = 0.0; done = 0.0; here = line[0]
    for a, b in zip(line, line[1:]):
        d = metres(a, b); at = left
        while at < d:
            here = (a[0] + (b[0] - a[0]) * at / d, a[1] + (b[1] - a[1]) * at / d)
            fix(here, v, math.degrees(math.atan2((b[1] - a[1]) * math.cos(math.radians(a[0])), b[0] - a[0])) % 360)
            due += 1; time.sleep(max(0.0, due - time.time()))
            at += v; done += v
            if done > most: return here
        left = at - d
    return here


def cut(line, most):
    """The first [most] metres of [line]."""
    out = [line[0]]
    for a, b in zip(line, line[1:]):
        out.append(b); most -= metres(a, b)
        if most <= 0: break
    return out


# All ways first: afterwards the app alone asks the service.
first = way(START, STOP)
on = cut(way(first[-1], GOAL), 300)
wrong = cut(way(on[-1], WRONG), 400)
back = way(wrong[-1], GOAL)
adb("shell", "am", "force-stop", A)
adb("emu", "geo", "fix", str(START[1]), str(START[0]))
places = ";".join(f"{a},{b}" for a, b in (START, STOP, GOAL))
print(adb("shell", "am", "start", "-W", "-n", f"{A}/app.plumen.navi.TryActivity", "--ez", "dark", "true", "--ez", "gps", "true", "--es", "way", f"'{places}'"))
for _ in range(15): adb("emu", "geo", "fix", str(START[1]), str(START[0]), "500", "9", "0"); time.sleep(1)
shot("gps_1_start")
go(first, 12); shot("gps_2_at_stop")
for _ in range(12): adb("emu", "geo", "fix", f"{first[-1][1]:.6f}", f"{first[-1][0]:.6f}", "500", "9", "0"); time.sleep(1)
shot("gps_3_charging")
go(on, 12); shot("gps_4_after_stop")
go(cut(wrong, 200), 12); shot("gps_5_wrong_way")
go(wrong[len(cut(wrong, 200)) - 1:], 12); shot("gps_6_new_route")
adb("shell", "cmd", "location", "set-location-enabled", "false"); time.sleep(9); shot("gps_7_tunnel")
adb("shell", "cmd", "location", "set-location-enabled", "true")
go(back, 14); time.sleep(3); shot("gps_8_arrived")
