package app.naksha.ui

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.naksha.core.*
import app.naksha.nav.Trip
import app.naksha.net.Bg
import app.naksha.net.Buses
import app.naksha.net.Services
import app.naksha.net.Ways

fun modeIcon(m: Mode) = when (m) { Mode.MIX -> "wand"; Mode.CAR -> "car"; Mode.BIKE -> "moto"; Mode.WALK -> "walk"; Mode.CYCLE -> "cycle"; Mode.TRAIN -> "train"; Mode.BUS -> "bus" }

/** Directions. Every way of travelling shows its time at once, so there is nothing to switch between to compare. */
@SuppressLint("SetTextI18n")
class RoutePage(s: Shell, to: Place, from: Place? = null, known: List<Route>? = null, via: List<Place> = emptyList()) : Page(s) {
    private val stops: MutableList<Place?> = (listOf(from ?: s.me?.let { Place("Your location", it, "me") }) + via + to).toMutableList()
    private val found = HashMap<Mode, List<Route>>()
    private val failed = HashMap<Mode, String>()
    private var pick = 0
    private var steps = false
    private var job: Bg.Job? = null
    private var round = 0
    private val wished = s.mode // the timetable may still be loading when the page opens

    /** When you want to be there, as minutes from the start of today. Null means: leave now. */
    private var deadline: Int? = null
    private var lastTrain = false
    private var rail: List<India.Trip> = emptyList()                  // long-distance trains, when no local train goes there
    private var allRail = false
    private var rain: Rain.Advice? = null
    private var usual: Pace.Guess? = null
    private var checked: Route? = null
    private var lit: Boolean? = null                                  // your choice on this page; otherwise the clock decides
    private var shine: Pair<Double, Double>? = null

    private fun ends(): Pair<Place, Place>? = stops.filterNotNull().takeIf { it.size == 2 && stops.size == 2 }?.let { it[0] to it[1] }
    private fun net(): Trains? = ends()?.let { (a, b) -> s.trainsAt(a.at)?.takeIf { it.covers(a.at, b.at) } }

    private fun modes(): List<Mode> = listOfNotNull(Mode.MIX.takeIf { ends() != null && (net() != null || bus()) }, Mode.TRAIN.takeIf { net() != null || rail.isNotEmpty() && ends() != null }, Mode.BUS.takeIf { bus() }) + Mode.entries.filter { it.road }
    /** City buses, in India, for trips that a bus would make. */
    private fun bus() = ends()?.let { (a, b) -> Buses.served(a.at) && Buses.served(b.at) && Geo.meters(a.at, b.at) in 700.0..45_000.0 } == true

    init { known?.takeIf { it.isNotEmpty() }?.let { found[it[0].mode] = it } }

    private val routes get() = found[s.mode] ?: emptyList()
    private val route get() = routes.getOrNull(pick)
    private fun complete() = stops.all { it != null }

    override fun head() = c.col {
        // Where from, where to
        put(c.row {
            gravity = Gravity.TOP
            put(c.col {
                background = shape(l.fill, 18)
                stops.forEachIndexed { i, p ->
                    put(c.row {
                        put(StopDot(c, i == 0, i == stops.size - 1), 44, MATCH)
                        put(c.text(p?.name ?: if (i == 0) "Where from?" else "Where to?", 17, if (p == null) l.ink3 else l.ink, Kit.medium, 1), weight = 1f)
                        if (stops.size > 2 && i > 0) put(c.round("close", "Remove ${p?.name ?: "stop"}", 16, 0, l.ink2, 18) { stops.removeAt(i); again() }, 40, 44)
                        background = touch(null, 18)
                        tap("Change " + if (i == 0) "start" else "stop") { change(i) }
                    }, MATCH, 46)
                    if (i < stops.size - 1) put(c.gapLine(44))
                }
            }, weight = 1f)
            put(c.col {
                put(c.round("swap", "Swap start and end", 20, 0) { stops.reverse(); again() }, 44, 46)
                if (stops.size < 8) put(c.round("plus", "Add a stop", 20, 0) { s.go(SearchPage(s, "", "Add a stop", true) { p -> stops.add(stops.size - 1, p); s.back(); again() }) }, 44, 46)
            }, l = 4)
        }, MATCH, l = 16, r = 8)
        // All ways of travelling, with their times
        put(c.chips(12) {
            val all = modes()
            val wide = ((s.width - dp(24)) / Kit.density / all.size).coerceAtLeast(56f * c.resources.configuration.fontScale.coerceAtLeast(1f))
            for (m in all) {
                val on = m == s.mode
                val fg = if (on) l.onButton else l.ink
                val t = found[m]?.firstOrNull()?.let { Fmt.duration(it.seconds) } ?: if (m == Mode.TRAIN && net() == null && rail.isNotEmpty()) Fmt.duration(rail.minOf { it.minutes } * 60.0) else if (failed[m] != null) "–" else if (complete()) "···" else ""
                put(c.col {
                    gravity = Gravity.CENTER
                    background = touch(if (on) shape(l.button, 16) else null, 16)
                    put(c.icon(modeIcon(m), 24, fg), 24, 24)
                    put(c.text(t.ifEmpty { m.label }, 14.5, if (on) fg else l.ink2, Kit.strong, 1), t = 4)
                    isSelected = on
                    tap("${m.label}, $t") { if (s.mode != m) { s.mode = m; pick = 0; steps = false; show(); load() } }
                }, wide.toInt(), 60)
            }
        }, MATCH, t = 10)
        val r = route
        if (long()) {
            put(c.text("${rail.size} direct ${if (rail.size == 1) "train" else "trains"}", 26, l.ink, Kit.strong, 1), l = 20, t = 16)
            put(c.text("Quickest ${Fmt.duration(rail.minOf { it.minutes } * 60.0)}  ·  today and tomorrow", 16, l.ink2, Kit.medium, 1), l = 20, t = 6)
        } else if (r != null) {
            put(c.row {
                gravity = Gravity.BOTTOM
                put(c.text(Fmt.duration(r.seconds), 34, l.ink, Kit.number, 1))
                put(c.text(r.journey?.let { j -> Hours.clock(j.leave % 1440) + " – " + Hours.clock(j.arrive % 1440) } ?: r.door?.let { b -> Hours.clock(b.leave % 1440) + " – " + (if (b.rough) "about " else "") + Hours.clock(b.arrive % 1440) } ?: r.bus?.let { b -> Hours.clock(b.leave % 1440) + " – " + (if (b.rough) "about " else "") + Hours.clock(b.arrive % 1440) } ?: (Fmt.distance(r.meters) + "  ·  " + (deadline?.let { d -> "leave by " + Hours.clock(Math.floorMod(leaveBy(r, d), 1440)) } ?: ("there by " + s.arrival(r.seconds)))), 16, l.ink2, Kit.medium, 1), weight = 1f, l = 10, b = 4)
            }, MATCH, l = 20, r = 16, t = 14)
            val j = r.journey
            if (j != null) put(c.row {
                val first = j.rides.first()
                put(c.button("Go to ${first.from} station", "go_on") { net()?.stations?.getOrNull(first.a)?.let { x -> s.mode = if (j.legs[0].meters <= Trains.WALK) Mode.WALK else Mode.CAR; s.go(RoutePage(s, Place(x.name + " station", x.at, "station"), stops[0])) } }, 0, 52, 1f)
            }, MATCH, l = 16, r = 16, t = 12)
            else if (r.door != null) put(c.row {
                val x = r.door.legs.first()
                val foot = x.kind == Door.Kind.WALK
                val way = if (foot || x.kind == Door.Kind.RIDE) x else null
                if (way != null && way.to.isNotEmpty() && way.line.size > 1) put(c.button(if (foot) "Walk to ${way.to}" else "Go to ${way.to}", if (foot) "walk" else "car") { s.mode = if (foot) Mode.WALK else Mode.CAR; s.go(RoutePage(s, Place(way.to, way.line.last(), "station"), stops[0])) }, 0, 52, 1f)
            }, MATCH, l = 16, r = 16, t = 12)
            else if (r.bus != null) put(c.row {
                val first = r.bus.rides.first()
                put(c.button("Walk to ${first.from}", "walk") { val at = r.line.getOrNull(1) ?: return@button; s.mode = Mode.WALK; s.go(RoutePage(s, Place(first.from, at, "bus_stop"), stops[0])) }, 0, 52, 1f)
            }, MATCH, l = 16, r = 16, t = 12)
            else put(c.row {
                val here = stops[0]?.kind == "me"
                put(c.button(if (here) "Start" else "Preview", if (here) "go_on" else "play") { begin(!here) }, 0, 52, 1f)
                if (here) put(c.round("play", "Practise this trip without moving") { begin(true) }, 52, 52, l = 8)
                put(c.round("list", "Show the steps") { steps = !steps; s.refresh(this@RoutePage); if (steps) s.sheet.rise(2) }, 52, 52, l = 8)
            }, MATCH, l = 16, r = 16, t = 12)
        } else {
            val bad = failed[s.mode]
            put(c.row {
                minimumHeight = dp(84)
                put(c.text(if (!complete()) "Choose where to start" else bad ?: "Finding the way…", 17, if (bad != null) l.ink else l.ink2, Kit.medium), weight = 1f)
                if (bad != null) put(c.link("Try again") { failed.clear(); load(); show() })
            }, MATCH, l = 20, r = 10, t = 6)
        }
    }

    override fun body() = c.col {
        val r = route
        if (long()) { railList(); return@col }
        if (r != null) extras(r)
        if (r?.door != null) { door(r.door); return@col }
        if (r?.journey != null) { journey(r.journey); return@col }
        if (r?.bus != null) { busTrip(r.bus); return@col }
        if (r != null && steps) { stepList(r); return@col }
        if (routes.size > 1) {
            put(c.heading("Other ways"), MATCH, t = 8, b = 2)
            routes.forEachIndexed { i, x -> if (i != pick) put(c.item(null, Fmt.duration(x.seconds) + (if (x.via.isNotEmpty()) " via ${x.via}" else ""), about(x, r)) { pick = i; show() }, MATCH) }
        }
        if (r != null && about(r, null).isNotEmpty()) put(c.item("road", about(r, null), if (r.via.isNotEmpty()) "Mostly on ${r.via}" else null), MATCH)
        if (r != null && r.heights.size > 3 && r.heights.max() - r.heights.min() > 8) {
            put(c.heading("${r.climb.toInt()} m of climbing", c.text("${r.heights.min().toInt()} to ${r.heights.max().toInt()} m", 14.5, l.ink2)), MATCH, t = 14, b = 8)
            put(HeightView(c, r.heights), MATCH, l = 16, r = 16)
        }
        put(c.heading("Avoid"), MATCH, t = 16, b = 10)
        val o = s.options
        put(c.chips {
            if (s.mode.driving) {
                put(c.chip("Tolls", null, o.noTolls) { s.options = Services.Options(!o.noTolls, o.noHighways, o.noFerries); again() }, r = 8)
                put(c.chip("Highways", null, o.noHighways) { s.options = Services.Options(o.noTolls, !o.noHighways, o.noFerries); again() }, r = 8)
            }
            put(c.chip("Ferries", null, o.noFerries) { s.options = Services.Options(o.noTolls, o.noHighways, !o.noFerries); again() })
        }, MATCH, b = 6)
        if (s.mode == Mode.WALK) {
            put(c.heading("Prefer"), MATCH, t = 12, b = 10)
            put(c.chips { put(c.chip("Lit roads", "moon", bright()) { lit = !bright(); found.remove(Mode.WALK); failed.remove(Mode.WALK); shine = null; checked = null; pick = 0; show(); load() }) }, MATCH, b = 6)
        }
        if (r != null) { google(); if (stops.size > 3 && complete()) put(c.item("wand", "Put the stops in the best order") { order() }, MATCH) }
        put(c.text(if (r?.offline == true) "Worked out on the phone, for ordinary traffic." else "Times are for clear roads, without traffic.", 14.5, l.ink2), MATCH, l = 16, r = 16, t = 12, b = 8)
    }

    /** After dark, roads marked as lit come first. */
    private fun bright() = lit ?: when (s.prefs.text("lit", "auto")) { "on" -> true; "off" -> false; else -> s.dark(stops.firstOrNull()?.at ?: s.map.center) }

    /** The whole trip from door to door, then the other ways to do it. */
    private fun LinearLayout.door(d: Door.Trip) {
        for (x in d.legs) when (x.kind) {
            Door.Kind.WALK -> if (x.end > x.begin && (x.meters > 60 || x.to.isNotEmpty())) put(c.item("walk", "Walk" + if (x.to.isEmpty()) " to the end" else " to ${x.to}", "${x.end - x.begin} min, ${Fmt.distance(x.meters)}"), MATCH)
            Door.Kind.RIDE -> put(c.item("car", x.vehicle + if (x.to.isEmpty()) " to the end" else " to ${x.to}", "About ${x.end - x.begin} min, ${Fmt.distance(x.meters)}", x.rupees?.let { c.text("₹$it", 16, l.ink, Kit.strong) }) { if (x.line.size > 1) { s.mode = Mode.CAR; s.go(RoutePage(s, Place(x.to.ifEmpty { stops.last()!!.name }, x.line.last()), Place(x.from.ifEmpty { stops[0]!!.name }, x.line.first(), if (x.from.isEmpty()) stops[0]!!.kind else ""))) } }, MATCH)
            Door.Kind.BUS -> put(c.row {
                gravity = Gravity.TOP
                pad(16, 8)
                val b = x.bus!!
                put(c.icon("bus", 21, l.onButton).apply { background = shape(l.button, 20) }, 40, 40, r = 14)
                put(c.col {
                    put(c.text("${Hours.clock(x.begin % 1440)}  ${x.from}", 17, l.ink, Kit.strong, 1))
                    put(c.text("Bus ${b.bus} to ${b.towards}", 15.5, l.ink, Kit.medium, 2), t = 5)
                    put(c.text(listOf("${b.stops} ${if (b.stops == 1) "stop" else "stops"}", (if (d.rough) "about " else "") + Fmt.duration((x.end - x.begin) * 60.0), if (b.every > 0) "about every ${b.every} min" else "", x.rupees?.let { "up to ₹$it" } ?: "").filter { it.isNotEmpty() }.joinToString("  ·  "), 15, l.ink2, lines = 2), t = 4)
                    put(c.text("${Hours.clock(x.end % 1440)}  ${x.to}", 17, l.ink, Kit.strong, 1), t = 8)
                }, weight = 1f)
                background = touch(null); tap(null) { s.go(BusPage(s, x.system, b.bus, b.towards)) }
            }, MATCH)
            Door.Kind.RAIL -> x.rail?.let { rail(it) }
        }
        google()
        if (routes.size > 1) {
            put(c.heading("Other ways to go"), MATCH, t = 14, b = 4)
            routes.forEachIndexed { i, y -> val k = y.door; if (i != pick && k != null) put(c.item(null, "${Hours.clock(k.leave % 1440)} – ${Hours.clock(k.arrive % 1440)}  ·  ${Fmt.duration(y.seconds)}", (k.tags.take(2) + k.words()).joinToString("  ·  "), c.text(money(k), 15.5, l.ink, Kit.medium)) { pick = i; show() }, MATCH) }
        }
        val m = ends()?.let { (a, b) -> Fares.short(a.at, Geo.meters(a.at, b.at) * 1.35, Trains.minute(java.util.Calendar.getInstance())) }
        if (m != null && m.rupees < 1500) put(c.item("car", "${m.vehicle} all the way, about ₹${m.rupees}", "See “Car” for the time and the exact way") { s.mode = Mode.CAR; pick = 0; show(); load() }, MATCH)
        put(c.text("Trains and buses are from timetables, so delays are not known. Leave some room at every change. Fares are by the official rates.", 14, l.ink2), MATCH, l = 16, r = 16, t = 14, b = 8)
    }

    private fun money(k: Door.Trip) = if (k.rupees == 0 && !k.known) "" else (if (k.known) "₹" else "₹") + k.rupees + if (k.known) "" else "+"

    /** Legs of a train trip one under the other, then later choices. */
    private fun LinearLayout.journey(j: Trains.Journey) {
        for (x in j.legs) {
            val t = x.train
            if (t == null) {
                if (x.end - x.begin < 1) continue
                val foot = x.meters <= Trains.WALK
                put(c.item(if (foot) "walk" else "car", (if (foot) "Walk" else "Auto, bus or cab") + when { x.to.isEmpty() -> " to the end"; x.from.isEmpty() -> " to ${x.to} station"; else -> " to ${x.to} station" }, "About ${x.end - x.begin} min, ${Fmt.distance(x.meters)}"), MATCH)
            } else rail(x)
        }
        google()
        journeys()
    }

    private fun LinearLayout.rail(x: Trains.Leg) {
            val t = x.train!!
            put(c.row {
                gravity = Gravity.TOP
                pad(16, 8)
                val net = net()
                val line = net?.lines?.getOrNull(t.line)
                put(c.icon(if (line?.metro == true) "metro" else "train", 21, if (x.color != 0 && androidx.core.graphics.ColorUtils.calculateLuminance(x.color) > .42) 0xFF161B19.toInt() else -1).apply { background = shape(if (x.color != 0) x.color else l.button, 20) }, 40, 40, r = 14)
                put(c.col {
                    put(c.text("${Hours.clock(x.begin % 1440)}  ${x.from}", 17, l.ink, Kit.strong, 1))
                    put(c.text((if (line?.metro == true) "Towards" else (if (t.fast) "Fast" else "Slow") + " towards") + " ${x.towards}" + (if (t.ac) ", AC" else "") + (if (t.about) ", time is approximate" else ""), 15.5, l.ink, Kit.medium, 2), t = 5)
                    put(c.text("${line?.name ?: ""}  ·  ${x.stops} ${if (x.stops == 1) "stop" else "stops"}  ·  ${x.end - x.begin} min", 15, l.ink2, lines = 2), t = 4)
                    put(c.text("${Hours.clock(x.end % 1440)}  ${x.to}", 17, l.ink, Kit.strong, 1), t = 8)
                }, weight = 1f)
                if (net != null) { background = touch(null); tap(null) { val now = java.util.Calendar.getInstance(); val i = t.stops.indexOf(x.a); s.go(TrackPage(s, Run.of(net, t, x.begin - t.leave(i), now), false, net.line(t), t.stops.indexOf(x.b))) } }
                net?.stations?.getOrNull(x.b)?.let { st -> put(c.round("bell", "Wake me before ${x.to}", 20, 0, l.ink2, 22) { s.wakeCard(x.to, st.at, midnight() + x.end * 60_000L) }, 44, 44) }
            }, MATCH)
    }

    private fun LinearLayout.journeys() {
        if (routes.size > 1) {
            put(c.heading("Other trains"), MATCH, t = 14, b = 4)
            routes.forEachIndexed { i, x -> val k = x.journey; if (i != pick && k != null) put(c.item(null, "${Hours.clock(k.leave % 1440)} – ${Hours.clock(k.arrive % 1440)}  ·  ${Fmt.duration(x.seconds)}",
                k.rides.joinToString(", then ") { "${Hours.clock(it.begin % 1440)} ${if (it.color != 0 && net()?.lines?.getOrNull(it.train!!.line)?.metro == true) "metro" else if (it.train!!.fast) "fast" else "slow"} from ${it.from}" }) { pick = i; show() }, MATCH) }
        }
        put(c.text((if (net()?.city == "Mumbai") "Timetables: Western line September 2026, Harbour May 2026, Central October 2024, metro December 2026. Auto fares are for the day meter." else "Metro timetables of December 2026.") + " Delays are not known, and holidays can differ.", 14, l.ink2), MATCH, l = 16, r = 16, t = 14, b = 8)
    }

    private fun long() = s.mode == Mode.TRAIN && net() == null && rail.isNotEmpty() && ends() != null
    private fun midnight(): Long = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
    /** Your own experience counts more than the map's guess, once there is enough of it. */
    private fun likely(r: Route) = usual?.takeIf { checked === r && it.known >= .35 }?.seconds ?: r.seconds
    private fun leaveBy(r: Route, d: Int) = d - Math.ceil(likely(r) / 60).toInt()

    private fun trainRoutes(t: Trains, a: Place, b: Place): List<Route> {
        val now = java.util.Calendar.getInstance()
        val day = Trains.weekday(now)
        val m = Trains.minute(now)
        val d = deadline
        val j = if (lastTrain) listOfNotNull(t.lastOfNight(a.at, b.at, day, m)) else if (d != null) t.planBy(a.at, b.at, day, d, m) else t.plan(a.at, b.at, day, m)
        return j.map { x -> val line = x.legs.flatMap { it.line }; Route(Mode.TRAIN, x.rides.sumOf { q -> q.line.zipWithNext { p, z -> Geo.meters(p, z) }.sum() }, x.minutes * 60.0, line, emptyList(), false, false, false, listOf(b), emptyList(), listOf(line.size - 1), x) }
    }

    /** When to go, a reminder, what it costs, and what the sky will do. */
    private fun LinearLayout.extras(r: Route) {
        val j = r.journey
        val now = System.currentTimeMillis()
        warnings(s, app.naksha.net.Warnings.along(s.alerts, r.line, now, now + (r.seconds * 1000).toLong() + 3_600_000).filter { it.level != app.naksha.net.Warnings.Level.LOW }, " on the way")
        put(c.chips {
            val d = deadline
            put(c.chip(if (lastTrain) "Last train" else if (d == null) "Leave now" else "Be there by ${Hours.clock(d % 1440)}", "clock", d != null || lastTrain) { times() }, r = 8)
            val leave = j?.leave ?: r.door?.leave ?: r.bus?.leave ?: d?.let { leaveBy(r, it) }
            if (leave != null && midnight() + leave * 60_000L > System.currentTimeMillis() + 120_000) put(c.chip("Remind me", "bell") {
                val to = stops.last()!!.name
                val first = j?.rides?.first()
                val x = r.door
                s.hands.remind(midnight() + leave * 60_000L, to, if (x != null) "${x.words()}. You arrive at ${if (x.rough) "about " else ""}${Hours.clock(x.arrive % 1440)}." else if (first != null) "${Hours.clock(first.begin % 1440)} from ${first.from}, towards ${first.towards}. You arrive at ${Hours.clock(j.arrive % 1440)}." else if (r.bus != null) r.bus.rides.first().let { "Bus ${it.bus} at ${Hours.clock(it.begin % 1440)} from ${it.from}. You arrive at ${if (r.bus.rough) "about " else ""}${Hours.clock(r.bus.arrive % 1440)}." } else "${s.mode.label}, about ${Fmt.duration(likely(r))}.")
                s.say("I will remind you to leave at ${Hours.clock(leave % 1440)}")
            }, r = 8)
        }, MATCH, t = 4, b = 8)
        if (j != null) net()?.cost(j)?.let { k ->
            val bits = listOfNotNull(k.second?.takeIf { it > 0 }?.let { "local ₹$it" + (k.first?.let { f -> if (f > it) " (first class ₹$f)" else "" } ?: "") }, k.metro.takeIf { it > 0 }?.let { "metro ₹$it" }, k.auto.takeIf { it > 0 }?.let { "auto about ₹$it" })
            if (k.known && k.least > 0) put(c.item("rupee", "About ₹${k.least}", bits.joinToString(", ").replaceFirstChar { it.uppercase() }), MATCH)
        }
        r.door?.let { k -> if (k.rupees > 0 || k.tags.isNotEmpty()) put(c.item("rupee", (if (k.rupees > 0) "About ₹${k.rupees}" else "Fare not known") + if (k.known || k.rupees == 0) "" else " and the bus ticket", (k.tags.take(2) + (if (k.changes == 0) "no change" else if (k.changes == 1) "1 change" else "${k.changes} changes")).joinToString("  ·  ").replaceFirstChar { it.uppercase() }), MATCH) }
        if (s.mode == Mode.CAR && r.meters < 80_000) stops.first()?.at?.let { at -> Fares.area(at)?.let { a ->
            val q = Fares.quotes(at, r.meters, Trains.minute(java.util.Calendar.getInstance()))
            if (q.isNotEmpty()) put(c.item("rupee", q.joinToString("  ·  ") { "${it.vehicle} ₹${it.rupees}" }, "By the meter" + (if (q[0].night) ", with the night charge" else "") + ". ${a.name}, rate of ${a.since}") { s.go(FarePage(s, a, r.meters)) }, MATCH)
        } }
        shine?.takeIf { s.mode == Mode.WALK && checked === r }?.let { (yes, no) -> put(c.item("moon", if (yes < .05 && no > .5) "Nobody has marked the lights here" else "${Math.round(yes * 100)}% of the way is marked as lit", if (no > .15) "For ${Math.round(no * 100)}% nothing is known. Trust your eyes" else "From OpenStreetMap"), MATCH) }
        val u = usual?.takeIf { checked === r && it.known >= .35 }
        if (u != null && j == null && r.bus == null && r.door == null) put(c.item("recent", "For you usually ${Fmt.duration(u.seconds)}", "From your own trips at this hour"), MATCH)
        rain?.takeIf { checked === r }?.let { a -> put(c.item("rain", a.text.substringBefore(". "), a.text.substringAfter(". ", "").ifEmpty { null }), MATCH) }
        if (r.bumps.isNotEmpty() && s.mode == Mode.BIKE) put(c.item("warn", "${r.bumps.size} speed ${if (r.bumps.size == 1) "breaker" else "breakers"} on the way", "Those that are on the map"), MATCH)
        if (s.mode == Mode.BIKE && !r.offline && r.highway) put(c.item("warn", "This way uses an expressway", "Two-wheelers are banned on many. With the road data of your region Naksha avoids them") { s.go(AreasPage(s)) }, MATCH)
    }

    private fun times() = s.pop { close ->
        put(c.text("When?", 20, l.ink, Kit.strong), l = 12, b = 8)
        fun set(d: Int?, last: Boolean) { close(); deadline = d; lastTrain = last; for (m in listOf(Mode.MIX, Mode.TRAIN, Mode.BUS)) { found.remove(m); failed.remove(m) }; pick = 0; checked = null; show(); load() }
        put(c.item("go_on", "Leave now") { set(null, false) }.apply { pad(8, 7) }, MATCH)
        put(c.item("flag", "Be there by…", "Shows when you have to leave") {
            close()
            val now = Trains.minute(java.util.Calendar.getInstance())
            val at = deadline ?: ((now / 30 + 3) * 30)
            android.app.TimePickerDialog(c, dialogTheme(), { _, h, m -> val x = h * 60 + m; set(if (x < now) x + 1440 else x, false) }, at / 60 % 24, at % 60, Hours.clock24).show()
        }.apply { pad(8, 7) }, MATCH)
        if (net() != null) put(c.item("moon", "Last train tonight", "The latest that still gets you there") { s.mode = Mode.TRAIN; set(null, true) }.apply { pad(8, 7) }, MATCH)
        for ((t, x) in s.hands.bells()) put(c.item("bell", x, Hours.clock(java.util.Calendar.getInstance().apply { timeInMillis = t }.let { Trains.minute(it) }), c.link("Remove") { s.hands.unbell(t); close() }).apply { pad(8, 7) }, MATCH)
    }

    /** Rain and your own times, looked up once for the route that is chosen. */
    private fun check() {
        val r = route ?: return
        if (checked === r) return
        checked = r
        rain = null
        usual = null
        val now = java.util.Calendar.getInstance()
        val m = Trains.minute(now)
        s.freshAlerts { s.refresh(this) }
        shine = null
        if (s.mode == Mode.WALK && bright() && r.meters < 15_000) Bg.run({ Services.lit(r.line) }) { x -> if (checked === r) { shine = x.getOrNull(); if (shine != null) s.refresh(this) } }
        if (r.journey == null && r.bus == null && r.door == null) Bg.run({ s.hands.guess(r, now) }) { g -> if (checked === r) { usual = g.getOrNull(); if ((usual?.known ?: 0.0) >= .35) s.refresh(this) } }
        val spots = Rain.spots(r)
        val leave = r.journey?.leave ?: r.door?.leave ?: r.bus?.leave ?: deadline?.let { leaveBy(r, it) } ?: m
        if (leave - m > 600) return
        Bg.run({ Services.rain(spots.map { it.at }) }) { x -> if (checked === r) x.onSuccess { h -> rain = Rain.advise(spots, h, (leave - m / 60 * 60).coerceAtLeast(0) * 60.0) { k -> Hours.clock(Math.floorMod(leave + k, 1440)) }; if (rain != null) s.refresh(this) } }
    }

    private fun LinearLayout.google() {
        put(c.item("google", "Open in Google Maps", "The same trip there, with live traffic") {
            fun p(x: Place) = "%.6f,%.6f".format(java.util.Locale.US, x.at.lat, x.at.lon)
            val v = stops.filterNotNull()
            val how = when (s.mode) { Mode.CAR -> "driving"; Mode.BIKE -> "two-wheeler"; Mode.WALK -> "walking"; Mode.CYCLE -> "bicycling"; else -> "transit" }
            val u = "https://www.google.com/maps/dir/?api=1&destination=${p(v.last())}&travelmode=$how" + (if (v.first().kind == "me") "" else "&origin=${p(v.first())}") + if (v.size > 2) "&waypoints=" + v.drop(1).dropLast(1).joinToString("%7C") { p(it) } else ""
            s.hands.open(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).setPackage("com.google.android.apps.maps"))
        }, MATCH)
    }

    /** Each bus with its stops, times and how often it comes. */
    private fun LinearLayout.busTrip(b: BusTrip) {
        for (x in b.legs) if (x.bus.isEmpty()) { if (x.minutes > 0) put(c.item("walk", "Walk ${x.minutes} min", if (x.meters > 0) Fmt.distance(x.meters) else null), MATCH) }
        else put(c.row {
            gravity = Gravity.TOP
            pad(16, 8)
            put(c.icon("bus", 21, l.onButton).apply { background = shape(l.button, 20) }, 40, 40, r = 14)
            put(c.col {
                put(c.text("${Hours.clock(x.begin % 1440)}  ${x.from}", 17, l.ink, Kit.strong, 1))
                put(c.text("Bus ${x.bus} to ${x.towards}", 15.5, l.ink, Kit.medium, 2), t = 5)
                put(c.text(listOf("${x.stops} ${if (x.stops == 1) "stop" else "stops"}", (if (b.rough) "about " else "") + Fmt.duration((x.end - x.begin) * 60.0), if (x.every > 0) (if (b.rough && x !== b.rides[0]) "every ${x.every} min" else "about every ${x.every} min") else "").filter { it.isNotEmpty() }.joinToString("  ·  "), 15, l.ink2, lines = 2), t = 4)
                put(c.text("${Hours.clock(x.end % 1440)}  ${x.to}", 17, l.ink, Kit.strong, 1), t = 8)
            }, weight = 1f)
            background = touch(null)
            tap(null) { Bg.run({ Buses.stops(stops[0]!!.at).firstOrNull()?.system }) { k -> k.getOrNull()?.let { s.go(BusPage(s, it, x.bus, x.towards)) } } }
        }, MATCH)
        google()
        if (routes.size > 1) {
            put(c.heading("Other buses"), MATCH, t = 14, b = 4)
            routes.forEachIndexed { i, x -> val k = x.bus; if (i != pick && k != null) put(c.item(null, "${Hours.clock(k.leave % 1440)} – ${Hours.clock(k.arrive % 1440)}  ·  ${Fmt.duration(x.seconds)}", k.rides.joinToString(", then ") { it.bus }) { pick = i; show() }, MATCH) }
        }
        put(c.text((if (b.rough) "The timetable here has impossibly fast buses, so riding times are worked out at 16 km/h. " else "") + "City buses only, without trains. Departures are the weekday timetable. Tap a bus to see where it is now. Via reclaim.city.", 14, l.ink2), MATCH, l = 16, r = 16, t = 14, b = 8)
    }

    private fun LinearLayout.railList() {
        val n = s.india ?: return
        for (x in rail.take(if (allRail) 80 else 12)) put(c.row {
            minimumHeight = dp(70)
            pad(16, 9)
            put(c.col { put(c.text(Hours.clock(x.leave), 17, l.ink, Kit.strong, 1)); put(c.text(if (x.day == 0) "today" else "tomorrow", 13.5, l.ink2, Kit.medium, 1), t = 3) }, 86)
            put(c.col {
                put(c.text(x.train.name, 16.5, l.ink, Kit.medium, 1))
                put(c.text("${n.stations[x.train.stops[x.a]].name} to ${n.stations[x.train.stops[x.b]].name}", 14.5, l.ink2, lines = 1), t = 3)
                put(c.text("Arrives ${Hours.clock(x.arrive)}  ·  ${Fmt.duration(x.minutes * 60.0)}", 14.5, l.ink2, lines = 1), t = 3)
            }, weight = 1f)
            put(c.icon("right", 18, l.ink3), 20, 20, l = 8)
            background = touch(null)
            tap(null) { s.go(TrainPage(s, x.train, x.a, x.b, x.day)) }
        }, MATCH)
        if (!allRail && rail.size > 12) put(c.link("All ${rail.size} trains") { allRail = true; s.refresh(this@RoutePage) }, l = 8)
        put(c.text("From Trains at a Glance 2026. Only direct trains, without seats or delays. Check before you travel.", 14, l.ink3), MATCH, l = 16, r = 16, t = 12, b = 8)
    }

    private fun order() {
        val v = stops.filterNotNull()
        val m = if (s.mode.road) s.mode else Mode.CAR
        s.say("Finding the best order…")
        Bg.run({ Order.best(try { Services.matrix(v.map { it.at }, m) } catch (e: java.io.IOException) { Array(v.size) { a -> DoubleArray(v.size) { b -> Geo.meters(v[a].at, v[b].at) } } }, true) }) { r ->
            r.onSuccess { o -> if (o == v.indices.toList()) s.say("This is already the best order") else { stops.clear(); stops.addAll(o.map { v[it] }); again() } }
            r.onFailure { s.say(s.problem(it)) }
        }
    }

    private fun about(x: Route, than: Route?): String = listOf(
        if (than != null) Fmt.distance(x.meters) else "",
        if (than != null) (x.seconds - than.seconds).let { d -> if (kotlin.math.abs(d) < 45) "about the same time" else Fmt.duration(kotlin.math.abs(d)) + if (d > 0) " longer" else " quicker" } else "",
        if (x.toll) "tolls" else if (than?.toll == true) "no tolls" else "", if (x.ferry) "ferry" else "",
    ).filter { it.isNotEmpty() }.joinToString("  ·  ").replaceFirstChar { it.uppercase() }

    private fun LinearLayout.stepList(r: Route) {
        put(c.heading("Step by step"), MATCH, t = 10, b = 4)
        for (x in r.steps) put(c.row {
            pad(20, 11, 16, 11)
            put(TurnView(c, x.type, l.ink, x.exit), 30, 30, r = 16)
            put(c.col { put(c.text(x.text.trimEnd('.'), 16.5, l.ink, Kit.medium)); if (x.meters > 0) put(c.text(Fmt.distance(x.meters), 14.5, l.ink2), t = 3) }, weight = 1f)
            background = touch(null)
            tap(null) { s.map.go(r.line[x.begin.coerceAtMost(r.line.size - 1)], 17.0); s.sheet.rise(0) }
        }, MATCH)
    }

    private fun change(i: Int) = s.go(SearchPage(s, "", if (i == 0) "Where from?" else "Where to?", true) { p -> stops[i] = p; s.back(); again() })

    private fun again() { rail = emptyList(); allRail = false; found.clear(); failed.clear(); far(); pick = 0; steps = false; if (s.page === this) { show(); load() } }

    private fun show() { s.refresh(this); draw(); check() }

    private fun draw() {
        s.map.pins(stops.drop(1).filterNotNull(), stops.last())
        val rs = routes
        s.map.routes(rs, pick, stops.first()?.at, stops.last()?.at)
        if (rs.isNotEmpty()) s.map.fit(rs[pick.coerceAtMost(rs.size - 1)].line)
        else s.map.fit(stops.filterNotNull().map { it.at })
    }

    /** The chosen way first, then the others for comparison. */
    private fun load() {
        job?.cancel()
        if (!complete()) return
        if (s.mode !in modes()) { s.mode = Mode.CAR; s.refresh(this) }
        val turn = ++round
        val m = (listOf(s.mode) + modes()).firstOrNull { it !in found && it !in failed } ?: return
        val list = stops.filterNotNull()
        val d = list.zipWithNext { a, b -> Geo.meters(a.at, b.at) }.sum()
        if (d < 15) { for (x in modes()) failed[x] = "You are already there"; s.refresh(this); return }
        if ((m == Mode.WALK && d > 80_000) || (m == Mode.CYCLE && d > 300_000)) { failed[m] = "Too far to ${if (m == Mode.WALK) "walk" else "cycle"}"; s.refresh(this); load(); return }
        val o = if (m == Mode.WALK && bright()) s.options.copy(lit = true) else s.options
        val t = if (m == Mode.TRAIN || m == Mode.MIX) net() else null
        if (m == Mode.TRAIN && t == null) { failed[m] = "Direct trains"; load(); return }
        val by = deadline
        val last = lastTrain
        job = Bg.run({ if (m == Mode.MIX) mix(t, list[0], list[1], if (last) null else by) else if (m == Mode.BUS) Buses.plan(list[0], list[1], Trains.minute(java.util.Calendar.getInstance()), by) else if (t != null) trainRoutes(t, list[0], list[1]) else Ways.routes(list, m, o) }) { r ->
            if (turn != round) return@run
            r.onSuccess { if (it.isEmpty()) failed[m] = if (m == Mode.MIX) "No bus or train fits this trip now" else if (m == Mode.BUS) "No city bus goes there now" else if (m == Mode.TRAIN) (if (lastTrain) "No more trains tonight" else if (deadline != null) "No train gets there by then" else "No local train fits this trip now") else "No way through was found on the map" else found[m] = it }
            r.onFailure { failed[m] = if (m == Mode.BUS && it is app.naksha.net.HttpError) "Bus trips are not known here" else s.problem(it) }
            if (m == s.mode) show() else s.refresh(this)
            // Without a connection the others would only fail one by one.
            if (failed[m] == "No connection" && true) { for (x in modes()) if (x != Mode.TRAIN && x != Mode.MIX && x !in found) failed.putIfAbsent(x, "No connection"); s.refresh(this); if (modes().any { (it == Mode.TRAIN || it == Mode.MIX) && it !in found && it !in failed }) load() } else load()
        }
    }

    private fun mix(t: Trains?, a: Place, b: Place, by: Int?): List<Route> {
        val now = java.util.Calendar.getInstance()
        val v = Door.plan(t, a.at, b.at, Trains.weekday(now), Trains.minute(now), by, { from, to, n, x -> Buses.plan(Place("", from), Place("", to), n, x).map { r -> Buses.system(r) to r } })
        return v.map { Door.route(it, b) }
    }

    private fun begin(practice: Boolean) {
        val r = route ?: return
        if (!practice && !s.loc.allowed()) { s.hands.askLocation { if (it) begin(false) else s.say("Guidance needs your location") }; return }
        if (!practice && s.me == null) { s.say("Still finding your position…"); s.startLocation(); return }
        s.go(NavPage(s, s.hands.startTrip(r, s.options, practice)))
    }

    override fun shown() {
        draw()
        if (!complete()) s.refresh(this)
stops.filterNotNull().firstOrNull()?.let { p -> s.withTrains(p.at) { if (s.page === this) { if (net() != null) { found.remove(Mode.MIX); failed.remove(Mode.MIX); if (wished == Mode.MIX) s.mode = Mode.MIX }; if (wished == Mode.TRAIN && Mode.TRAIN in modes()) s.mode = Mode.TRAIN; show(); load() } } }
        far()
        load()
    }
    /** Further than a city: look for long-distance trains. */
    private fun far() {
        val (a, b) = ends() ?: return
        if (Geo.meters(a.at, b.at) < 45_000 || rail.isNotEmpty()) return
        s.withIndia { n -> Bg.run({ n.between(a.at, b.at, java.util.Calendar.getInstance()) }) { r -> if (ends() == a to b) r.onSuccess { if (it.isNotEmpty()) { rail = it; if (wished == Mode.TRAIN && net() == null) s.mode = Mode.TRAIN; if (s.page === this) show() } } } }
    }

    override fun gone() { job?.cancel(); round++ }
    override fun located() { if (stops[0] == null) s.me?.let { stops[0] = Place("Your location", it, "me"); again() } }
    override fun tapped(at: LL, place: Place?, route: Int) { if (route >= 0 && route < routes.size && route != pick) { pick = route; show() } }
    override fun held(at: LL) { if (stops.size < 8) { stops.add(stops.size - 1, Place("Point on the map", at, "pin")); s.say("Stop added"); again() } }
}

/** Turn-by-turn guidance. One glance: which way, how far, when. */
@SuppressLint("SetTextI18n")
class NavPage(s: Shell, private val t: Trip) : Page(s) {
    override val bare = true
    private lateinit var arrow: TurnView
    private lateinit var far: TextView
    private lateinit var street: TextView
    private lateinit var then: LinearLayout
    private lateinit var thenArrow: TurnView
    private lateinit var time: TextView
    private lateinit var rest: TextView
    private lateinit var speed: LinearLayout
    private lateinit var speedText: TextView
    private lateinit var centre: View
    private lateinit var lanes: LaneView
    private lateinit var bump: LinearLayout
    private lateinit var limit: TextView
    private lateinit var mini: LinearLayout
    private lateinit var miniArrow: TurnView
    private lateinit var miniFar: TextView
    private lateinit var miniStreet: TextView
    private lateinit var end: LinearLayout
    private var muted = s.prefs.flag("muted")
    private var overview = false

    override fun whole(): View {
        val f = FrameLayout(c)
        val white = 0xFFFFFFFF.toInt()
        val pale = 0xFFB8C2BD.toInt()
        // What to do next
        val banner = c.col {
            put(c.col {
              background = shape(l.banner, 24)
              elevation = dp(8).toFloat()
              put(c.row {
                pad(18, 18, 18, 18)
                arrow = TurnView(c, 8, white)
                put(arrow, 60, 60, r = 18)
                put(c.col {
                    far = c.text("", 36, white, Kit.number, 1)
                    street = c.text("", 20, white, Kit.medium, 2)
                    put(far)
                    put(street, t = 3)
                }, weight = 1f)
              }, MATCH)
              lanes = LaneView(c)
              put(lanes, MATCH, 46, l = 18, r = 18, b = 14)
            }, MATCH)
            then = c.row {
                background = shape(l.banner, 16)
                elevation = dp(7).toFloat()
                pad(16, 9)
                put(c.text("Then", 16, pale, Kit.medium), r = 9)
                thenArrow = TurnView(c, 8, white)
                put(thenArrow, 26, 26)
            }
            put(then, l = 8, t = 6)
            bump = c.row { background = shape(l.amberFill, 16); elevation = dp(7).toFloat(); pad(14, 9); put(c.icon("warn", 22, 0xFF161B19.toInt()), 22, 22, r = 9); put(c.text("", 16, 0xFF161B19.toInt(), Kit.strong, 1)); visibility = View.GONE }
            put(bump, l = 8, t = 6)
        }
        f.put(banner, MATCH, WRAP, l = 10, r = 10)
        (banner.layoutParams as FrameLayout.LayoutParams).topMargin = s.over + dp(8)
        // Time left
        val low = c.col {
            isClickable = true
            background = android.graphics.drawable.GradientDrawable().apply { setColor(l.surface); val r = dp(24).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            elevation = dp(10).toFloat()
            setPadding(0, dp(14), 0, dp(14) + s.under)
            put(c.row {
              pad(22, 0, 16, 0)
              put(c.col {
                time = c.text("", 34, l.ink, Kit.number, 1)
                rest = c.text("", 16.5, l.ink2, Kit.medium, 1)
                put(time)
                put(rest, t = 4)
              }, weight = 1f)
              end = c.button("End", "close", false) { leave() }
              put(end, WRAP, 54)
            }, MATCH)
            put(c.chips {
                put(c.chip("Add a stop", "plus") { along() }, r = 8)
                put(c.chip("Share arrival", "send") { share() })
            }, MATCH, t = 12)
        }
        f.put(low, MATCH, WRAP, Gravity.BOTTOM)
        val lift = dp(162) + s.under
        // Sound and overview
        val side = c.col {
            fun b(name: String, label: String, g: (android.widget.ImageView) -> Unit): View { lateinit var v: android.widget.ImageView; v = c.round(name, label, 24, l.float, l.ink, 28) { g(v) }.apply { elevation = dp(4).toFloat() }; return v }
            put(b(if (muted) "mute" else "sound", if (muted) "Turn the voice on" else "Turn the voice off") { v ->
                muted = !muted; s.prefs.flag("muted", false, muted); s.hands.muted(muted)
                v.setImageDrawable(IconDrawable(if (muted) "mute" else "sound", l.ink, dp(24))); v.contentDescription = if (muted) "Turn the voice on" else "Turn the voice off"
            }, 56, 56)
            put(b("whole", "See the whole route") { overview = true; s.map.follow = MapHost.Follow.NO; s.map.fit(t.guide.ahead()); centre.visibility = View.VISIBLE }, 56, 56, t = 10)
        }
        f.put(side, WRAP, WRAP, Gravity.BOTTOM or Gravity.END, r = 12)
        (side.layoutParams as FrameLayout.LayoutParams).bottomMargin = lift
        speed = c.col {
            gravity = Gravity.CENTER
            background = shape(l.float, 32)
            elevation = dp(4).toFloat()
            speedText = c.text("0", 25, l.ink, Kit.number, 1)
            put(speedText)
            put(c.text(if (Fmt.miles) "mph" else "km/h", 12, l.ink2, Kit.medium, 1))
        }
        limit = c.text("", 21, 0xFF161B19.toInt(), Kit.number, 1).apply { gravity = Gravity.CENTER; elevation = dp(5).toFloat(); visibility = View.GONE; background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(-1); setStroke(dp(4.5), 0xFFD92D20.toInt()) } }
        f.put(speed, 64, 64, Gravity.BOTTOM or Gravity.START, l = 12)
        (speed.layoutParams as FrameLayout.LayoutParams).bottomMargin = lift
        f.put(limit, 50, 50, Gravity.BOTTOM or Gravity.START, l = 19)
        (limit.layoutParams as FrameLayout.LayoutParams).bottomMargin = lift + dp(74)
        centre = c.button("Centre", "go_on") { follow() }.apply { elevation = dp(4).toFloat(); visibility = View.GONE }
        f.put(centre, WRAP, 52, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        (centre.layoutParams as FrameLayout.LayoutParams).bottomMargin = lift
        // The whole of it when the app is a small window over another one
        mini = c.col {
            gravity = Gravity.CENTER
            setBackgroundColor(l.banner)
            miniArrow = TurnView(c, 8, white)
            put(miniArrow, 46, 46)
            miniFar = c.text("", 24, white, Kit.number, 1)
            put(miniFar, t = 6)
            miniStreet = c.text("", 13, pale, Kit.medium, 1)
            put(miniStreet, l = 8, r = 8, t = 2)
            visibility = View.GONE
        }
        f.put(mini)
        mini.elevation = dp(20).toFloat()
        paint()
        return f
    }

    override fun small(on: Boolean) { mini.visibility = if (on) View.VISIBLE else View.GONE }

    private fun share() {
        val g = t.guide
        val to = g.route.stops.lastOrNull()?.name?.takeIf { it.isNotEmpty() && it != "Dropped pin" }
        val p = "%.5f/%.5f".format(java.util.Locale.US, g.place.lat, g.place.lon)
        val (y, x) = p.split("/")
        val text = "I am on my way" + (if (to != null) " to $to" else "") + ". I should be there by ${s.arrival(g.secondsLeft)} (${Fmt.distance(g.left)} to go).\nI am here now: https://www.openstreetmap.org/?mlat=$y&mlon=$x#map=16/$p"
        s.hands.open(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Share arrival"))
    }

    /** Petrol, food and the like close to the road ahead. */
    private fun along() = s.pop { close ->
        put(c.text("Along the way", 20, l.ink, Kit.strong), l = 12, b = 12)
        val list = c.col()
        lateinit var row: android.widget.HorizontalScrollView
        fun look(k: Services.Category) {
            list.removeAllViews()
            list.put(c.text("Looking ahead…", 16, l.ink2), l = 12, t = 14, b = 14)
            val way = t.guide.ahead()
            Bg.run({ Services.along(k, way) }) { r ->
                list.removeAllViews()
                val v = r.getOrNull()
                if (v == null) list.put(c.text(s.problem(r.exceptionOrNull()!!), 16, l.ink2), l = 12, t = 14, b = 14)
                else if (v.isEmpty()) list.put(c.text("None on the map near the next 30 km.", 16, l.ink2), l = 12, t = 14, b = 14)
                else for ((p, m) in v.take(5)) list.put(c.item(k.icon, p.name, listOf("in ${Fmt.distance(m)}", p.tags["opening_hours"]?.let { Hours.parse(it) }?.line()?.second ?: "").filter { it.isNotEmpty() }.joinToString("  ·  ")) { close(); s.say("Adding ${p.name}…"); t.addStop(p) { e -> s.say(e ?: "${p.name} is the next stop"); s.map.pins(t.guide.route.stops, t.guide.route.stops.lastOrNull()) } }.apply { pad(8, 7) }, MATCH)
            }
        }
        row = c.chips(8) { for (id in listOf("fuel", "food", "cafe", "toilet", "atm", "pharmacy", "charge", "parking")) { val k = Services.categories.first { it.id == id }; put(c.chip(k.label, k.icon) { look(k) }, r = 8) } }
        put(row, MATCH)
        put(list, MATCH, t = 6)
    }

    /** The trip tells its watcher when it ends, so stop listening first: this screen must close only once. */
    private fun leave() {
        val there = t.guide.arrived
        t.watch = null
        s.hands.endTrip()
        s.map.north()
        if (there) s.home() else s.back()
    }

    private fun follow() { overview = false; centre.visibility = View.GONE; s.map.follow = MapHost.Follow.NAV }

    private fun paint() {
        val g = t.guide
        val n = g.next
        if (t.ended) { if (s.page === this) s.back(); return }
        if (g.arrived) {
            arrow.type = 4; far.text = "Arrived"; street.text = g.route.stops.lastOrNull()?.name ?: ""
            then.visibility = View.GONE
            bump.visibility = View.GONE
            lanes.set(emptyList())
            time.text = "You are there"; rest.text = s.arrival(0.0)
            (end.getChildAt(1) as TextView).text = "Done"
        } else {
            arrow.type = if (t.finding || g.off) 8 else n?.type ?: 8
            arrow.exit = n?.exit ?: 0
            far.text = when { t.finding -> "New route…"; t.lost && !t.practice -> "No GPS"; else -> Fmt.near(g.toNext) }
            street.text = when { t.finding -> "You have left the route"; t.lost && !t.practice -> "Guidance goes on when the signal is back"; n == null -> "Continue"; n.street.isNotEmpty() && n.type !in 4..6 -> n.street; else -> n.text.trimEnd('.') }
            val near = if (g.toNext > 60) t.bump else null
            bump.visibility = if (near != null && !t.finding) View.VISIBLE else View.GONE
            if (near != null) (bump.getChildAt(1) as TextView).text = "Speed breaker, ${Fmt.near(near)}"
            val a = g.afterNext
            // Worth knowing only when the two turns come close together.
            then.visibility = if (a != null && n != null && n.meters < (if (t.mode.driving) 350 else 60) && g.toNext < 900) View.VISIBLE else View.GONE
            lanes.set(if (g.toNext < 600 && !t.finding) n?.lanes ?: emptyList() else emptyList())
            if (a != null) { thenArrow.type = a.type; thenArrow.exit = a.exit; thenArrow.invalidate() }
            time.text = Fmt.duration(g.secondsLeft)
            rest.text = Fmt.distance(g.left) + "  ·  " + s.arrival(g.secondsLeft)
        }
        arrow.invalidate()
        miniArrow.type = arrow.type; miniArrow.exit = arrow.exit; miniArrow.invalidate()
        miniFar.text = far.text; miniStreet.text = street.text
        val cap = t.limit
        limit.visibility = if (cap > 0 && !g.arrived) View.VISIBLE else View.GONE
        limit.text = (if (Fmt.miles) (cap / 1.609).toInt() else cap).toString()
        speedText.setTextColor(if (cap > 0 && t.speed * 3.6 > cap + 4) l.red else l.ink)
        speed.visibility = if (t.mode == Mode.WALK) View.GONE else View.VISIBLE
        speedText.text = (t.speed * if (Fmt.miles) 2.23694 else 3.6).toInt().toString()
    }

    override fun shown() {
        s.hands.awake(true)
        s.hands.mini(!t.practice)
        s.map.navigating(true)
        s.map.smooth(false)
        s.hands.muted(muted)
        s.map.space(s.over + dp(140), dp(140) + s.under)
        s.map.pins(t.guide.route.stops, t.guide.route.stops.lastOrNull())
        s.map.follow = MapHost.Follow.NAV
        val step = {
            val g = t.guide
            s.map.me(g.place, g.heading.toFloat(), 5f, t.speed.toFloat())
            s.map.ahead(g.ahead(), g.route)
            paint()
        }
        t.watch = step
        step()
    }

    override fun gone() { t.watch = null; s.hands.awake(false); s.hands.mini(false); s.unpop(); s.map.follow = MapHost.Follow.NO; s.map.navigating(false); s.map.smooth(true) }
    override fun back(): Boolean { if (t.guide.arrived || t.practice || t.ended) { t.watch = null; s.hands.endTrip(); return false }; s.say("Tap End to stop guidance"); return true }
    override fun moved() { if (s.map.follow == MapHost.Follow.NO) centre.visibility = View.VISIBLE }
    override fun tapped(at: LL, place: Place?, route: Int) {}
    override fun held(at: LL) {}
}
