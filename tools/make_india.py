"""Packs the long-distance trains of "Trains at a Glance 2026" (Railway Board), as read by github.com/shubhamyadav8901/railways-mcp (Apache 2.0).

usage: make_india.py tag2026.json.gz datameet2016.json.gz
Stations without a code get a position from the CC0 datameet list, but only when the name matches and it lies near the train's other stops.
"""
import gzip, json, math, os, re, struct, sys, collections
d, m = (json.load(gzip.open(f)) for f in sys.argv[1:3])
def dist(a, b): return math.hypot((a[0] - b[0]) * 110.574, (a[1] - b[1]) * 111.32 * math.cos(math.radians(a[0])))
def norm(s): return re.sub(r"\b(jn|junction|city|cantt|road|rd|dham|new)\b|[^a-z]", "", s.lower())
old = collections.defaultdict(list)
for c, n, *_, y, x in m["stations"]:
    if y: old[norm(n)].append((y, x))
ALIAS = {"Virngana Laxmibai Jhansi": "JHANSI", "Lucknow/ Lucknow Jn.": "LUCKNOW", "Lucknow Lucknow Jn.": "LUCKNOW", "Hosapete": "HOSPET", "Balari": "BELLARY", "Paryagraj": "ALLAHABAD", "Dharashiv": "OSMANABAD", "Ahaliyanagar": "AHMADNAGAR", "Anakapale": "ANAKAPALLE", "Narsingpur": "NARSINGHPUR", "Ayodhya Dham": "AYODHYA", "Sirpur Khagaznagar": "SIRPUR KAGAZNGR", "Sidharth Nagar": "NAUGARH"}
FIX = {"SMVB": (12.9977, 77.6377), "SMVJ": (32.99, 74.93)}
st = {c: (n, (y, x) if y else FIX.get(c)) for c, n, _, _, y, x in d["stations"]}
ix, tab = {}, []
def add(code, name, at):
    k = (code, name if not code else "")
    if k not in ix: ix[k] = len(tab); tab.append([code or "", name, at])
    elif at and not tab[ix[k]][2]: tab[ix[k]][2] = at
    return ix[k]
D = "MON TUE WED THU FRI SAT SUN".split(); T = []; skipped = 0; placed = 0; blank = 0
for t in d["trains"]:
    pos = [st[s[0]][1] if s[0] in st else None for s in t["stops"]]; seq = []; prev = -1; ok = True
    for i, (c, n, a, b, day, _) in enumerate(t["stops"]):
        at = pos[i]
        if not c:
            near = [p for p in (next((q for q in reversed(pos[:i]) if q), None), next((q for q in pos[i + 1:] if q), None)) if p]
            c2 = [q for q in old.get(norm(ALIAS.get(n, n)), []) if near and min(dist(q, p) for p in near) < 260]
            if len(near) == 2: c2 = [q for q in c2 if sum(dist(q, p) for p in near) < dist(*near) * 1.5 + 60]
            if c2: at = min(c2, key=lambda q: sum(dist(q, p) for p in near)); placed += 1
            else: blank += 1
        def ab(x):
            global prev
            if not x: return 0xFFFF
            h, mi = map(int, x.split(":")); v = h * 60 + mi
            while v < prev: v += 1440
            prev = v; return v
        A, B = ab(a), ab(b)
        if day and i and (A if A != 0xFFFF else B) // 1440 + 1 != day: ok = False
        seq.append((add(c, st[c][0] if c in st else n, at), A, B))
    if not ok or prev > 60000: skipped += 1; continue
    v = t.get("valid"); w = [int(v[k].replace("-", "")) for k in ("from", "to")] if v else [0, 0]
    T.append((t["n"], t["name"], sum(1 << D.index(x) for x in t["days"] or []), 0 if t["stops"][0][4] is None else 1, w, seq))
out = bytearray(b"NIR1")
def text(s): b = s.encode()[:255]; out.append(len(b)); out.extend(b)
out += struct.pack(">H", len(tab))
for c, n, at in tab: text(c); text(n); out += struct.pack(">ii", *(round(v * 1e6) for v in (at or (0, 0))))
out += struct.pack(">H", len(T))
for n, nm, days, known, w, seq in sorted(T, key=lambda t: t[0]):
    text(n); text(nm); out += struct.pack(">BBHHB", days, known, *w, len(seq))
    for s, a, b in seq: out += struct.pack(">HHH", s, a, b)
p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/assets/transit/india.bin"); g = gzip.compress(bytes(out), 9, mtime=0); open(p, "wb").write(g)
print(len(tab), "stations,", sum(not t[2] for t in tab), "without a position;", len(T), "trains,", skipped, "left out;", placed, "stops placed by name,", blank, "not; ", len(g), "bytes")
