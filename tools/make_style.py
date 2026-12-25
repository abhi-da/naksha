"""Writes the light and dark map styles (OpenMapTiles schema, served by OpenFreeMap)."""
import json, os
OUT = os.path.join(os.path.dirname(__file__), "../app/src/main/assets/map")

LIGHT = dict(
    ground="#eff1ef", built="#e8eae7", industry="#e4e6e6", civic="#ebe8ee", beach="#f0ead4", ice="#f7fafb",
    water="#b9d3e2", waterline="#a9c7d9", park="#d3e6cd", wood="#c6dcbf", grass="#dcead5", pitch="#c9e0c4", farm="#ebefe2", cemetery="#d6e0d1",
    building="#e3e5e2", buildingline="#d3d7d3", block="#dadedb", aeroway="#dfe2e6",
    minor="#ffffff", minorcase="#dde0dc", major="#ffffff", majorcase="#cfd4cf", trunk="#fbe7b4", trunkcase="#e3c98a", motor="#f8d88a", motorcase="#dcb75c",
    path="#c3a98c", steps="#b99c7c", rail="#b3b8b5", ferry="#7fa9c2", border="#9aa19d", border2="#b9bfbb", tunnel="#f3f5f3",
    label="#27302c", label2="#59645f", label3="#7b8681", halo="#f4f6f4", waterlabel="#3f7291", parklabel="#38703a", roadlabel="#4a5550", shield="#ffffff", shieldline="#9aa39e",
    food="#b4541a", shop="#94640a", move="#2a5fa5", care="#0f7a72", learn="#6a5530", sight="#7a4a9c", stay="#a63d7b", green="#38703a", service="#5b6763",
    arrow="#a7aeaa", shade="#4a5a52", light="#ffffff", route="#161b19", routecase="#ffffff", routealt="#97a29c")
DARK = dict(
    ground="#141817", built="#181d1c", industry="#1a1f20", civic="#1c1b22", beach="#25231a", ice="#222829",
    water="#0d2836", waterline="#143547", park="#17291d", wood="#15261b", grass="#19261d", pitch="#1c3223", farm="#171d18", cemetery="#1a261f",
    building="#1c2221", buildingline="#272e2d", block="#262d2c", aeroway="#23292d",
    minor="#353e3c", minorcase="#141817", major="#47524f", majorcase="#141817", trunk="#5a4e2c", trunkcase="#141817", motor="#6f5d2c", motorcase="#141817",
    path="#5b4c3b", steps="#6a5844", rail="#3f4846", ferry="#2f5a72", border="#67716d", border2="#46504c", tunnel="#1f2524",
    label="#e2e8e5", label2="#a6b1ac", label3="#7f8b86", halo="#141817", waterlabel="#6ba3c2", parklabel="#7fb07f", roadlabel="#b4bfba", shield="#232a28", shieldline="#59645f",
    food="#e79a62", shop="#d9ab52", move="#82b0ec", care="#5cc4ba", learn="#c5ab7c", sight="#c49be0", stay="#e48fbf", green="#83bd83", service="#9aa7a2",
    arrow="#59645f", shade="#000000", light="#3a4a43", route="#f3f7f5", routecase="#0b0e0d", routealt="#66726d")

NAME = ["coalesce", ["get", "name:en"], ["get", "name_en"], ["get", "name:latin"], ["get", "name"]]
NAMED = ["any", ["has", "name"], ["has", "name:latin"]]
MED, SEMI, ITAL = ["Barlow Medium"], ["Barlow SemiBold"], ["Barlow Italic"]

GROUPS = {   # colour group: classes of the "poi" layer
    "food": "restaurant fast_food cafe bar beer ice_cream bakery".split(),
    "shop": "grocery shop clothing_store alcohol_shop hairdresser jewelry_store music butcher florist gift furniture".split(),
    "move": "bus railway airport harbor ferry_terminal fuel parking car bicycle bicycle_rental aerialway entrance".split(),
    "care": "hospital pharmacy doctors dentist veterinary clinic".split(),
    "learn": "school college library kindergarten".split(),
    "sight": "museum art_gallery attraction castle monument theatre cinema place_of_worship zoo stadium information aquarium".split(),
    "stay": "lodging campsite".split(),
    "green": "park garden playground swimming golf pitch cemetery picnic_site dog_park basin sports_centre".split(),
}
ICONS = {    # icon: classes that use it
    "fork": ["restaurant"], "burger": ["fast_food"], "cup": ["cafe"], "wine": ["bar"], "beer": ["beer"], "ice": ["ice_cream"], "bread": ["bakery"],
    "cart": ["grocery"], "shirt": ["clothing_store"], "scissors": ["hairdresser"],
    "bus": ["bus"], "train": ["railway"], "plane": ["airport"], "boat": ["harbor", "ferry_terminal"], "fuel": ["fuel"], "parking": ["parking"], "car": ["car"], "bike": ["bicycle", "bicycle_rental"],
    "hospital": ["hospital", "clinic"], "pill": ["pharmacy"], "doctor": ["doctors", "dentist"], "paw": ["veterinary", "zoo", "dog_park"],
    "school": ["school", "college", "kindergarten"], "book": ["library"],
    "museum": ["museum"], "palette": ["art_gallery"], "castle": ["castle", "monument"], "mask": ["theatre"], "film": ["cinema"], "pray": ["place_of_worship"], "stadium": ["stadium", "pitch", "sports_centre"], "camera": ["attraction"], "info": ["information"],
    "bed": ["lodging"], "tent": ["campsite"], "tree": ["park", "garden"], "play": ["playground"], "swim": ["swimming"], "golf": ["golf"], "flower": ["florist", "cemetery"],
    "bank": ["bank"], "mail": ["post"], "police": ["police"], "fire": ["fire_station"], "town": ["town_hall"], "toilet": ["toilets"], "drop": ["drinking_water"], "wash": ["laundry"], "office": ["office"],
}

def z(*stops, base=1.0):
    e = ["interpolate", ["exponential", base], ["zoom"]]
    for a, b in stops: e += [a, b]
    return e

def style(c, dark):
    L = []
    def add(id, type, src=None, paint=None, layout=None, filter=None, min=None, max=None, source="map"):
        l = dict(id=id, type=type)
        if src: l["source"] = source; l["source-layer"] = src
        elif type not in ("background",): l["source"] = source
        if min is not None: l["minzoom"] = min
        if max is not None: l["maxzoom"] = max
        if filter: l["filter"] = filter
        if layout: l["layout"] = layout
        if paint: l["paint"] = paint
        L.append(l)
    cls = lambda *k: ["match", ["get", "class"], list(k), True, False]
    rnd = {"line-cap": "round", "line-join": "round"}

    add("ground", "background", paint={"background-color": c["ground"]})
    add("landuse-built", "fill", "landuse", {"fill-color": c["built"], "fill-opacity": z((8, .9), (15, .5))}, filter=cls("residential", "suburb", "neighbourhood"))
    add("landuse-industry", "fill", "landuse", {"fill-color": c["industry"]}, filter=cls("industrial", "commercial", "retail", "railway", "garages"))
    add("landuse-civic", "fill", "landuse", {"fill-color": c["civic"]}, filter=cls("school", "university", "college", "kindergarten", "hospital", "library", "stadium", "military"))
    add("cover", "fill", "landcover", {"fill-antialias": False, "fill-color": ["match", ["get", "class"], "wood", c["wood"], "grass", c["grass"], "farmland", c["farm"], "ice", c["ice"], "sand", c["beach"], "wetland", c["grass"], c["ground"]],
        "fill-opacity": z((5, .6), (12, .9))})
    add("parkland", "fill", "park", {"fill-color": c["park"], "fill-opacity": z((6, .5), (12, .7))}, filter=["!=", ["geometry-type"], "Point"])
    add("park-city", "fill", "landcover", {"fill-color": c["park"]}, filter=["match", ["get", "subclass"], ["park", "garden", "village_green", "recreation_ground", "golf_course"], True, False])
    add("landuse-cemetery", "fill", "landuse", {"fill-color": c["cemetery"]}, filter=cls("cemetery"))
    add("landuse-pitch", "fill", "landuse", {"fill-color": c["pitch"]}, filter=cls("pitch", "track", "playground"))
    add("relief", "raster", None, {"raster-opacity": z((5, .9), (13, .82), (17, .6)), "raster-fade-duration": 120}, {"visibility": "none"}, source="relief", min=5)
    add("water", "fill", "water", {"fill-color": c["water"]}, filter=["!=", ["get", "brunnel"], "tunnel"])
    add("waterway", "line", "waterway", {"line-color": c["water"], "line-width": z((9, .6), (14, 2), (18, 9), base=1.4)}, rnd, filter=["!=", ["get", "brunnel"], "tunnel"])
    big = ["==", ["get", "big"], True]
    line = "#C9A98A" if c is DARK else "#8A5A33"
    add("contour", "line", "contour", {"line-color": line, "line-opacity": ["case", big, .75, .42], "line-width": ["case", big, 1.25, .7]}, {**rnd, "visibility": "none"}, source="contour", min=9.5)
    add("satellite", "raster", None, {"raster-fade-duration": 150}, {"visibility": "none"}, source="satellite")
    add("runway-area", "fill", "aeroway", {"fill-color": c["aeroway"]}, filter=["==", ["geometry-type"], "Polygon"], min=11)
    add("runway", "line", "aeroway", {"line-color": c["aeroway"], "line-width": z((11, 2), (17, 46), base=1.5)}, filter=["all", ["==", ["geometry-type"], "LineString"], cls("runway")], min=11)
    add("taxiway", "line", "aeroway", {"line-color": c["aeroway"], "line-width": z((12, .6), (17, 16), base=1.5)}, filter=["all", ["==", ["geometry-type"], "LineString"], cls("taxiway")], min=12)
    add("building", "fill", "building", {"fill-color": c["building"], "fill-outline-color": c["buildingline"], "fill-opacity": z((13, 0), (14.2, 1))}, min=13)

    # roads -----------------------------------------------------------------
    W = dict(
        path=z((13.5, .8), (16, 1.4), (20, 5), base=1.3), service=z((13.5, .5), (15, 1.8), (18, 9), (20, 26), base=1.5),
        minor=z((12, .5), (13.5, 1.6), (15, 4), (18, 17), (20, 56), base=1.5), tertiary=z((10, .5), (12.5, 1.9), (15, 6.5), (18, 21), (20, 64), base=1.5),
        secondary=z((8, .5), (12, 2.4), (15, 8), (18, 24), (20, 72), base=1.5), primary=z((7, .6), (12, 3), (15, 9), (18, 27), (20, 80), base=1.5),
        trunk=z((5, .7), (12, 3.4), (15, 9.5), (18, 28), (20, 84), base=1.5), motorway=z((4.5, .7), (8, 1.7), (12, 4), (15, 10.5), (18, 30), (20, 88), base=1.5),
        ramp=z((11, .8), (13, 2), (15, 5), (18, 18), (20, 54), base=1.5))
    def wider(e, by):          # casing: the same curve, a little wider
        out = e[:3]
        for i in range(3, len(e), 2): out += [e[i], round(e[i + 1] + by * (1 if e[i] >= 13 else .7), 2)]
        return out
    def fill(k): return c["motor"] if k in ("motorway",) else c["trunk"] if k == "trunk" else c["major"] if k in ("primary", "secondary", "tertiary") else c["minor"]
    def case(k): return c["motorcase"] if k == "motorway" else c["trunkcase"] if k == "trunk" else c["majorcase"] if k in ("primary", "secondary", "tertiary") else c["minorcase"]
    order = ["service", "minor", "tertiary", "secondary", "primary", "trunk", "motorway"]
    start = dict(service=13.5, minor=12, tertiary=10, secondary=8, primary=7, trunk=5, motorway=4.5)
    def sel(k, br, ramp=False):
        f = ["all", ["==", ["geometry-type"], "LineString"], ["==", ["get", "class"], k], ["==", ["coalesce", ["get", "ramp"], 0], 1 if ramp else 0]]
        if br == "tunnel": f.append(["==", ["get", "brunnel"], "tunnel"])
        elif br == "bridge": f.append(["==", ["get", "brunnel"], "bridge"])
        else: f.append(["!", ["match", ["get", "brunnel"], ["tunnel", "bridge"], True, False]])
        return f
    add("pedestrian-area", "fill", "transportation", {"fill-color": c["minor"], "fill-opacity": .7}, filter=["==", ["geometry-type"], "Polygon"], min=13)
    add("ferry", "line", "transportation", {"line-color": c["ferry"], "line-width": 1.2, "line-dasharray": [4, 3]}, filter=cls("ferry"), min=7)
    for br in ("tunnel", "road", "bridge"):
        op = .55 if br == "tunnel" else 1
        if br != "bridge":
            for k in ("path", "steps"):
                f = ["all", cls("path"), ["==" if k == "steps" else "!=", ["get", "subclass"], "steps"], ["==", ["geometry-type"], "LineString"], ["==" if br == "tunnel" else "!=", ["get", "brunnel"], "tunnel"]]
                add(f"{br}-{k}", "line", "transportation", {"line-color": c[k], "line-width": W["path"], "line-opacity": op, "line-dasharray": [1, 1] if k == "steps" else [3, 1.4]}, filter=f, min=14)
        for k in ("primary", "trunk", "motorway"):
            add(f"{br}-{k}-ramp-case", "line", "transportation", {"line-color": case(k), "line-width": wider(W["ramp"], 1.6), "line-opacity": op}, rnd if br == "road" else {"line-join": "round"}, sel(k, br, True), 12)
        for k in order:
            add(f"{br}-{k}-case", "line", "transportation", {"line-color": case(k), "line-width": wider(W[k], 1.6), "line-opacity": op if k != "service" else z((14, 0), (15, op))}, rnd if br == "road" else {"line-join": "round"}, sel(k, br), max(start[k], 6))
        for k in ("primary", "trunk", "motorway"):
            add(f"{br}-{k}-ramp", "line", "transportation", {"line-color": fill(k), "line-width": W["ramp"], "line-opacity": op}, rnd, sel(k, br, True), 11)
        for k in order:
            add(f"{br}-{k}", "line", "transportation", {"line-color": c["tunnel"] if br == "tunnel" else fill(k), "line-width": W[k]}, rnd, sel(k, br), start[k])
    add("rail", "line", "transportation", {"line-color": c["rail"], "line-width": z((9, .5), (14, 1.4), (18, 3.4), base=1.3)}, filter=["all", cls("rail", "transit"), ["!=", ["get", "brunnel"], "tunnel"], ["!=", ["get", "service"], "yard"]], min=9)
    add("rail-ties", "line", "transportation", {"line-color": c["rail"], "line-width": z((14, 4), (18, 9), base=1.3), "line-dasharray": [.18, 2.4]}, filter=["all", cls("rail"), ["!=", ["get", "brunnel"], "tunnel"], ["!", ["has", "service"]]], min=14)
    add("rail-under", "line", "transportation", {"line-color": c["rail"], "line-width": 1.2, "line-opacity": .55, "line-dasharray": [3, 3]}, filter=["all", cls("rail", "transit"), ["==", ["get", "brunnel"], "tunnel"]], min=12)
    add("oneway", "symbol", "transportation", {"icon-color": c["arrow"]}, {"symbol-placement": "line", "symbol-spacing": 140, "icon-image": "arrow", "icon-size": z((15.5, .5), (19, .95)), "icon-rotation-alignment": "map",
        "icon-rotate": ["match", ["get", "oneway"], -1, 180, 0]}, filter=["all", ["match", ["get", "oneway"], [1, -1], True, False], ["match", ["get", "class"], ["motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service"], True, False]], min=15.5)
    add("border-state", "line", "boundary", {"line-color": c["border2"], "line-width": z((4, .5), (10, 1.6)), "line-dasharray": [3, 2]}, rnd, ["all", ["==", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]], 3)
    add("border-country", "line", "boundary", {"line-color": c["border"], "line-width": z((2, .7), (10, 2.4))}, rnd, ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1], ["!=", ["get", "disputed"], 1]])
    add("border-disputed", "line", "boundary", {"line-color": c["border"], "line-width": z((2, .7), (10, 2.2)), "line-dasharray": [2, 2]}, None, ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1], ["==", ["get", "disputed"], 1]])
    add("building-3d", "fill-extrusion", "building", {"fill-extrusion-color": c["block"], "fill-extrusion-height": z((15, 0), (15.6, ["coalesce", ["get", "render_height"], 6])), "fill-extrusion-base": z((15, 0), (15.6, ["coalesce", ["get", "render_min_height"], 0])),
        "fill-extrusion-opacity": .72, "fill-extrusion-vertical-gradient": True}, min=15, filter=["!=", ["get", "hide_3d"], True])

    # metro and local trains, filled in by the app; lines that share a track lie side by side
    tw = z((8, 1.6), (11, 3), (14, 4.4), (18, 7), base=1.2)
    side = ["interpolate", ["linear"], ["zoom"]] + [v for zz, w in ((8, 1.7), (11, 3.2), (14, 4.8), (18, 7.5)) for v in (zz, ["*", ["get", "o"], w])]
    for id, p in (("transit-case", {"line-color": c["halo"], "line-width": wider(tw, 1.6), "line-offset": side, "line-opacity": .9}), ("transit-line", {"line-color": ["get", "c"], "line-width": tw, "line-offset": side})):
        L.append(dict(id=id, type="line", source="transit", minzoom=8, filter=["==", ["geometry-type"], "LineString"], layout=rnd, paint=p))
    # the way, filled in by the app -------------------------------------------
    on, alt = ["==", ["get", "on"], 1], ["==", ["get", "on"], 0]
    rw = z((8, 4), (13, 5.5), (16, 8), (19, 16), base=1.3)
    walk = ["==", ["get", "walk"], 1]
    def way(id, f, paint, layout=rnd): L.append(dict(id=id, type="line", source="route", filter=f, layout=layout, paint=paint))
    way("route-alt-case", alt, {"line-color": c["routecase"], "line-width": wider(rw, 3)})
    way("route-alt", alt, {"line-color": c["routealt"], "line-width": rw})
    way("route-case", ["all", on, ["!", walk]], {"line-color": c["routecase"], "line-width": wider(rw, 3.4)})
    way("route-line", ["all", on, ["!", walk]], {"line-color": ["case", ["has", "c"], ["get", "c"], c["route"]], "line-width": rw})
    way("route-walk-case", ["all", on, walk], {"line-color": c["routecase"], "line-width": wider(rw, 3), "line-dasharray": [0, 1.35]})
    way("route-walk", ["all", on, walk], {"line-color": c["route"], "line-width": rw, "line-dasharray": [0, 1.75]})
    # labels ----------------------------------------------------------------
    halo = {"text-halo-color": c["halo"], "text-halo-width": 1.5}
    add("waterway-name", "symbol", "waterway", {"text-color": c["waterlabel"], **halo}, {"symbol-placement": "line", "text-field": NAME, "text-font": ITAL, "text-size": 13, "symbol-spacing": 420, "text-letter-spacing": .04}, NAMED, 13)
    add("housenumber", "symbol", "housenumber", {"text-color": c["label3"], "text-halo-color": c["halo"], "text-halo-width": 1}, {"text-field": ["get", "housenumber"], "text-font": MED, "text-size": 11}, min=17)
    add("road-name", "symbol", "transportation_name", {"text-color": c["roadlabel"], **halo, "text-halo-width": 1.8}, {"symbol-placement": "line", "text-field": NAME, "text-font": MED, "symbol-spacing": 320, "text-max-angle": 32,
        "text-size": z((13, 12), (18, 15.5)), "text-pitch-alignment": "viewport"}, ["all", NAMED, ["!", cls("path", "ferry", "rail")]], 13)
    add("contour-height", "symbol", "contour", {"text-color": line, **halo}, {"visibility": "none", "symbol-placement": "line", "symbol-spacing": 320, "text-field": ["concat", ["to-string", ["get", "ele"]], " m"], "text-font": MED, "text-size": 11.5}, big, 11.5, source="contour")
    add("path-name", "symbol", "transportation_name", {"text-color": c["path"], **halo}, {"symbol-placement": "line", "text-field": NAME, "text-font": MED, "text-size": 12}, ["all", NAMED, cls("path")], 15.5)
    add("road-ref", "symbol", "transportation_name", {"text-color": c["label2"]}, {"symbol-placement": "point" if False else "line", "symbol-spacing": 420, "text-field": ["get", "ref"], "text-font": SEMI, "text-size": 11.5, "icon-image": "shield",
        "icon-text-fit": "both", "icon-text-fit-padding": [2, 5, 2, 5], "text-rotation-alignment": "viewport", "icon-rotation-alignment": "viewport"}, ["all", ["has", "ref"], ["<=", ["get", "ref_length"], 7], cls("motorway", "trunk", "primary", "secondary")], 8.5)
    known = sorted({k for v in ICONS.values() for k in v})
    colour = ["match", ["get", "class"]]
    for g, ks in GROUPS.items(): colour += [ks, c[g]]
    colour += [c["service"]]
    icon = ["match", ["get", "class"]]
    for i, ks in ICONS.items(): icon += [ks, i]
    icon = ["case", ["match", ["get", "subclass"], ["subway", "station", "halt", "tram_stop", "light_rail"], True, False], "train", icon + ["dot"]]
    def poi(id, f, mn, mx=None, size=13):
        add(id, "symbol", "poi", {"text-color": colour, "icon-color": colour, "icon-halo-color": c["halo"], "icon-halo-width": 1.4, **halo}, {"icon-image": icon, "icon-size": z((14, .82), (18, 1.05)), "text-field": NAME, "text-font": MED,
            "text-size": size, "text-anchor": "top", "text-offset": [0, .82], "text-optional": True, "text-max-width": 8, "text-line-height": 1.1, "text-padding": 4, "icon-padding": 3,
            "symbol-sort-key": ["to-number", ["get", "rank"]]}, f, mn, mx)
    station = ["match", ["get", "class"], ["railway", "airport"], True, False]
    poi("poi-rest", ["all", ["!", station], [">", ["get", "rank"], 24]], 17)
    poi("poi-more", ["all", ["!", station], [">", ["get", "rank"], 9], ["<=", ["get", "rank"], 24]], 16)
    poi("poi-main", ["all", ["!", station], ["<=", ["get", "rank"], 9], ["!=", ["get", "class"], "bus"]], 14.4)
    poi("poi-bus", ["all", ["==", ["get", "class"], "bus"], ["<=", ["get", "rank"], 9]], 16.2)
    poi("poi-station", station, 12.5, size=13.5)
    add("water-name", "symbol", "water_name", {"text-color": c["waterlabel"], "text-halo-color": c["water"], "text-halo-width": 1}, {"text-field": NAME, "text-font": ITAL, "text-size": z((2, 13), (12, 15)), "text-max-width": 7, "text-letter-spacing": .06,
        "symbol-placement": "point"}, ["!=", ["geometry-type"], "LineString"])
    add("water-name-line", "symbol", "water_name", {"text-color": c["waterlabel"], "text-halo-color": c["water"], "text-halo-width": 1}, {"text-field": NAME, "text-font": ITAL, "text-size": 14, "symbol-placement": "line", "text-letter-spacing": .1}, ["==", ["geometry-type"], "LineString"])
    add("park-name", "symbol", "park", {"text-color": c["parklabel"], **halo}, {"text-field": NAME, "text-font": MED, "text-size": 13, "text-max-width": 8}, ["==", ["geometry-type"], "Point"], 9)
    add("airport-name", "symbol", "aerodrome_label", {"text-color": c["move"], "icon-color": c["move"], "icon-halo-color": c["halo"], "icon-halo-width": 1.4, **halo}, {"icon-image": "plane", "text-field": NAME, "text-font": MED, "text-size": 13, "text-anchor": "top", "text-offset": [0, .85], "text-max-width": 9, "text-optional": True}, None, 9.5)
    add("place-hood", "symbol", "place", {"text-color": c["label2"], **halo}, {"text-field": NAME, "text-font": MED, "text-size": z((12, 12.5), (15, 15)), "text-max-width": 7, "text-letter-spacing": .02, "symbol-sort-key": ["to-number", ["get", "rank"]]},
        cls("suburb", "quarter", "neighbourhood", "isolated_dwelling", "island"), 11.5, 16)
    add("place-village", "symbol", "place", {"text-color": c["label"], **halo}, {"text-field": NAME, "text-font": MED, "text-size": z((9, 12), (14, 17)), "text-max-width": 7}, cls("village", "hamlet"), 9, 15.5)
    add("place-town", "symbol", "place", {"text-color": c["label"], **halo}, {"text-field": NAME, "text-font": MED, "text-size": z((6, 12), (10, 15), (14, 20)), "text-max-width": 7, "symbol-sort-key": ["to-number", ["get", "rank"]]}, cls("town"), 6.5, 15)
    add("place-state", "symbol", "place", {"text-color": c["label3"], **halo}, {"text-field": NAME, "text-font": MED, "text-size": z((4, 11), (8, 15)), "text-letter-spacing": .1, "text-max-width": 7}, ["all", cls("state", "province"), ["<=", ["get", "rank"], 6]], 4, 8.5)
    add("place-city", "symbol", "place", {"text-color": c["label"], **halo}, {"text-field": NAME, "text-font": SEMI, "text-size": ["interpolate", ["linear"], ["zoom"], 4, ["case", ["<=", ["get", "rank"], 4], 14, 11.5], 8, ["case", ["<=", ["get", "rank"], 6], 19, 15], 13, 25],
        "text-max-width": 7, "symbol-sort-key": ["to-number", ["get", "rank"]]}, cls("city"), 3.5, 14.5)
    add("place-country", "symbol", "place", {"text-color": c["label"], **halo}, {"text-field": NAME, "text-font": SEMI, "text-size": z((1.5, 10), (5, 17)), "text-max-width": 6, "text-letter-spacing": .04, "symbol-sort-key": ["to-number", ["get", "rank"]]}, cls("country"), 1.5, 7.5)
    dot = ["==", ["geometry-type"], "Point"]
    L.append(dict(id="transit-stop", type="circle", source="transit", minzoom=10.5, filter=dot, paint={"circle-radius": z((10.5, 2), (13, 3.6), (17, 6)), "circle-color": c["halo"], "circle-stroke-width": z((10.5, 1.2), (13, 2.2), (17, 3)), "circle-stroke-color": ["get", "c"]}))
    L.append(dict(id="transit-name", type="symbol", source="transit", minzoom=11.5, filter=dot, layout={"text-field": ["get", "name"], "text-font": SEMI, "text-size": z((11.5, 11.5), (15, 14)), "text-anchor": "left", "text-offset": [.75, 0], "text-max-width": 9, "text-justify": "left", "symbol-sort-key": ["get", "n"]}, paint={"text-color": c["label"], "text-halo-color": c["halo"], "text-halo-width": 1.8}))
    L.append(dict(id="route-end", type="circle", source="route", filter=["==", ["geometry-type"], "Point"], paint={"circle-radius": 6, "circle-color": c["routecase"], "circle-stroke-width": 3.5, "circle-stroke-color": c["route"]}))
    me = lambda k: ["==", ["get", "k"], k]
    L.append(dict(id="me-area", type="fill", source="me", filter=me("area"), paint={"fill-color": "#d92d20", "fill-opacity": .1}))
    L.append(dict(id="me-cone", type="symbol", source="me", filter=me("cone"), layout={"icon-image": "me-cone", "icon-rotate": ["get", "b"], "icon-rotation-alignment": "map", "icon-pitch-alignment": "map", "icon-allow-overlap": True, "icon-ignore-placement": True}))
    L.append(dict(id="me-ring", type="circle", source="me", filter=me("dot"), paint={"circle-radius": 11.5, "circle-color": "#ffffff", "circle-stroke-width": 1.5, "circle-stroke-color": "#000000", "circle-stroke-opacity": .14}))
    L.append(dict(id="me-dot", type="circle", source="me", filter=me("dot"), paint={"circle-radius": 7.5, "circle-color": "#d92d20"}))
    L.append(dict(id="me-arrow", type="symbol", source="me", filter=me("arrow"), layout={"icon-image": "me-arrow", "icon-rotate": ["get", "b"], "icon-rotation-alignment": "map", "icon-allow-overlap": True, "icon-ignore-placement": True}))
    L.append(dict(id="pins", type="symbol", source="pins", filter=["==", ["get", "on"], 0], layout={"icon-image": ["get", "icon"], "icon-allow-overlap": True, "icon-ignore-placement": True, "text-field": ["step", ["zoom"], "", 13.5, ["get", "name"]], "text-font": SEMI, "text-size": 13,
        "text-anchor": "top", "text-offset": [0, .95], "text-optional": True, "text-max-width": 8, "symbol-sort-key": ["get", "order"]}, paint={"text-color": c["label"], "text-halo-color": c["halo"], "text-halo-width": 1.8}))
    L.append(dict(id="pin-on", type="symbol", source="pins", filter=["==", ["get", "on"], 1], layout={"icon-image": "pin", "icon-anchor": "bottom", "icon-offset": [0, 3], "icon-allow-overlap": True, "icon-ignore-placement": True, "text-field": ["get", "name"], "text-font": SEMI,
        "text-size": 14.5, "text-anchor": "top", "text-offset": [0, .35], "text-optional": True, "text-max-width": 9}, paint={"text-color": c["label"], "text-halo-color": c["halo"], "text-halo-width": 2}))
    rng = ["U+0900-097F", "U+200C-200D", "U+25CC-25CC"]
    faces = {"Barlow Medium": "Medium", "Barlow Italic": "Medium", "Barlow SemiBold": "SemiBold"}
    return {
        "version": 8, "name": "Naksha " + ("dark" if dark else "light"),
        "sprite": "asset://map/sprite-" + ("dark" if dark else "light"),
        "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
        "font-faces": {k: [{"url": f"asset://fonts/Devanagari-{v}.ttf", "unicode-range": rng}] for k, v in faces.items()},
        "sources": {
            "map": {"type": "vector", "url": "https://tiles.openfreemap.org/planet"},
            "relief": {"type": "raster", "tiles": ["https://relief.naksha.invalid/%s/{z}/{x}/{y}.webp" % ("dark" if dark else "light")], "tileSize": 256, "minzoom": 4, "maxzoom": 13},
            "contour": {"type": "vector", "tiles": ["https://contour.naksha.invalid/{z}/{x}/{y}.pbf"], "minzoom": 9, "maxzoom": 13},
            "satellite": {"type": "raster", "tiles": ["https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg"], "tileSize": 256, "maxzoom": 14},
            "route": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}},
            "transit": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}},
            "me": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}},
            "pins": {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}},
        }, "layers": L}

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for n, c, d in (("light", LIGHT, False), ("dark", DARK, True)):
        s = style(c, d); json.dump(s, open(f"{OUT}/{n}.json", "w"), separators=(",", ":"))
        print(n, len(s["layers"]), "layers")
