"""Packs a city's local trains and metro (GTFS) into one small file for the phone, with lines, colours, times and fares.

Sources: github.com/reclaimchennai/India_GTFS (ODbL) and github.com/TracksideTransport/Mumbai-Suburban-Rail-GTFS (ODbL).
usage: make_transit.py FOLDER_OF_India_GTFS FOLDER_OF_Mumbai_feed
"""
import collections, csv, glob, gzip, io, json, math, os, struct, sys, zipfile
IG, MS = sys.argv[1:3]
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/assets/transit")
CITIES = [("Mumbai", ["@MS", "maharashtra/mumbai/metro.zip"]), ("Delhi NCR", ["delhi/metro-india-metro.zip"]), ("Bengaluru", ["karnataka/bengaluru/metro.zip"]),
 ("Chennai", ["tamil-nadu/chennai/metro-india-metro.zip"]), ("Hyderabad", ["telangana/hyderabad/metro.zip"]), ("Kolkata", ["west-bengal/kolkata/metro-india-metro.zip"]), ("Pune", ["maharashtra/pune/metro.zip"]),
 ("Nagpur", ["maharashtra/nagpur/metro.zip"]), ("Ahmedabad", ["gujarat/ahmedabad/metro.zip"]), ("Kochi", ["kerala/kochi/metro.zip"]), ("Jaipur", ["rajasthan/jaipur/metro.zip"]), ("Lucknow", ["uttar-pradesh/lucknow/metro.zip"]),
 ("Kanpur", ["uttar-pradesh/kanpur/metro.zip"]), ("Agra", ["uttar-pradesh/agra/metro.zip"]), ("Meerut", ["uttar-pradesh/meerut/metro.zip"]), ("Bhopal", ["madhya-pradesh/bhopal/metro.zip"]), ("Indore", ["madhya-pradesh/indore/metro.zip"]), ("Patna", ["bihar/patna/metro.zip"])]
def rows(src, name):
    if src == "@MS":
        p = os.path.join(MS, "gtfs", name)
        return list(csv.DictReader(open(p, encoding="utf-8-sig"))) if os.path.exists(p) else []
    z = zipfile.ZipFile(os.path.join(IG, src))
    return list(csv.DictReader(io.TextIOWrapper(z.open(name), "utf-8-sig"))) if name in z.namelist() else []
def sec(t): h, m, s = t.split(":"); return int(h) * 3600 + int(m) * 60 + int(s)
def dist(a, b): return math.hypot((a[0] - b[0]) * 110574, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))
def thin(p, tol):
    keep, st = {0, len(p) - 1}, [(0, len(p) - 1)]
    k = math.cos(math.radians(p[0][0]))
    q = [(y * 110574, x * 111320 * k) for y, x in p]
    while st:
        i, j = st.pop()
        if j - i < 2: continue
        (ay, ax), (by, bx) = q[i], q[j]; L = math.hypot(bx - ax, by - ay)
        best, at = -1, i
        for n in range(i + 1, j):
            y, x = q[n]; e = abs((by - ay) * (x - ax) - (bx - ax) * (y - ay)) / L if L > 1 else math.hypot(x - ax, y - ay)
            if e > best: best, at = e, n
        if best > tol: keep.add(at); st += [(i, at), (at, j)]
    return [p[i] for i in sorted(keep)]
def place(p, sh):
    """Nearest spots of a point on a line: (error, position along)."""
    out = []; k = math.cos(math.radians(p[0])); run = 0
    for (ay, ax), (by, bx) in zip(sh, sh[1:]):
        X, Y = (bx - ax) * 111320 * k, (by - ay) * 110574; px, py = (p[1] - ax) * 111320 * k, (p[0] - ay) * 110574; L2 = X * X + Y * Y
        t = max(0, min(1, (px * X + py * Y) / L2)) if L2 else 0
        out.append((math.hypot(px - t * X, py - t * Y), run + t * math.sqrt(L2))); run += math.sqrt(L2)
    return out
def mend(v):
    """A few times in the source are 12 hours out. The stops after them show the right value; a stop that fits nowhere is dropped."""
    out = [v[-1]]
    for q, a, b, s in reversed(v[:-1]):
        nxt = out[-1][1]
        if nxt - b > 3600 * 1.2 or nxt < b:
            k = next((k for k in (1, 2, -1, -2) if 0 <= nxt - (b + k * 43200) <= 2400), None)
            if k is None: continue
            a += k * 43200; b += k * 43200
        out.append((q, a, b, s))
    return out[::-1]
fixed = []
def pack(city, feeds):
    st, lines, links, trips, fares, days = {}, [], {}, [], [], []
    sid = {}
    for f in feeds:
        ms = f == "@MS"; stops = {r["stop_id"]: r for r in rows(f, "stops.txt")}
        st_times = collections.defaultdict(list)
        for r in rows(f, "stop_times.txt"): st_times[r["trip_id"]].append((int(r["stop_sequence"]), sec(r["arrival_time"] or r["departure_time"]), sec(r["departure_time"] or r["arrival_time"]), r["stop_id"]))
        cal = {r["service_id"]: sum(1 << i for i, d in enumerate("monday tuesday wednesday thursday friday saturday sunday".split()) if r[d] == "1") for r in rows(f, "calendar.txt")}
        rt = {}
        for r in rows(f, "routes.txt"):
            nm = r["route_long_name"] or r["route_short_name"]
            if ms: nm = nm.replace(" AC local", "")
            key = (nm, r["route_color"], 0 if r["route_type"] == "2" else 1)
            if key not in lines: lines.append(key)
            rt[r["route_id"]] = (lines.index(key), "_AC" in r["route_id"] and ms)
        # the monorail is in the file without a single running day, so it is left out until it runs again
        runs = {t["trip_id"] for t in rows(f, "trips.txt") if cal.get(t["service_id"])}
        used = sorted({x[3] for k, v in st_times.items() if k in runs for x in v})
        for s in used:
            r = stops[s]; sid[(f, s)] = len(st); st[len(st)] = ({"CSMT": "CSMT"}.get(s, r["stop_name"].split(" (")[0]) if ms else r["stop_name"], float(r["stop_lat"]), float(r["stop_lon"]), 0 if ms else 1)
        sh = collections.defaultdict(list)
        for r in rows(f, "shapes.txt"): sh[r["shape_id"]].append((int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"])))
        sh = {k: [(a, b) for _, a, b in sorted(v)] for k, v in sh.items()}
        freq = collections.defaultdict(list)
        for r in rows(f, "frequencies.txt"): freq[r["trip_id"]].append((sec(r["start_time"]), sec(r["end_time"]), int(r["headway_secs"])))
        cuts, seen = {}, set()
        T = rows(f, "trips.txt")
        for t in T:
            v = sorted(st_times[t["trip_id"]])
            if len(v) < 2 or not cal.get(t["service_id"]): continue
            w = mend(v)
            if w != v: fixed.append(t["trip_short_name"]); v = w
            li, ac = rt[t["route_id"]]; ids = [sid[(f, x[3])] for x in v]
            pk = (li, t.get("shape_id", ""), tuple(ids))
            if pk not in seen:
                seen.add(pk); s = sh.get(t.get("shape_id", ""))
                if s:
                    lo = 0; pos = []; cum = [0]
                    for a, b in zip(s, s[1:]): cum.append(cum[-1] + math.hypot((b[1] - a[1]) * 111320 * math.cos(math.radians(a[0])), (b[0] - a[0]) * 110574))
                    for i in ids:
                        c = [x for x in place(st[i][1:3], s) if x[1] >= lo - 1]; m = min(c)[0] if c else 1e9
                        g = next((x for x in c if x[0] <= m + 40), (0, lo)); g = min((x for x in c if x[1] <= g[1] + 600), default=g); pos.append(g[1]); lo = g[1]
                for n, (a, b) in enumerate(zip(ids, ids[1:])):
                    e = (min(a, b), max(a, b))
                    if s: seg = [st[a][1:3]] + [p for p, d in zip(s, cum) if pos[n] + 5 < d < pos[n + 1] - 5] + [st[b][1:3]]
                    else: seg = [st[a][1:3], st[b][1:3]]
                    if a > b: seg = seg[::-1]
                    ln = sum(dist(x, y) for x, y in zip(seg, seg[1:]))
                    links.setdefault(e, {"l": set(), "g": None, "n": 1e18})["l"].add(li)
                    if ln < links[e]["n"]: links[e]["g"], links[e]["n"] = seg, ln
            base = v[0][2]; pat = [(round((x[1] - base) / 60), round((x[2] - base) / 60)) for x in v]; pat[0] = (0, 0)
            for i in range(1, len(pat)): a = max(pat[i][0], pat[i - 1][1]); pat[i] = (a, max(a, pat[i][1]))
            num = (t.get("trip_short_name") or "") if ms else ""
            fl = 1 if ac else 0
            if t["trip_id"] in freq:
                for a, b, h in freq[t["trip_id"]]:
                    x = a
                    while x < b: trips.append((li, cal[t["service_id"]], fl | 2, num, tuple(ids), tuple(pat), x // 60)); x += h
            else: trips.append((li, cal[t["service_id"]], fl, num, tuple(ids), tuple(pat), base // 60))
        # fares: for each table a class name, the stations in it and a price for every pair
        if ms:
            price = {r["fare_product_id"]: round(float(r["amount"])) for r in rows(f, "fare_products.txt")}; tab = collections.defaultdict(dict)
            for r in rows(f, "fare_leg_rules.txt"):
                p = r["fare_product_id"]; tab["Second class" if "second" in p else "First class" if "first" in p else "AC local"][(sid.get((f, r["from_area_id"][5:])), sid.get((f, r["to_area_id"][5:])))] = price[p]
            for k in ("Second class", "First class", "AC local"): fares.append((k, 1 if k == "AC local" else 0, tab[k]))
        else:
            fa = {r["fare_id"]: (round(float(r["price"])), r.get("agency_id", "")) for r in rows(f, "fare_attributes.txt")}; zone = collections.defaultdict(list)
            for s in used: zone[stops[s].get("zone_id") or s].append(sid[(f, s)])
            tab = collections.defaultdict(dict)
            for r in rows(f, "fare_rules.txt"):
                if not r.get("origin_id") or not r.get("destination_id"): continue
                p, ag = fa[r["fare_id"]]
                for a in zone[r["origin_id"]]:
                    for b in zone[r["destination_id"]]: tab[ag][(a, b)] = min(p, tab[ag].get((a, b), 9999))
            for k, v in tab.items(): fares.append(("Token", 2, v))
    # drop links an express train makes over stations that slower trains stop at
    g = collections.defaultdict(set)
    for (a, b) in links: g[a].add(b); g[b].add(a)
    import heapq
    def other(a, b, lim):
        q, c = [(0, a)], {a: 0}
        while q:
            d, x = heapq.heappop(q)
            if x == b: return d
            for y in g[x]:
                if (x, y) in ((a, b), (b, a)): continue
                e = d + links[(min(x, y), max(x, y))]["n"]
                if e < lim and e < c.get(y, 1e18): c[y] = e; heapq.heappush(q, (e, y))
        return None
    for (a, b) in sorted(links, key=lambda e: -links[e]["n"]):
        w = links[(a, b)]
        if other(a, b, w["n"] * 1.12 + 250) is not None: g[a].discard(b); g[b].discard(a); w["x"] = 1
    # a line stopped being marked on the pieces its fast trains skip: walk it over them
    def way(a, b):
        q, c, fr = [(0, a)], {a: 0}, {}
        while q:
            d, x = heapq.heappop(q)
            if x == b: break
            for y in g[x]:
                e = d + links[(min(x, y), max(x, y))]["n"]
                if e < c.get(y, 1e18): c[y] = e; fr[y] = x; heapq.heappush(q, (e, y))
        o = [b]
        while o[-1] != a: o.append(fr[o[-1]])
        return o
    for (a, b), w in list(links.items()):
        if w.get("x"):
            o = way(a, b)
            for x, y in zip(o, o[1:]): links[(min(x, y), max(x, y))]["l"] |= w["l"]
    links = {k: v for k, v in links.items() if not v.get("x")}
    out = bytearray(b"NTR2")
    def text(s): b = s.encode(); assert len(b) < 256; out.append(len(b)); out.extend(b)
    def pt(p): out.extend(struct.pack(">ii", round(p[0] * 1e6), round(p[1] * 1e6)))
    text(city); out.append(len(lines))
    for n, c, k in lines: text(n); out.extend(bytes.fromhex(c or "555555")); out.append(k)
    out += struct.pack(">H", len(st))
    for i in range(len(st)): text(st[i][0]); pt(st[i][1:3]); out.append(st[i][3])
    out += struct.pack(">H", len(links)); npt = 0
    for (a, b), w in sorted(links.items()):
        q = thin(w["g"], 9)
        while len(q) > 255: q = thin(q, 25)
        out += struct.pack(">HHIB", a, b, sum(1 << i for i in w["l"]), len(q)); npt += len(q)
        for p in q: pt(p)
    pats = sorted({t[4:6] for t in trips}); px = {p: i for i, p in enumerate(pats)}
    out += struct.pack(">H", len(pats))
    for ids, pat in pats:
        out.append(len(ids)); prev = 0
        for i, (a, b) in zip(ids, pat): assert 0 <= a - prev < 90 and 0 <= b - a < 90, (city, pat); out += struct.pack(">HBB", i, a - prev, b - a); prev = b
    trips = sorted(set(trips), key=lambda t: (t[0], t[1], t[2], px[t[4:6]], t[6], t[3]))
    out += struct.pack(">I", len(trips))
    for li, d, fl, num, ids, pat, start in trips: out += struct.pack(">BBBHH", li, d, fl, px[(ids, pat)], start); text(num)
    out.append(len(fares))
    for name, kind, tab in fares:
        z = sorted({a for e in tab for a in e if a is not None}); zi = {s: i for i, s in enumerate(z)}; prices = sorted(set(tab.values())); assert len(prices) < 255
        text(name); out.append(kind); out += struct.pack(">H", len(z))
        for s in z: out += struct.pack(">H", s)
        out.append(len(prices))
        for p in prices: out += struct.pack(">H", p)
        m = bytearray([255]) * (len(z) ** 2)
        for (a, b), p in tab.items():
            if a is not None and b is not None: m[zi[a] * len(z) + zi[b]] = prices.index(p)
        out += m
    g = gzip.compress(bytes(out), 9, mtime=0); fn = city.split()[0].lower() + ".bin"; open(os.path.join(OUT, fn), "wb").write(g)
    la = [s[1] for s in st.values()]; lo = [s[2] for s in st.values()]
    print(f"{city:10} {len(lines)} lines {len(st)} stations {len(links)} links {npt} points {len(pats)} patterns {len(trips)} trips {len(fares)} fares -> {len(g)}")
    return {"name": city, "file": fn, "s": round(min(la), 3), "w": round(min(lo), 3), "n": round(max(la), 3), "e": round(max(lo), 3), "lines": len(lines), "stations": len({s[0] for s in st.values()})}
if __name__ == "__main__":
    idx = [pack(c, f) for c, f in CITIES if len(sys.argv) < 4 or sys.argv[3] in c]
    print('times mended in trains', *fixed)
    if len(sys.argv) < 4: json.dump(idx, open(os.path.join(OUT, "index.json"), "w"), separators=(",", ":"))
