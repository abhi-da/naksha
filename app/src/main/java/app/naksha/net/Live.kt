package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private fun clock(s: String): Int = s.split(":").let { if (it.size < 2) -1 else (it[0].toIntOrNull() ?: return -1) * 60 + (it[1].toIntOrNull() ?: return -1) }
private fun JSONObject.list(k: String) = (optJSONArray(k) ?: JSONArray()).objects()
private fun ll(p: LL) = "%.5f,%.5f".format(Locale.US, p.lat, p.lon)

/** City and state buses all over India, live where the operator shares positions. By reclaim.city; no key. */
object Buses {
    private const val API = "https://api.reclaim.city/transit/v1"
    const val MSRTC = "msrtc"
    private val MAHARASHTRA = Box(15.6, 72.6, 22.1, 80.9)
    fun served(p: LL) = p.lat in 6.5..35.7 && p.lon in 68.0..97.5
    fun state(p: LL) = if (p in MAHARASHTRA) MSRTC else null

    class Stop(val system: String, val id: String, val name: String, val at: LL, val routes: List<String>, val more: Int)
    fun stops(p: LL, system: String? = null): List<Stop> = parseStops(JSONObject(Http.text("$API/stops?lat=%.5f&lon=%.5f".format(Locale.US, p.lat, p.lon) + (system?.let { "&system=$it" } ?: ""))))
    fun parseStops(j: JSONObject): List<Stop> = j.list("stops").mapNotNull { s ->
        if (!s.has("lat")) return@mapNotNull null
        // "routes" may be a list, or one text with commas.
        val r = s.optJSONArray("routes")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: s.str("routes").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        Stop(j.str("system"), s.str("id"), s.str("name"), LL(s.getDouble("lat"), s.getDouble("lon")), r, maxOf(0, s.optInt("routes_count") - r.size))
    }

    /** [inMinutes] counts from now. [live] is a real prediction, with the number of the bus. */
    class Call(val route: String, val towards: String, val at: Int, val inMinutes: Int, val live: Boolean, val late: Int, val ac: Boolean, val bus: String, val ends: Boolean = false)
    class Line(val route: String, val towards: String, val every: Int, val first: Int, val last: Int)
    class Board(val system: String, val name: String, val calls: List<Call>, val lines: List<Line>, val age: Int)

    fun board(stop: String, system: String? = null, window: Int = 90): Board = parseBoard(JSONObject(Http.text("$API/departures?stop=${Http.q(stop)}&window_min=$window" + (system?.let { "&system=$it" } ?: ""))))
    fun board(p: LL, system: String? = null, window: Int = 90) = board(ll(p), system, window)

    fun parseBoard(j: JSONObject): Board {
        val from = clock(j.optJSONObject("time")?.str("from") ?: "")
        val live = j.optJSONObject("live")
        val name = j.optJSONObject("stop")?.str("name") ?: ""
        // At a terminus the service also lists the buses that finish there.
        fun ends(towards: String) = towards.isNotEmpty() && towards.equals(name, true)
        val real = (live?.list("buses") ?: emptyList()).map { b -> Call(b.str("route"), b.str("towards"), clock(b.str("at")), b.optInt("in_min"), true, b.optInt("delay_min"), b.optBoolean("ac"), b.str("bus"), ends(b.str("towards"))) }.filter { it.inMinutes >= 0 && it.route.isNotEmpty() }
        val t = j.optJSONObject("timetable")
        val planned = (t?.list("departures") ?: emptyList()).map { d -> val m = clock(d.str("at")); Call(d.str("route"), d.str("towards"), m, Math.floorMod(m - from + 2, 1440) - 2, false, 0, false, "", ends(d.str("towards"))) }.filter { it.inMinutes >= -1 }
        // A bus that is being followed replaces its line in the timetable.
        val left = planned.toMutableList()
        for (r in real) left.filter { it.route == r.route && it.towards == r.towards && Math.abs(it.at - (r.at - r.late)) <= 6 }.minByOrNull { Math.abs(it.at - (r.at - r.late)) }?.let { left.remove(it) }
        return Board(j.str("system"), name, (real + left).sortedBy { it.inMinutes }, (t?.list("routes") ?: emptyList()).map { Line(it.str("route"), it.str("towards"), it.optInt("every_min"), clock(it.str("first")), clock(it.str("last"))) }, live?.optInt("feed_age_s", -1) ?: -1)
    }

    class Bus(val id: String, val route: String, val at: LL, val age: Int, val ac: Boolean)
    private fun buses(l: List<JSONObject>) = l.mapNotNull { b -> if (!b.has("lat")) null else Bus(b.str("bus"), b.str("route"), LL(b.getDouble("lat"), b.getDouble("lon")), b.optInt("fix_age_s", 0), b.optBoolean("ac")) }.filter { it.age < 600 }
    fun around(p: LL): List<Bus> = buses(JSONObject(Http.text("$API/buses?lat=%.5f&lon=%.5f".format(Locale.US, p.lat, p.lon))).list("buses"))
    fun running(system: String, route: String): List<Bus> = buses(JSONObject(Http.text("$API/buses?system=$system&route=${Http.q(route)}")).list("buses"))

    /** Stops of one name are one stop to a passenger. The nearest first. */
    fun merge(l: List<Stop>, here: LL): List<Stop> = l.sortedBy { Geo.meters(it.at, here) }.groupBy { it.name.lowercase() }.values.map { g ->
        val r = g.flatMap { it.routes }.distinct()
        g[0].let { Stop(it.system, it.id, it.name, it.at, r, g.maxOf { x -> x.more }) }
    }

    // Some timetables have a bus cross the city at 60 km/h, with a stop every 400 m. No bus does.
    private const val PACE = 4.4                   // metres a second, with all stops: 16 km/h
    fun minutes(meters: Double) = Math.ceil(meters * 1.15 / PACE / 60).toInt()
    fun impossible(meters: Double, stops: Int, minutes: Int) = stops > 1 && meters / stops < 1200 && meters > 1000 && meters * 1.15 / (maxOf(minutes, 1) * 60) > 7.0

    /** The same trip with running times that can be true. [meters]: the way of a ride from stop to stop, or 0. */
    fun honest(t: BusTrip, meters: (BusTrip.Leg) -> Double): BusTrip {
        var at = t.leave
        var rough = false
        val legs = t.legs.map { l ->
            if (l.bus.isEmpty()) return@map BusTrip.Leg("", "", "", "", at, at + l.minutes, 0, 0, l.meters, l.minutes, "", "").also { at = it.end }
            // Whoever comes later than planned takes a later bus: on average half a gap.
            val begin = if (at <= l.begin) l.begin else at + (if (l.every > 0) (l.every + 1) / 2 else 5)
            val m = meters(l).takeIf { it > 0 } ?: (l.stops * 380.0)
            val ride = if (impossible(m, l.stops, l.end - l.begin)) { rough = true; maxOf(minutes(m), l.end - l.begin) } else l.end - l.begin
            BusTrip.Leg(l.bus, l.towards, l.from, l.to, begin, begin + ride, l.stops, l.every, l.meters, l.minutes, l.a, l.b).also { at = it.end }
        }
        return if (rough) BusTrip(t.leave, at, t.changes, legs, true) else t
    }

    class Way(val towards: String, val stops: List<WayStop>, val first: Int, val last: Int, val trips: Int, val rough: Boolean = false)
    class WayStop(val id: String, val name: String, val at: LL, val minute: Int)
    private val ways = ConcurrentHashMap<String, List<Way>>()
    fun route(system: String, route: String): List<Way> = ways.getOrPut("$system/$route") { parseRoute(JSONObject(Http.text("$API/route?system=$system&route=${Http.q(route)}"))) }
    fun parseRoute(j: JSONObject): List<Way> = j.list("directions").map { d -> Way(d.str("towards"), d.list("stops").filter { it.has("lat") }.map { WayStop(it.str("id"), it.str("name"), LL(it.getDouble("lat"), it.getDouble("lon")), it.optInt("min_from_start")) }, clock(d.str("first")), clock(d.str("last")), d.optInt("trips_a_day")) }.map { w ->
        val along = w.stops.zipWithNext().runningFold(0.0) { m, (a, b) -> m + Geo.meters(a.at, b.at) }
        if (j.str("system") == MSRTC || w.stops.size < 2 || !impossible(along.last(), w.stops.size - 1, w.stops.last().minute)) w
        else Way(w.towards, w.stops.mapIndexed { i, x -> WayStop(x.id, x.name, x.at, minutes(along[i])) }, w.first, w.last, w.trips, true)
    }

    /** Trips by bus from door to door. [by] is a time to be there, in minutes of the day. */
    private val from = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Route, String>())
    /** Whose buses a trip uses. */
    fun system(r: Route) = from[r] ?: ""
    fun plan(from: Place, to: Place, now: Int, by: Int?): List<Route> {
        fun ask(by: Int?): List<Route> {
            val time = Math.floorMod(by ?: now, 1440)
            val j = JSONObject(Http.text("$API/plan?from=${ll(from.at)}&to=${ll(to.at)}&time=%02d:%02d".format(time / 60, time % 60) + if (by != null) "&arrive_by=true" else ""))
            return parsePlan(j, now).map { lay(it, j.str("system"), from, to).also { r -> this.from[r] = j.str("system") } }.sortedBy { it.bus!!.arrive + 6 * it.bus.changes }
        }
        val l = ask(by)
        // With honest running times it may come too late: then start that much earlier.
        val late = if (by == null || l.isEmpty()) 0 else l.minOf { it.bus!!.arrive } - by
        return if (by != null && late > 0) ask(by - late - 5).filter { it.bus!!.leave >= now }.ifEmpty { l } else l
    }

    private fun lay(plan: BusTrip, system: String, from: Place, to: Place): Route {
        val parts = HashMap<BusTrip.Leg, List<LL>>()
        for (r in plan.rides) try {
            // The plan names the stops; the line of the bus says where they are.
            route(system, r.bus).firstNotNullOfOrNull { w -> val a = w.stops.indexOfFirst { it.id == r.a }; val b = w.stops.indexOfLast { it.id == r.b }; if (a in 0 until b) w.stops.subList(a, b + 1).map { it.at } else null }?.let { parts[r] = it }
        } catch (e: java.io.IOException) { /* the trip is still right without its line */ }
        val line = listOf(from.at) + plan.rides.flatMap { parts[it] ?: emptyList() } + to.at
        val t = honest(plan) { r -> parts[r]?.zipWithNext { a, b -> Geo.meters(a, b) }?.sum() ?: 0.0 }
        val along = DoubleArray(line.size).also { for (i in 1 until line.size) it[i] = it[i - 1] + Geo.meters(line[i - 1], line[i]) }
        val s = (t.arrive - t.leave) * 60.0
        return Route(Mode.BUS, along.last(), s, line, emptyList(), false, false, false, listOf(to), emptyList(), listOf(line.size - 1), times = DoubleArray(line.size) { if (along.last() > 0) s * along[it] / along.last() else 0.0 }, bus = t, parts = plan.rides.map { parts[it] ?: emptyList() })
    }

    fun parsePlan(j: JSONObject, now: Int): List<BusTrip> = j.list("options").map { o ->
        fun m(s: String): Int { val x = clock(s); return if (x < now - 120) x + 1440 else x }
        var t = m(o.str("leave"))
        val legs = o.list("legs").map { l ->
            if (l.has("bus")) BusTrip.Leg(l.str("bus"), l.str("towards"), l.str("board"), l.str("alight"), m(l.str("board_at")), m(l.str("arrive_at")), l.optInt("stops"), l.optInt("every_min"), 0.0, 0, l.str("board_stop_id"), l.str("alight_stop_id")).also { t = it.end }
            else { val w = l.optInt("walk_min"); BusTrip.Leg("", "", "", "", t, t + w, 0, 0, l.optDouble("walk_m", 0.0), w, "", "").also { t += w } }
        }
        BusTrip(m(o.str("leave")), m(o.str("arrive")), o.optInt("changes"), legs)
    }.filter { it.rides.isNotEmpty() && it.arrive > it.leave }
}

/** Airliners in the air around an airport, from adsb.lol (open data, ODbL). It has no timetable and no gates. */
object Flights {
    class Plane(val call: String, val number: String, val at: LL, val feet: Int, val knots: Double, val climb: Int, val track: Double, val ground: Boolean, var from: String = "", var to: String = "", var fromCode: String = "", var toCode: String = "")
    enum class Kind { LANDING, LEFT }
    class Flight(val p: Plane, val kind: Kind, val meters: Double) { val minutes get() = if (p.knots < 60) 0 else (meters / (p.knots * .514 * .8) / 60).toInt() }

    // The airlines people see most here. Others keep their own call sign.
    private val AIRLINES = mapOf("IGO" to "IndiGo 6E", "AIC" to "Air India AI", "AXB" to "Air India Express IX", "AKJ" to "Akasa Air QP", "SEJ" to "SpiceJet SG", "LLR" to "Alliance Air 9I", "SDG" to "Star Air S5", "FLE" to "Fly91 IC", "UAE" to "Emirates EK", "QTR" to "Qatar Airways QR", "ETD" to "Etihad EY", "BAW" to "British Airways BA", "SIA" to "Singapore Airlines SQ", "THY" to "Turkish Airlines TK", "DLH" to "Lufthansa LH", "FDB" to "flydubai FZ", "ABY" to "Air Arabia G9", "SVA" to "Saudia SV", "GFA" to "Gulf Air GF", "KAC" to "Kuwait Airways KU", "OMA" to "Oman Air WY", "THA" to "Thai Airways TG", "CPA" to "Cathay Pacific CX", "ALK" to "SriLankan UL", "AFR" to "Air France AF", "KLM" to "KLM KL", "VIR" to "Virgin Atlantic VS", "ETH" to "Ethiopian ET", "MAS" to "Malaysia Airlines MH", "HVN" to "Vietnam Airlines VN", "UAL" to "United UA", "JZR" to "Jazeera Airways J9", "OMS" to "SalamAir OV")
    private val AIRLINE = Regex("[A-Z]{3}\\d{1,4}[A-Z]{0,2}")

    /** Private and military aircraft are left out. */
    fun parse(j: JSONObject): List<Plane> = j.list("ac").mapNotNull { a ->
        val call = a.str("flight").trim()
        if (!AIRLINE.matches(call) || !a.has("lat")) return@mapNotNull null
        val ground = a.opt("alt_baro") == "ground"
        Plane(call, name(call), LL(a.getDouble("lat"), a.getDouble("lon")), if (ground) 0 else a.optInt("alt_baro"), a.optDouble("gs", 0.0), a.optInt("baro_rate", a.optInt("geom_rate")), a.optDouble("track", -1.0), ground)
    }
    fun name(call: String): String { val n = AIRLINES[call.take(3)] ?: return call; val d = call.drop(3); return if (d.all(Char::isDigit)) "${n.substringBeforeLast(' ')} ${n.substringAfterLast(' ')} $d" else "${n.substringBeforeLast(' ')} ($call)" }

    /** Coming in or just gone. Whoever only flies over is neither. */
    fun sort(l: List<Plane>, a: Airports.Airport): List<Flight> = l.mapNotNull { p ->
        val m = Geo.meters(p.at, a.at)
        if (p.ground) return@mapNotNull null
        val away = Math.abs(Geo.turn(p.track, Geo.bearing(p.at, a.at)))
        val k = when {
            p.toCode == a.iata && p.fromCode != a.iata -> Kind.LANDING
            p.fromCode == a.iata && p.toCode != a.iata && p.toCode.isNotEmpty() -> Kind.LEFT
            p.toCode.isNotEmpty() -> null
            p.feet < 14_000 && p.climb < -200 && away < 110 && m < 75_000 -> Kind.LANDING
            p.feet < 14_000 && p.climb > 300 && away > 60 && m < 60_000 -> Kind.LEFT
            else -> null
        } ?: return@mapNotNull null
        Flight(p, k, m)
    }.sortedBy { it.meters }

    fun around(a: Airports.Airport): List<Flight> {
        val l = parse(JSONObject(Http.text("https://api.adsb.lol/v2/point/%.4f/%.4f/90".format(Locale.US, a.at.lat, a.at.lon))))
        try { routes(l) } catch (e: java.io.IOException) { /* without from and to */ } catch (e: org.json.JSONException) { }
        return sort(l, a)
    }

    private val known = ConcurrentHashMap<String, List<String>>()
    private fun routes(l: List<Plane>) {
        val ask = l.filter { !known.containsKey(it.call) }.take(60)
        if (ask.isNotEmpty()) read(Http.text("https://api.adsb.lol/api/0/routeset", JSONObject().put("planes", JSONArray(ask.map { JSONObject().put("callsign", it.call).put("lat", it.at.lat).put("lng", it.at.lon) })).toString()))
        for (p in ask) known.putIfAbsent(p.call, emptyList())
        for (p in l) known[p.call]?.takeIf { it.size == 4 }?.let { p.fromCode = it[0]; p.from = it[1]; p.toCode = it[2]; p.to = it[3] }
    }
    fun read(s: String) { for (r in JSONArray(s).objects()) { val a = r.list("_airports"); if (a.size >= 2 && r.optBoolean("plausible", true)) known[r.str("callsign")] = listOf(a.first().str("iata"), a.first().str("location").ifEmpty { a.first().str("name") }, a.last().str("iata"), a.last().str("location").ifEmpty { a.last().str("name") }) } }
}

/** Live running of trains from RailRadar, with the user's own free key (500 questions a month). */
object Rail {
    private const val API = "https://api.railradar.in/v1"
    class Live(val late: Int, val updated: Long, val spot: Run.Spot?, val words: String, val actual: Map<String, Pair<Int, String>>)

    fun train(key: String, r: Run, day: String): Live = parse(JSONObject(Http.send("GET", "$API/trains/${r.number}/live?date=$day&haltsOnly=true", null, key)).getJSONObject("data"), r)

    private fun time(s: String): Long? = try { if (s.isEmpty()) null else OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (e: java.time.format.DateTimeParseException) { null }

    fun parse(d: JSONObject, r: Run): Live {
        val late = d.optInt("delayMinutes")
        val up = time(d.str("lastUpdatedAt")) ?: System.currentTimeMillis()
        val here = d.optJSONObject("currentLocation")
        val route = d.list("route")
        // The two services list different stops, so places are matched by station code.
        fun index(code: String) = r.stops.indexOfFirst { it.code == code && code.isNotEmpty() }
        val km = route.associate { it.str("stationCode") to it.optDouble("distance", Double.NaN) }
        val at = here?.str("stationCode") ?: ""
        val x = here?.optDouble("distanceFromOriginKm", Double.NaN) ?: Double.NaN
        val spot = when {
            here == null -> null
            index(at) >= 0 && here.str("status").startsWith("at") -> Run.Spot(index(at), 0.0, late, Run.How.SERVER, up, here.optDouble("speedKmh", -1.0))
            !x.isNaN() -> {
                val on = r.stops.indices.filter { km[r.stops[it].code]?.isNaN() == false }
                val a = on.lastOrNull { km[r.stops[it].code]!! <= x + .5 }
                val b = on.firstOrNull { km[r.stops[it].code]!! > x + .5 }
                if (a == null) null else if (b == null) Run.Spot(a, 0.0, late, Run.How.SERVER, up) else { val p = km[r.stops[a].code]!!; val q = km[r.stops[b].code]!!; Run.Spot(a, ((x - p) / (q - p)).coerceIn(0.01, .99), late, Run.How.SERVER, up, here.optDouble("speedKmh", -1.0)) }
            }
            index(at) >= 0 -> Run.Spot(index(at), 0.0, late, Run.How.SERVER, up)
            else -> null
        }
        val actual = HashMap<String, Pair<Int, String>>()
        for (s in route) if (s.str("status") in setOf("departed", "at-station", "reached", "arrived")) (time(s.str("actualDeparture")) ?: time(s.str("actualArrival")))?.let { actual[s.str("stationCode")] = Math.floor(r.minute(it)).toInt() to s.str("platform") }
        val w = when (d.str("status")) { "cancelled" -> "Cancelled"; "not-started" -> "Has not started yet"; "completed", "terminated", "arrived" -> "Has arrived"; else -> here?.str("stationName")?.takeIf { it.isNotEmpty() }?.let { (if (here.str("status").startsWith("at")) "At " else "Left ") + it } ?: "" }
        return Live(late, up, spot, w, actual)
    }

    class Call(val number: String, val name: String, val to: String, val minute: Int, val expected: Int, val late: Int, val platform: String, val state: String)
    fun station(key: String, code: String): List<Call> = parseStation(JSONObject(Http.send("GET", "$API/stations/$code/live?hours=4", null, key)).getJSONObject("data"))
    fun parseStation(d: JSONObject): List<Call> = d.list("trains").map { x ->
        val t = x.getJSONObject("train"); val s = x.getJSONObject("stop"); val l = x.optJSONObject("live") ?: JSONObject()
        val m = clock(s.str("departure").ifEmpty { s.str("arrival") })
        val late = l.optInt("delayMinutes")
        Call(t.str("number"), t.str("name"), t.str("destination"), m, if (m < 0) m else (m + late) % 1440, late, s.str("platform"), l.str("type"))
    }.filter { it.state != "departed" && it.minute >= 0 }
}
