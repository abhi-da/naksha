package app.naksha.ui

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.Buses
import app.naksha.net.Flights
import java.util.Calendar

/** Runs [f] again and again while the page is on the screen. A page has one such clock. */
fun Page.every(ms: Long, f: () -> Unit) {
    clock?.let { s.removeCallbacks(it) }
    val r = object : Runnable { override fun run() { if (s.page !== this@every) return; if (s.windowVisibility == View.VISIBLE) f(); s.postDelayed(this, ms) } }
    clock = r
    s.postDelayed(r, ms)
}

private fun soon(m: Int) = if (m < 1) "now" else if (m < 60) "$m min" else Fmt.duration(m * 60.0)

/** Stations, bus stops and airports around you. The nearest always show, however far away they are. */
class HubPage(s: Shell, private var tab: String) : Page(s) {
    override val start = 1
    private val here = s.me ?: s.map.center
    private var job: Bg.Job? = null
    private var stops: List<Buses.Stop>? = null
    private var stands: List<Buses.Stop> = emptyList()
    private var mapped: List<Place> = emptyList()   // from the map, where no bus service is known
    private var buses: List<Buses.Bus> = emptyList()
    private var trouble = ""

    private class Spot(val name: String, val at: LL, val sub: String, val metro: Boolean, val m: Double)

    override fun head() = c.col {
        put(c.row {
            put(c.text("Near you", 25, l.ink, Kit.strong, 1), weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40)
        }, MATCH, l = 20, r = 16)
        put(c.chips { for ((k, n, i) in listOf(Triple("train", "Trains", "train"), Triple("bus", "Buses", "bus"), Triple("air", "Airports", "plane"))) put(c.chip(n, i, tab == k) { tab = k; load(); show() }, r = 8) }, MATCH, t = 14)
    }

    /** From the timetables on the phone, so it needs no connection. */
    private fun stations(): List<Spot> {
        val now = Calendar.getInstance()
        val city = s.trainsAt(here)?.let { t ->
            t.stations.map { it to Geo.meters(it.at, here) }.sortedBy { it.second }.distinctBy { it.first.name to it.first.metro }.take(14).map { (x, m) ->
                val next = t.departures(x, Trains.weekday(now), Trains.minute(now), 60).firstOrNull()
                Spot(x.name, x.at, t.linesAt(x).joinToString(", ") { it.name.substringBefore(" (") } + (next?.let { "  ·  ${it.to.name} ${if (it.minute < 1) "now" else "in " + soon(it.minute)}" } ?: ""), x.metro, m)
            }
        } ?: emptyList()
        val far = s.india?.near(here, 250_000.0)?.filter { (x, _) -> city.none { !it.metro && Geo.meters(it.at, x.at!!) < 900 } }?.take(8)?.map { (x, m) -> Spot(x.name, x.at!!, "Long-distance trains", false, m) } ?: emptyList()
        return (city + far).sortedBy { it.m }.groupBy { it.metro }.let { g -> (g[false] ?: emptyList()).take(8) + (g[true] ?: emptyList()).take(6) }
    }

    private fun place(x: Spot) = Place(x.name + if (x.metro) " metro station" else " station", x.at, "station")

    override fun body() = c.col {
        when (tab) {
            "train" -> {
                val v = stations()
                if (v.isEmpty()) put(c.text("Looking for stations…", 16, l.ink2), l = 20, t = 14, b = 20)
                for ((metro, g) in v.groupBy { it.metro }) { put(c.heading(if (metro) "Metro stations" else "Railway stations"), MATCH, t = 10, b = 4); for (x in g) put(c.item(if (x.metro) "metro" else "train", x.name, x.sub, c.text(Fmt.distance(x.m), 14.5, l.ink2)) { s.go(PlacePage(s, place(x), true)) }, MATCH) }
                put(c.item("search", "Find a train", "By name or number") { s.go(RailPage(s)) }, MATCH, t = 8)
            }
            "bus" -> {
                val v = stops
                if (v == null) { put(c.text(trouble.ifEmpty { "Looking for bus stops…" }, 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14); if (trouble.isNotEmpty()) put(c.link("Try again") { load() }, l = 10); return@col }
                for (x in mapped) put(c.item("bus", x.name, "From the map", c.text(Fmt.distance(Geo.meters(here, x.at)), 14.5, l.ink2)) { s.go(PlacePage(s, x, true)) }, MATCH)
                if (v.isEmpty() && mapped.isEmpty()) put(c.text("No bus stop is known within about 40 km.", 16, l.ink2), l = 20, t = 14, b = 14)
                for (x in v) put(c.item("bus", x.name, x.routes.take(6).joinToString(", ") + if (x.more > 0 || x.routes.size > 6) " and ${x.more + maxOf(0, x.routes.size - 6)} more" else "", c.text(Fmt.distance(Geo.meters(here, x.at)), 14.5, l.ink2)) { s.go(PlacePage(s, stop(x), true)) }, MATCH)
                if (stands.isNotEmpty()) { put(c.heading("State buses (ST)"), MATCH, t = 14, b = 4); for (x in stands) put(c.item("bus", x.name, "MSRTC bus stand", c.text(Fmt.distance(Geo.meters(here, x.at)), 14.5, l.ink2)) { s.go(PlacePage(s, stop(x), true)) }, MATCH) }
                if (buses.isNotEmpty()) put(c.text("${buses.size} buses with GPS near you are on the map.", 14.5, l.ink2), MATCH, l = 20, r = 20, t = 12)
                put(c.text("Buses: the operators, via reclaim.city", 13.5, l.ink3), l = 20, t = 8, b = 8)
            }
            else -> {
                val v = s.airports?.near(here, 6)
                if (v == null) put(c.text("Looking for airports…", 16, l.ink2), l = 20, t = 14, b = 20)
                else for ((a, m) in v) put(c.item("plane", a.name, "${a.iata}, ${a.city}", c.text(Fmt.distance(m), 14.5, l.ink2)) { s.go(PlacePage(s, Place(a.name, a.at, "aerodrome", a.city), true)) }, MATCH)
            }
        }
    }

    private fun stop(x: Buses.Stop) = Place(x.name, x.at, if (x.system == Buses.MSRTC) "bus_station" else "bus_stop")

    private fun pins(): List<Place> = when (tab) {
        "train" -> stations().map { place(it).copy(name = it.name, role = "train") }
        "bus" -> (stops ?: emptyList()).map { stop(it) } + mapped + buses.map { Place(it.route, it.at, "live", role = "bus") }
        else -> s.airports?.near(here, 6)?.map { Place(it.first.iata, it.first.at, "aerodrome", role = "plane") } ?: emptyList()
    }

    private fun show() { s.refresh(this); val p = pins(); s.map.pins(p, null); val near = p.filter { it.kind != "live" }.take(5).map { it.at }; if (near.isNotEmpty()) s.map.fit(near + here) }

    private fun load() {
        when (tab) {
            "train" -> { s.withTrains(here) { if (s.page === this) show() }; s.withIndia { if (s.page === this) show() } }
            "air" -> s.withAirports { if (s.page === this) show() }
            else -> if (stops == null) {
                trouble = ""
                job?.cancel()
                job = Bg.run({
                    // Towns without a bus service in the data still have their stands on the map.
                    val a = if (Buses.served(here)) runCatching { Buses.merge(Buses.stops(here), here) }.getOrElse { if (it is app.naksha.net.HttpError) emptyList() else throw it } else emptyList()
                    if (a.isEmpty()) { val k = app.naksha.net.Services.categories.first { it.id == "bus" }; mapped = runCatching { app.naksha.net.Around.mapped("bus", Box(here.lat - .012, here.lon - .012, here.lat + .012, here.lon + .012)) }.getOrDefault(emptyList()).filter { it.name.isNotEmpty() }.sortedBy { Geo.meters(it.at, here) }.distinctBy { it.name }.take(12); for (d in listOf(.06, .35)) if (mapped.isEmpty()) mapped = app.naksha.net.Services.nearby(k, Box(here.lat - d, here.lon - d, here.lat + d, here.lon + d)).filter { it.name.isNotEmpty() }.sortedBy { Geo.meters(it.at, here) }.distinctBy { it.name }.take(12) }
                    val b = Buses.state(here)?.let { runCatching { Buses.stops(here, it) }.getOrNull() } ?: emptyList()
                    Triple(a.filter { it.system != Buses.MSRTC }, b.take(4), runCatching { Buses.around(here) }.getOrDefault(emptyList()))
                }) { r ->
                    r.onSuccess { (a, b, k) -> stops = a; stands = b; buses = k.filter { it.route.isNotEmpty() }; if (s.page === this) show() }
                    r.onFailure { trouble = s.problem(it) + ". Live buses need the internet."; s.refresh(this) }
                }
            }
        }
    }

    override fun shown() { s.map.routes(emptyList(), 0, null, null); load(); if (tab != "bus" || stops != null) show(); every(30_000) { if (tab == "bus" && stops != null) Bg.run({ Buses.around(here) }) { r -> r.onSuccess { k -> buses = k.filter { it.route.isNotEmpty() }; if (s.page === this) s.map.pins(pins(), null) } } else if (tab == "train") s.refresh(this) } }
    override fun gone() { job?.cancel() }
    override fun tapped(at: LL, place: Place?, route: Int) {
        if (place == null) return
        val b = buses.firstOrNull { it.route == place.name && Geo.meters(it.at, place.at) < 5 }
        if (place.kind == "live" && b != null) stops?.firstOrNull()?.let { s.go(BusPage(s, it.system, b.route)) }
        else if (tab == "train") s.go(PlacePage(s, stations().firstOrNull { it.name == place.name }?.let { place(it) } ?: place, true))
        else if (tab == "air") s.airports?.at(place.at)?.let { a -> s.go(PlacePage(s, Place(a.name, a.at, "aerodrome", a.city), true)) }
        else s.go(PlacePage(s, place, true))
    }
}

/** What leaves a bus stop. Green means a bus that is really being followed. */
fun Page.busBoard(into: LinearLayout, b: Buses.Board, all: Boolean, more: () -> Unit) = with(into) {
    put(c.heading(if (b.system == Buses.MSRTC) "State buses (ST)" else "Next buses"), MATCH, t = 14, b = 6)
    val go = b.calls.filter { !it.ends }
    val end = b.calls.filter { it.ends && it.live }
    if (go.isEmpty()) {
        if (b.lines.isEmpty()) put(c.text("No buses in the next hour and a half.", 16, l.ink2), MATCH, l = 16, r = 16, b = 8)
    }
    fun row(x: Buses.Call) = put(c.row {
        minimumHeight = dp(60)
        pad(16, 8)
        put(c.text(x.route, 15.5, l.onButton, Kit.strong, 1).apply { gravity = Gravity.CENTER; background = shape(l.button, 10); pad(8, 7); minWidth = dp(62); maxWidth = dp(104) }, r = 14)
        put(c.col {
            put(c.text(x.towards.ifEmpty { "Bus" }, 16.5, l.ink, Kit.medium, 1))
            val bits = listOf(if (x.live) (if (x.late > 1) "${x.late} min late" else if (x.late < -1) "${-x.late} min early" else "on time") else "by the timetable", if (x.ac) "AC" else "").filter { it.isNotEmpty() }
            put(c.text(bits.joinToString("  ·  "), 14.5, l.ink2, lines = 1), t = 3)
        }, weight = 1f)
        put(c.col {
            gravity = Gravity.END
            put(c.text(soon(x.inMinutes), 17, if (x.live) l.green else l.ink, Kit.strong, 1))
            put(c.text(if (x.live) "live" else Hours.clock(x.at), 13.5, if (x.live) l.green else l.ink2, Kit.medium, 1), t = 3)
        }, l = 10)
        background = touch(null)
        tap(null) { s.go(BusPage(s, b.system, x.route, x.towards)) }
    }, MATCH)
    for (x in go.take(if (all) 60 else 6)) row(x)
    if (!all && go.size > 6) put(c.link("More buses", more), l = 6)
    if (end.isNotEmpty()) { put(c.heading("Arriving, ends here"), MATCH, t = 14, b = 6); for (x in end.take(if (all) 20 else 3)) row(x) }
    val routes = b.lines.filter { !it.towards.equals(b.name, true) }
    if (routes.size > 1) {
        put(c.heading("All routes from here"), MATCH, t = 14, b = 4)
        for (x in routes.take(if (all) 200 else 5)) put(c.item(null, "${x.route}  ${x.towards}", if (x.every > 0) "Every ${x.every} min" else if (x.first >= 0) "At ${Hours.clock(x.first)}" else null) { s.go(BusPage(s, b.system, x.route, x.towards)) }, MATCH)
        if (!all && routes.size > 5) put(c.link("All ${routes.size} routes", more), l = 6)
    }
    put(c.text(if (b.system == Buses.MSRTC) "From an unofficial MSRTC timetable, via reclaim.city. Ask at the stand before a long journey." else (if (b.age in 0..180) "" else "No live positions now. ") + "Buses: the operators, via reclaim.city. The timetable is that of a weekday.", 13.5, l.ink3), MATCH, l = 16, r = 16, t = 4, b = 10)
}

/** One bus route: its stops, and the buses that are on it now. */
@SuppressLint("SetTextI18n")
class BusPage(s: Shell, private val system: String, private val route: String, private val towards: String = "") : Page(s) {
    override val start = 1
    private var ways: List<Buses.Way> = emptyList()
    private var pick = 0
    private var live: List<Buses.Bus> = emptyList()
    private var state = "Looking up the route…"

    override fun head() = c.col {
        put(c.row {
            put(c.text(route, 19, l.onButton, Kit.strong, 1).apply { background = shape(l.button, 10); pad(12, 8) }, r = 12)
            put(c.col {
                put(c.text(ways.getOrNull(pick)?.towards?.let { "to $it" } ?: "Bus", 18, l.ink, Kit.strong, 2))
                put(c.text(if (live.isEmpty()) "No bus shares its position now" else "${live.size} ${if (live.size == 1) "bus" else "buses"} on the way now", 15, if (live.isEmpty()) l.ink2 else l.green, Kit.medium, 1), t = 4)
            }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 8)
        }, MATCH, l = 20, r = 16)
        if (ways.size > 1) put(c.chips { ways.forEachIndexed { i, w -> put(c.chip("to ${w.towards}", null, i == pick) { pick = i; draw(true) }, r = 8) } }, MATCH, t = 12)
    }

    override fun body() = c.col {
        val w = ways.getOrNull(pick) ?: run { put(c.text(state, 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 20); return@col }
        if (w.first >= 0) put(c.text("${Hours.clock(w.first)} to ${Hours.clock(w.last)}  ·  ${w.trips} a day" + (if (w.rough) "  ·  minutes are estimates" else ""), 15.5, l.ink2), l = 20, b = 6)
        val at = live.mapNotNull { b -> w.stops.indices.minByOrNull { Geo.meters(w.stops[it].at, b.at) }?.takeIf { Geo.meters(w.stops[it].at, b.at) < 1200 } }.toSet()
        w.stops.forEachIndexed { i, x ->
            put(c.row {
                minimumHeight = dp(50)
                pad(20, 0, 16, 0)
                put(LineDot(c, l.button, i == 0, i == w.stops.size - 1), 22, 50, r = 14)
                put(c.text(x.name, 16.5, l.ink, Kit.medium, 1), weight = 1f)
                if (i in at) put(c.icon("bus", 20, l.green), 20, 20, r = 10)
                put(c.text(if (i == 0) "" else "${x.minute} min", 14.5, l.ink2, lines = 1))
                background = touch(null)
                tap(null) { s.go(PlacePage(s, Place(x.name, x.at, "bus_stop"), true)) }
            }, MATCH)
        }
    }

    private fun draw(fit: Boolean) {
        s.refresh(this)
        val w = ways.getOrNull(pick)
        if (w != null) { s.map.sketch(w.stops.map { it.at }); if (fit) s.map.fit(w.stops.map { it.at }) }
        s.map.pins(live.map { Place("${it.id}, ${if (it.age < 60) "just now" else "${it.age / 60} min ago"}", it.at, "live", role = "bus") }, null)
    }

    private fun follow() = Bg.run({ Buses.running(system, route) }) { r -> r.onSuccess { live = it; if (s.page === this) draw(false) } }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        if (ways.isEmpty()) Bg.run({ Buses.route(system, route) }) { r ->
            if (s.page !== this) return@run
            r.onSuccess { ways = it; pick = it.indexOfFirst { w -> w.towards == towards }.coerceAtLeast(0); if (it.isEmpty()) state = "The stops of this route are not known."; draw(true) }
            r.onFailure { state = s.problem(it); s.refresh(this) }
        } else draw(true)
        if (system != Buses.MSRTC) { follow(); every(20_000) { follow() } }
    }
    override fun gone() { s.map.sketch(emptyList()) }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place != null && place.kind != "live") s.go(PlacePage(s, place)) }
}

/** Planes that are coming in, and those that have just left. */
fun Page.flightBoard(into: LinearLayout, f: List<Flights.Flight>, a: Airports.Airport) = with(into) {
    for ((k, title) in listOf(Flights.Kind.LANDING to "Coming in", Flights.Kind.LEFT to "Just left")) {
        val v = f.filter { it.kind == k }.take(10)
        put(c.heading(title), MATCH, t = 14, b = 6)
        if (v.isEmpty()) put(c.text(if (k == Flights.Kind.LANDING) "No plane is on its way in within 150 km." else "No plane has left in the last minutes.", 16, l.ink2), MATCH, l = 16, r = 16, b = 6)
        for (x in v) put(c.item("plane", (if (k == Flights.Kind.LANDING) x.p.from.ifEmpty { "" }.let { if (it.isEmpty()) x.p.number else "From $it" } else x.p.to.let { if (it.isEmpty()) x.p.number else "To $it" }),
            listOf(x.p.number.takeIf { (if (k == Flights.Kind.LANDING) x.p.from else x.p.to).isNotEmpty() } ?: "", "${Fmt.distance(x.meters)} away", "${x.p.feet / 100 * 100} ft").filter { it.isNotEmpty() }.joinToString("  ·  "),
            if (k == Flights.Kind.LANDING && x.meters < 120_000 && x.minutes > 0) c.text("~${x.minutes} min", 16, l.ink, Kit.strong, 1) else null), MATCH)
    }
    put(c.item("web", "Timetable and gates", "Search the web") { s.web("https://duckduckgo.com/?q=" + app.naksha.net.Http.q("${a.name} flight arrivals departures")) }, MATCH, t = 4)
    put(c.text("Only planes in the air now, from adsb.lol (open data). Delays, gates and later flights are not in it. For your own flight, ask the airline.", 13.5, l.ink3), MATCH, l = 16, r = 16, t = 6, b = 10)
}
