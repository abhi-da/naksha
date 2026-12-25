package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** The public servers this app asks, all run on OpenStreetMap data. The addresses can be changed in Settings. */
object Services {
    var photon = "https://photon.komoot.io"
    var nominatim = "https://nominatim.openstreetmap.org"
    var overpass = "https://overpass-api.de/api/interpreter"
    var valhalla = "https://valhalla1.openstreetmap.de"

    // Search -------------------------------------------------------------------------------------

    fun search(q: String, near: LL?, zoom: Double = 12.0): List<Place> {
        val bias = near?.let { "&lat=%.4f&lon=%.4f&zoom=%d&location_bias_scale=0.4".format(Locale.US, it.lat, it.lon, zoom.toInt().coerceIn(6, 16)) } ?: ""
        return photonPlaces(JSONObject(Http.text("$photon/api/?q=${Http.q(q)}&limit=15&lang=en$bias")))
    }

    fun reverse(p: LL): Place? = photonPlaces(JSONObject(Http.text("$photon/reverse?lat=%.6f&lon=%.6f&lang=en&limit=1".format(Locale.US, p.lat, p.lon)))).firstOrNull()

    fun photonPlaces(j: JSONObject): List<Place> {
        val seen = HashSet<String>()
        return (j.optJSONArray("features") ?: JSONArray()).objects().mapNotNull { f ->
            val p = f.optJSONObject("properties") ?: return@mapNotNull null
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val street = listOf(p.str("housenumber"), p.str("street")).filter { it.isNotEmpty() }.joinToString(" ")
            val name = p.str("name").ifEmpty { street }.ifEmpty { p.str("district") }.ifEmpty { p.str("city") }
            if (name.isEmpty()) return@mapNotNull null
            val address = listOf(street, p.str("locality"), p.str("district"), p.str("city"), p.str("state"), p.str("country")).filter { it.isNotEmpty() && it != name }.distinct()
                .let { a -> if (a.size > 3) a.dropLast(1) else a }.joinToString(", ")
            val e = p.optJSONArray("extent")
            val box = if (e != null && e.length() == 4) Box(minOf(e.getDouble(1), e.getDouble(3)), minOf(e.getDouble(0), e.getDouble(2)), maxOf(e.getDouble(1), e.getDouble(3)), maxOf(e.getDouble(0), e.getDouble(2))) else null
            val kind = when (p.str("osm_key")) { "highway" -> if (p.str("osm_value") == "bus_stop") "bus_stop" else "residential"; "railway" -> "station"; else -> p.str("osm_value").let { v -> if (v == "yes") p.str("osm_key") else v } }
            val at = LL(c.getDouble(1), c.getDouble(0))
            // The same shop is often mapped as a point and as a building, and long roads come in pieces.
            if (!seen.add(name.lowercase() + "|" + "%.2f,%.2f".format(Locale.US, at.lat, at.lon))) return@mapNotNull null
            Place(name, at, kind, address, p.str("osm_type").take(1) + p.str("osm_id"), box = box)
        }
    }

    // Details ------------------------------------------------------------------------------------

    /** Opening hours, phone and so on. One request for each place that is opened. */
    private val known = object : LinkedHashMap<String, String>(64, .75f, true) { override fun removeEldestEntry(e: Map.Entry<String, String>) = size > 200 }
    private var asked = 0L
    /** Nominatim is run on donations: never more than one request a second, and none twice. */
    @Synchronized private fun nominatim(url: String): String = known[url] ?: run {
        if (Http.stand == null) { val w = asked + 1100 - System.currentTimeMillis(); if (w in 1..1100) Thread.sleep(w) }
        asked = System.currentTimeMillis()
        Http.text(url).also { if (Http.stand == null) known[url] = it }
    }

    fun details(p: Place): Place {
        if (p.osm.length < 2) return p
        val a = JSONArray(nominatim("$nominatim/lookup?osm_ids=${p.osm}&format=jsonv2&extratags=1&addressdetails=1&namedetails=0&accept-language=en"))
        val j = a.optJSONObject(0) ?: return p
        val at = LL(j.optDouble("lat", 99.0), j.optDouble("lon", 0.0))
        if (!at.ok() || Geo.meters(at, p.at) > 1500 && p.box == null) return p
        val ad = j.optJSONObject("address")
        val address = if (ad == null) p.address else {
            val road = listOf(ad.str("house_number"), ad.str("road")).filter { it.isNotEmpty() }.joinToString(" ")
            listOf(road, ad.str("neighbourhood"), ad.str("suburb"), ad.str("city").ifEmpty { ad.str("town") }.ifEmpty { ad.str("village") }, ad.str("state") + (ad.str("postcode").let { if (it.isEmpty()) "" else " $it" }))
                .map { it.trim() }.filter { it.isNotEmpty() && it != p.name }.distinct().joinToString(", ").ifEmpty { p.address }
        }
        return p.copy(tags = p.tags + (j.optJSONObject("extratags")?.strings() ?: emptyMap()).filterValues { it.isNotEmpty() }, address = address, kind = p.kind.ifEmpty { j.str("type") })
    }

    class Wiki(val text: String, val image: String, val url: String)

    fun wiki(tags: Map<String, String>): Wiki? {
        val w = tags["wikipedia"] ?: return null
        val lang = w.substringBefore(':', "en")
        if (!lang.matches(Regex("[a-z-]{2,12}"))) return null
        val j = JSONObject(Http.text("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + Http.q(w.substringAfter(':').replace(' ', '_')).replace("+", "_")))
        val text = j.str("extract")
        if (text.isEmpty() || j.str("type") == "disambiguation") return null
        return Wiki(text, j.optJSONObject("thumbnail")?.str("source") ?: "", j.optJSONObject("content_urls")?.optJSONObject("mobile")?.str("page") ?: "")
    }

    // Nearby -------------------------------------------------------------------------------------

    class Category(val id: String, val label: String, val icon: String, val filters: List<String>)

    val categories = listOf(
        Category("food", "Food", "fork", listOf("[amenity~\"^(restaurant|fast_food|food_court)$\"]")),
        Category("cafe", "Coffee", "cup", listOf("[amenity=cafe]", "[shop=coffee]")),
        Category("fuel", "Petrol", "fuel", listOf("[amenity=fuel]")),
        Category("atm", "ATM", "cash", listOf("[amenity=atm]", "[amenity=bank][atm=yes]")),
        Category("pharmacy", "Chemist", "pill", listOf("[amenity=pharmacy]", "[shop=chemist]")),
        Category("shop", "Groceries", "cart", listOf("[shop~\"^(supermarket|convenience|greengrocer|grocery)$\"]")),
        Category("station", "Stations", "train", listOf("[railway~\"^(station|halt)$\"]", "[station=subway]")),
        Category("bus", "Bus stops", "bus", listOf("[highway=bus_stop]")),
        Category("hospital", "Hospital", "cross", listOf("[amenity~\"^(hospital|clinic|doctors)$\"]")),
        Category("parking", "Parking", "parking", listOf("[amenity=parking][access!=private]")),
        Category("toilet", "Toilets", "toilet", listOf("[amenity=toilets]")),
        Category("hotel", "Hotels", "bed", listOf("[tourism~\"^(hotel|guest_house|hostel)$\"]")),
        Category("sight", "Sights", "camera", listOf("[tourism~\"^(attraction|museum|gallery|viewpoint|zoo)$\"]", "[historic~\"^(monument|fort|castle|ruins)$\"]")),
        Category("airport", "Airports", "plane", listOf("[aeroway=aerodrome][iata]")),
        Category("charge", "EV charging", "charge", listOf("[amenity=charging_station]")),
        Category("trek", "Treks", "climb", listOf("[natural=peak][name]")),
        Category("mall", "Malls", "shop", listOf("[shop~\"^(mall|department_store)$\"]")),
        Category("temple", "Worship", "pray", listOf("[amenity=place_of_worship]")),
        Category("park", "Parks", "tree", listOf("[leisure~\"^(park|garden|nature_reserve)$\"][name]")),
        Category("cinema", "Cinemas", "film", listOf("[amenity~\"^(cinema|theatre)$\"]")),
        Category("gym", "Gyms", "gym", listOf("[leisure~\"^(fitness_centre|sports_centre)$\"]")),
        Category("salon", "Salons", "salon", listOf("[shop~\"^(hairdresser|beauty)$\"]")),
        Category("bakery", "Sweets", "sweet", listOf("[shop~\"^(bakery|confectionery|pastry|sweets)$\"]", "[amenity=ice_cream]")),
        Category("bar", "Bars", "bar", listOf("[amenity~\"^(bar|pub)$\"]")),
        Category("post", "Post office", "mail", listOf("[amenity=post_office]")),
        Category("police", "Police", "police", listOf("[amenity=police]")),
    )

    const val OVERPASS = "https://overpass-api.de/api/interpreter"
    /** The public servers are often full, so there is a second and a third. Your own server is asked alone. */
    private val others = listOf("https://overpass.private.coffee/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter")
    @Volatile private var good = 0

    private val askers = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "overpass").apply { isDaemon = true } }
    /** How long one server is waited for before the next is asked as well. */
    internal var patience = 3500L

    /** The first good answer counts. [limit] is the longest wait, in milliseconds. */
    fun over(q: String, limit: Long = 26000): JSONObject {
        val all = if (overpass == OVERPASS) listOf(OVERPASS) + others else listOf(overpass)
        val body = "data=" + Http.q(q)
        val box = java.util.concurrent.LinkedBlockingQueue<Pair<Int, Any>>()
        val end = System.nanoTime() + limit * 1_000_000
        val begin = good
        var asked = 0
        var back = 0
        var first: IOException? = null
        fun ask() {
            val i = (begin + asked++) % all.size
            askers.execute {
                box.put(i to try {
                    val j = JSONObject(Http.text(all[i], body, "application/x-www-form-urlencoded", limit.toInt()))
                    // A full server may answer "fine" with nothing but an excuse.
                    if ((j.optJSONArray("elements")?.length() ?: 0) == 0 && j.str("remark").contains("error")) HttpError(504, j.str("remark")) else j
                } catch (e: IOException) { e } catch (e: Exception) { HttpError(504, "") })
            }
        }
        ask()
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            val r = box.poll(if (asked < all.size) minOf(left, patience) else left, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (r == null) { if (asked < all.size) ask(); continue }
            when (val v = r.second) {
                is JSONObject -> { good = r.first; return v }
                is java.net.UnknownHostException -> throw v
                is IOException -> { if (first == null) first = v; back++; if (asked < all.size) ask() else if (back == asked) break }
            }
        }
        good = 0
        throw first ?: java.net.SocketTimeoutException("The server is busy")
    }

    fun nearby(c: Category, box: Box, limit: Long = 15000): List<Place> {
        val b = "(%.5f,%.5f,%.5f,%.5f)".format(Locale.US, box.south, box.west, box.north, box.east)
        val q = "[out:json][timeout:18];(" + c.filters.joinToString("") { "nwr$it$b;" } + ");out center tags 150;"
        return overpassPlaces(over(q, limit))
    }

    /** Places of one kind close to the road ahead, for the next 30 km, in the order you will pass them. */
    fun along(c: Category, line: List<LL>): List<Pair<Place, Double>> {
        val ahead = ArrayList<LL>()
        var m = 0.0
        var lastAt = 0.0
        for ((i, p) in line.withIndex()) {
            if (i > 0) m += Geo.meters(line[i - 1], p)
            if (i == 0 || m - lastAt > 500) { ahead += p; lastAt = m }
            if (m > 30_000) break
        }
        if (ahead.size == 1) ahead += line.last()
        val way = ahead.joinToString(",") { "%.5f,%.5f".format(Locale.US, it.lat, it.lon) }
        val q = "[out:json][timeout:18];(" + c.filters.joinToString("") { "nwr$it(around:350,$way);" } + ");out center tags 80;"
        val found = try { overpassPlaces(over(q, 12000)) } catch (e: IOException) {
            // The map tiles know them too, though not their hours.
            val near = ahead.take(24).flatMap { p -> listOf(Geo.tileX(p.lon, Around.Z) to Geo.tileY(p.lat, Around.Z)) }.distinct().take(12)
            try { Around.mapped(c.id, near).filter { p -> Geo.snap(p.at, line)?.let { it.off < 350 } == true } } catch (x: IOException) { throw e }
        }
        val run = DoubleArray(line.size).also { for (i in 1 until line.size) it[i] = it[i - 1] + Geo.meters(line[i - 1], line[i]) }
        return found.distinctBy { it.key }.mapNotNull { p -> Geo.snap(p.at, line)?.let { p to run[it.segment] + (run[it.segment + 1] - run[it.segment]) * it.t } }.filter { it.second > 150 }.sortedBy { it.second }
    }

    /** How much of a way runs along streets marked as lit, and how much along streets nobody has marked, in parts of one. */
    fun lit(line: List<LL>): Pair<Double, Double>? {
        val l = Trail.even(line, 60)
        val way = l.joinToString(",") { "%.5f,%.5f".format(Locale.US, it.lat, it.lon) }
        return parseLit(over("[out:json][timeout:10];way[highway](around:14,$way);out tags geom 400;", 11000), line)
    }
    fun parseLit(j: JSONObject, line: List<LL>): Pair<Double, Double>? {
        val ways = (j.optJSONArray("elements") ?: return null).objects().mapNotNull { e -> val g = e.optJSONArray("geometry")?.objects()?.map { LL(it.getDouble("lat"), it.getDouble("lon")) } ?: return@mapNotNull null; if (g.size < 2) null else g to (e.optJSONObject("tags")?.str("lit") ?: "") }
        if (ways.isEmpty()) return null
        val total = line.zipWithNext { a, b -> Geo.meters(a, b) }.sum()
        val n = (total / 25).toInt().coerceIn(4, 160)
        var yes = 0; var unknown = 0
        for (p in Trail.even(line, n)) {
            val w = ways.mapNotNull { (g, t) -> Geo.snap(p, g)?.let { it.off to t } }.filter { it.first < 16 }.sortedBy { it.first }
            // Side by side a lit street lights the footpath too.
            val t = w.takeWhile { it.first < (w.firstOrNull()?.first ?: 0.0) + 7 }.map { it.second }
            if (t.any { it.isNotEmpty() && it != "no" && it != "disused" }) yes++ else if (t.all { it.isEmpty() }) unknown++
        }
        return yes / n.toDouble() to unknown / n.toDouble()
    }

    /** Places that miss something a passer-by can see. */
    fun gaps(b: Box): List<Place> {
        val a = "(%.5f,%.5f,%.5f,%.5f)".format(Locale.US, b.south, b.west, b.north, b.east)
        val kinds = "^(restaurant|cafe|fast_food|pharmacy|clinic|bank|bar|pub|fuel|post_office|library|dentist|ice_cream)$"
        return (over("[out:json][timeout:15];(nwr[amenity~\"$kinds\"][!opening_hours]$a;nwr[shop][!opening_hours]$a;nwr[amenity~\"$kinds\"][!name]$a;nwr[shop][shop!=vacant][!name]$a;);out center tags 200;", 14000).optJSONArray("elements") ?: JSONArray()).objects().mapNotNull { e ->
            val t = e.optJSONObject("tags")?.strings() ?: return@mapNotNull null
            val c = e.optJSONObject("center") ?: e
            if (!c.has("lat")) return@mapNotNull null
            val kind = t["amenity"] ?: t["shop"] ?: return@mapNotNull null
            if (t.keys.any { it.startsWith("disused") || it.startsWith("abandoned") }) null else place(t["name:en"] ?: t["name"] ?: "", c, kind, t, e)
        }
    }

    class Note(val id: String, val at: LL, val text: String, val time: String)
    /** Questions other people have left on the map. */
    fun notes(b: Box): List<Note> = parseNotes(JSONObject(Http.text("https://api.openstreetmap.org/api/0.6/notes.json?bbox=%.5f,%.5f,%.5f,%.5f&closed=0&limit=60".format(Locale.US, b.west, b.south, b.east, b.north))))
    fun parseNotes(j: JSONObject): List<Note> = (j.optJSONArray("features") ?: JSONArray()).objects().mapNotNull { f ->
        val p = f.optJSONObject("properties") ?: return@mapNotNull null
        val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
        val t = p.optJSONArray("comments")?.optJSONObject(0)?.str("text")?.trim() ?: ""
        if (t.isEmpty()) null else Note(p.str("id"), LL(c.getDouble(1), c.getDouble(0)), t.take(400), p.str("date_created").take(10))
    }

    fun overpassPlaces(j: JSONObject): List<Place> = (j.optJSONArray("elements") ?: JSONArray()).objects().mapNotNull { e ->
        val t = e.optJSONObject("tags")?.strings() ?: return@mapNotNull null
        val c = e.optJSONObject("center") ?: e
        if (!c.has("lat")) return@mapNotNull null
        val kind = listOf("amenity", "shop", "tourism", "railway", "historic", "leisure").firstNotNullOfOrNull { t[it] } ?: ""
        val name = t["name:en"] ?: t["name"] ?: t["brand"] ?: t["operator"] ?: return@mapNotNull if (kind in setOf("atm", "toilets", "parking", "fuel")) place(Kinds.name(kind), c, kind, t, e) else null
        place(name, c, kind, t, e)
    }

    private fun place(name: String, c: JSONObject, kind: String, t: Map<String, String>, e: JSONObject) = Place(
        name, LL(c.getDouble("lat"), c.getDouble("lon")), kind,
        listOf(listOfNotNull(t["addr:housenumber"], t["addr:street"]).joinToString(" "), t["addr:suburb"] ?: "", t["addr:city"] ?: "").filter { it.isNotEmpty() }.joinToString(", "),
        e.str("type").take(1).uppercase() + e.str("id"), t)

    // Routes -------------------------------------------------------------------------------------

    data class Options(val noTolls: Boolean = false, val noHighways: Boolean = false, val noFerries: Boolean = false, val lit: Boolean = false)

    /** The routing server allows one request a second, so requests queue here. */
    private val gate = Object()
    private var last = 0L

    fun routes(stops: List<Place>, mode: Mode, o: Options, alternatives: Int = 2, heading: Double? = null): List<Route> {
        val loc = JSONArray()
        stops.forEachIndexed { i, s ->
            loc.put(JSONObject().put("lat", s.at.lat).put("lon", s.at.lon).put("type", "break").also { if (i == 0 && heading != null) it.put("heading", heading.toInt()).put("heading_tolerance", 50) })
        }
        val c = JSONObject()
        if (mode.driving) {
            c.put("use_tolls", if (o.noTolls) 0.0 else 0.5).put("use_highways", if (o.noHighways) 0.0 else if (mode == Mode.CAR) 1.0 else 0.6)
        }
        if (o.lit && mode == Mode.WALK) c.put("use_lit", 1.0)
        c.put("use_ferry", if (o.noFerries) 0.0 else 0.4)
        val body = JSONObject().put("locations", loc).put("costing", mode.costing).put("costing_options", JSONObject().put(mode.costing, c))
            .put("units", "kilometers").put("language", "en-US").put("directions_type", "instructions").put("turn_lanes", mode.driving)
        if (alternatives > 0 && stops.size == 2) body.put("alternates", alternatives)
        if (!mode.driving) body.put("elevation_interval", 40)
        val text = try { ask("route", body) } catch (e: HttpError) { throw routeError(e) }
        return parseRoutes(JSONObject(text), mode, stops)
    }

    private fun ask(what: String, body: JSONObject): String = synchronized(gate) {
        val wait = last + 1050 - System.currentTimeMillis()
        if (wait > 0) Thread.sleep(wait)
        try { Http.text("$valhalla/$what", body.toString()) } finally { last = System.currentTimeMillis() }
    }

    /** Lets the server put street names and lanes to a way that was found on the phone. Null if it reads the line as another way. */
    fun narrate(r: Route): Route? {
        if (r.meters > 150_000 || r.legEnds.size > 1) return null
        val body = JSONObject().put("encoded_polyline", Geo.encode(r.line)).put("costing", r.mode.costing).put("shape_match", "map_snap").put("units", "kilometers").put("language", "en-US").put("directions_type", "instructions").put("turn_lanes", r.mode.driving)
        val t = parseRoutes(JSONObject(ask("trace_route", body)), r.mode, listOf(Place("", r.line[0])) + r.stops).firstOrNull() ?: return null
        if (Math.abs(t.meters - r.meters) > r.meters * .03 + 60) return null
        if ((0..20).any { k -> (Geo.snap(r.line[(r.line.size - 1) * k / 20], t.line)?.off ?: 1e9) > 30 }) return null
        val bumps = r.bumps.mapNotNull { Geo.snap(r.line[it], t.line)?.let { x -> if (x.t < .5) x.segment else x.segment + 1 } }
        return Route(t.mode, t.meters, t.seconds, t.line, t.steps, r.toll, r.ferry, r.highway, r.stops, t.heights, t.legEnds, null, bumps, true)
    }

    /** Speed breakers along a route from the server, as places on its line. */
    fun bumps(r: Route): List<Int> {
        if (r.meters > 60_000) return emptyList()
        val way = r.line.filterIndexed { i, _ -> i % (r.line.size / 180 + 1) == 0 || i == r.line.size - 1 }.joinToString(",") { "%.5f,%.5f".format(Locale.US, it.lat, it.lon) }
        val q = "[out:json][timeout:18];node[traffic_calming~\"^(bump|hump|table|yes|cushion|dip|rumble_strip)$\"](around:60,$way);out skel 400;"
        return parseBumps(over(q), r)
    }

    fun parseBumps(j: JSONObject, r: Route): List<Int> = (j.optJSONArray("elements") ?: JSONArray()).objects().mapNotNull { e -> Geo.snap(LL(e.getDouble("lat"), e.getDouble("lon")), r.line)?.takeIf { it.off < 7 }?.let { if (it.t < .5) it.segment else it.segment + 1 } }.distinct().sorted()

    /** Travel times between places, each to each, in seconds. */
    fun matrix(p: List<LL>, mode: Mode): Array<DoubleArray> {
        val l = JSONArray(p.map { JSONObject().put("lat", it.lat).put("lon", it.lon) })
        val j = JSONObject(ask("sources_to_targets", JSONObject().put("sources", l).put("targets", l).put("costing", mode.costing)))
        return parseMatrix(j, p.size)
    }

    fun parseMatrix(j: JSONObject, n: Int): Array<DoubleArray> {
        val m = j.getJSONArray("sources_to_targets")
        return Array(n) { a -> DoubleArray(n) { b -> m.getJSONArray(a).getJSONObject(b).let { if (it.isNull("time")) 1e7 else it.getDouble("time") } } }
    }

    /** Speed limits in km/h for each piece of a route, 0 where the map has none. */
    fun limits(r: Route): IntArray {
        val body = JSONObject().put("encoded_polyline", Geo.encode(r.line)).put("costing", r.mode.costing).put("shape_match", "walk_or_snap").put("units", "kilometers")
            .put("filters", JSONObject().put("attributes", JSONArray(listOf("edge.speed_limit", "edge.begin_shape_index", "edge.end_shape_index"))).put("action", "include"))
        return parseLimits(JSONObject(ask("trace_attributes", body)), r.line.size)
    }

    fun parseLimits(j: JSONObject, points: Int): IntArray {
        val out = IntArray(points)
        for (e in (j.optJSONArray("edges") ?: JSONArray()).objects()) {
            val v = e.optInt("speed_limit", 0)                              // "unlimited" is no number and stays 0
            if (v in 5..160) for (i in e.optInt("begin_shape_index")..minOf(e.optInt("end_shape_index"), points) - 1) out[i] = v
        }
        return out
    }

    // Weather --------------------------------------------------------------------------------------

    class Hour(val hour: Int, val degrees: Int, val rain: Int, val code: Int)
    class Sky(val degrees: Int, val feels: Int, val code: Int, val day: Boolean, val humid: Int, val hours: List<Hour>, val aqi: Int)

    fun sky(p: LL): Sky {
        val at = "latitude=%.2f&longitude=%.2f&timezone=auto".format(Locale.US, p.lat, p.lon)
        val j = JSONObject(Http.text("https://api.open-meteo.com/v1/forecast?$at&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day&hourly=temperature_2m,precipitation_probability,weather_code&forecast_hours=12"))
        val air = runCatching { JSONObject(Http.text("https://air-quality-api.open-meteo.com/v1/air-quality?$at&current=us_aqi")).getJSONObject("current").getInt("us_aqi") }.getOrDefault(-1)
        return parseSky(j, air)
    }

    fun parseSky(j: JSONObject, air: Int): Sky {
        val c = j.getJSONObject("current")
        val h = j.getJSONObject("hourly")
        val time = h.getJSONArray("time")
        fun n(k: String, i: Int) = Math.round(h.getJSONArray(k).optDouble(i, 0.0)).toInt()
        return Sky(Math.round(c.getDouble("temperature_2m")).toInt(), Math.round(c.optDouble("apparent_temperature", c.getDouble("temperature_2m"))).toInt(), c.optInt("weather_code"), c.optInt("is_day", 1) == 1, c.optInt("relative_humidity_2m"),
            (0 until time.length()).map { Hour(time.getString(it).substring(11, 13).toInt(), n("temperature_2m", it), n("precipitation_probability", it), n("weather_code", it)) }, air)
    }

    /** Rain at several points for the next twelve hours. */
    fun rain(p: List<LL>): List<Rain.Hours> {
        fun l(f: (LL) -> Double) = p.joinToString(",") { "%.2f".format(Locale.US, f(it)) }
        return parseRain(Http.text("https://api.open-meteo.com/v1/forecast?latitude=${l { it.lat }}&longitude=${l { it.lon }}&timezone=auto&hourly=precipitation_probability,precipitation&forecast_hours=12"))
    }

    fun parseRain(s: String): List<Rain.Hours> = (if (s.trimStart().startsWith("[")) JSONArray(s).objects() else listOf(JSONObject(s))).map { j ->
        val h = j.getJSONObject("hourly")
        val c = h.getJSONArray("precipitation_probability")
        val m = h.getJSONArray("precipitation")
        Rain.Hours(IntArray(c.length()) { c.optInt(it, 0) }, DoubleArray(m.length()) { m.optDouble(it, 0.0) })
    }

    // Pictures -------------------------------------------------------------------------------------

    class Photo(val url: String, val page: String)

    /** A free picture of a place, if someone has linked one on the map or on Wikidata. */
    fun photo(t: Map<String, String>): Photo? {
        val file = t["wikimedia_commons"]?.takeIf { it.startsWith("File:") }?.removePrefix("File:")
            ?: t["wikidata"]?.takeIf { it.matches(Regex("Q\\d+")) }?.let { q ->
                JSONObject(Http.text("https://www.wikidata.org/w/api.php?action=wbgetclaims&entity=$q&property=P18&format=json")).optJSONObject("claims")?.optJSONArray("P18")?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.str("value")?.takeIf { it.isNotEmpty() }
            } ?: return null
        val f = Http.q(file.replace(' ', '_')).replace("+", "_")
        return Photo("https://commons.wikimedia.org/wiki/Special:FilePath/$f?width=720", "https://commons.wikimedia.org/wiki/File:$f")
    }

    class NoRoute(message: String, val busy: Boolean = false) : IOException(message)

    private fun routeError(e: HttpError): IOException {
        val code = try { JSONObject(e.body).optInt("error_code") } catch (x: Exception) { 0 }
        return when {
            code in setOf(171, 170, 442) -> NoRoute("No way through was found on the map")
            code == 154 -> NoRoute("Too far for this way of travelling")
            e.code == 429 -> NoRoute("The route server is busy. Try again in a moment", true)
            else -> e
        }
    }

    fun parseRoutes(j: JSONObject, mode: Mode, stops: List<Place>): List<Route> {
        val trips = listOfNotNull(j.optJSONObject("trip")) + (j.optJSONArray("alternates") ?: JSONArray()).objects().mapNotNull { it.optJSONObject("trip") }
        return trips.map { trip(it, mode, stops) }.filter { it.line.size > 1 }
    }

    private fun trip(t: JSONObject, mode: Mode, stops: List<Place>): Route {
        val line = ArrayList<LL>()
        val steps = ArrayList<Step>()
        val heights = ArrayList<Double>()
        val ends = ArrayList<Int>()
        val legs = (t.optJSONArray("legs") ?: JSONArray()).objects()
        for ((n, leg) in legs.withIndex()) {
            val pts = Geo.decode(leg.str("shape"))
            val base = if (line.isEmpty()) 0 else line.size - 1
            line.addAll(if (line.isEmpty()) pts else pts.drop(1))
            leg.optJSONArray("elevation")?.let { a -> for (i in 0 until a.length()) heights += a.optDouble(i, 0.0) }
            for (m in (leg.optJSONArray("maneuvers") ?: JSONArray()).objects()) {
                val names = m.optJSONArray("street_names") ?: m.optJSONArray("begin_street_names")
                val sign = m.optJSONObject("sign")?.let { s -> listOf("exit_toward_elements", "exit_branch_elements").firstNotNullOfOrNull { k -> s.optJSONArray(k)?.objects()?.joinToString(", ") { it.str("text") }?.takeIf { it.isNotEmpty() } } } ?: ""
                val text = m.str("instruction")
                steps += Step(m.optInt("type"), text, m.str("verbal_transition_alert_instruction"), m.str("verbal_pre_transition_instruction"), m.str("verbal_post_transition_instruction"),
                    sign.ifEmpty { names?.optString(0) ?: "" }, m.optDouble("length", 0.0) * 1000, m.optDouble("time", 0.0), base + m.optInt("begin_shape_index"), base + m.optInt("end_shape_index"), m.optInt("roundabout_exit_count"), m.optBoolean("toll"),
                    (m.optJSONArray("lanes") ?: JSONArray()).objects().map { Lane(it.optInt("directions"), it.optInt("active")) })
            }
            ends += line.size - 1
        }
        val s = t.optJSONObject("summary") ?: JSONObject()
        return Route(mode, s.optDouble("length", 0.0) * 1000, s.optDouble("time", 0.0), line, steps, s.optBoolean("has_toll"), s.optBoolean("has_ferry"), s.optBoolean("has_highway"), stops.drop(1), heights, ends)
    }
}
