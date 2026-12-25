package app.naksha.core

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One trip from door to door that may walk, take an auto, a bus, a local train and the metro, in any order that makes sense. */
object Door {
    enum class Kind { WALK, RIDE, BUS, RAIL }
    /** [to] is empty for the end of the trip. Money is null where no fare is known. */
    class Leg(val kind: Kind, val from: String, val to: String, val begin: Int, val end: Int, val meters: Double, val line: List<LL>, val color: Int = 0, val rupees: Int? = 0, val vehicle: String = "", val rail: Trains.Leg? = null, val bus: BusTrip.Leg? = null, val system: String = "")
    class Trip(val legs: List<Leg>, val rail: Int, val railKnown: Boolean, val rough: Boolean) {
        val leave get() = legs.first().begin
        val arrive get() = legs.last().end
        val minutes get() = arrive - leave
        val rides get() = legs.filter { it.kind != Kind.WALK }
        val changes get() = (rides.size - 1).coerceAtLeast(0)
        val walk get() = legs.filter { it.kind == Kind.WALK }.sumOf { it.meters }
        /** What is known of the price, and whether that is all of it. */
        val rupees get() = rail + legs.sumOf { it.rupees ?: 0 }
        val known get() = railKnown && legs.all { it.rupees != null }
        var tags: List<String> = emptyList()
        val line: List<LL> get() = legs.flatMap { it.line }
        fun words() = rides.joinToString(", ") { when (it.kind) { Kind.BUS -> "bus ${it.bus!!.bus}"; Kind.RAIL -> it.vehicle; else -> it.vehicle.lowercase() } }.replaceFirstChar { it.uppercase() }.ifEmpty { "Walk" }
    }

    /** Asks for buses from one place to another, leaving at [now] or arriving by [by]. Minutes count from today's midnight. */
    fun interface Buses { fun ask(from: LL, to: LL, now: Int, by: Int?): List<Pair<String, Route>> }

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "door").apply { isDaemon = true } }

    fun plan(t: Trains?, a: LL, b: LL, weekday: Int, minute: Int, by: Int?, buses: Buses, want: Int = 6): List<Trip> {
        val found = java.util.Collections.synchronizedList(ArrayList<Trip>())
        fun ask(from: LL, to: LL, now: Int, by: Int?) = try { buses.ask(from, to, now, by).filter { it.second.bus != null } } catch (e: java.io.IOException) { emptyList() } catch (e: RuntimeException) { emptyList() }
        val work = ArrayList<Callable<Unit>>()
        // Buses all the way.
        if (Geo.meters(a, b) < 45_000) work += Callable { for ((sys, r) in ask(a, b, minute, by).take(3)) found += Trip(bus(sys, r, "", false), 0, true, r.bus!!.rough) }
        if (t != null && t.covers(a, b)) {
            // The quickest, and those that end at a station within walking distance even if another line is quicker.
            val quick = if (by != null) t.planBy(a, b, weekday, by, minute) else t.plan(a, b, weekday, minute)
            val near = if (by != null) t.planBy(a, b, weekday, by, minute, 2, true) else t.plan(a, b, weekday, minute, 2, true)
            val j = quick + near.filter { x -> quick.none { it.leave == x.leave && it.arrive == x.arrive } }
            for (x in j) found += trip(t, x.legs.map { leg(t, it) }, x)
            // The two best pairs of stations, with a bus in place of the auto.
            for (x in (near.take(1) + quick).distinctBy { it.rides.first().from + it.rides.last().to }.take(3)) work += Callable { mix(t, x, a, b, weekday, minute, by, ::ask) { found += it } }
        }
        val f = work.map { pool.submit(it) }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(24)
        for (x in f) try { x.get(maxOf(1, end - System.nanoTime()), TimeUnit.NANOSECONDS) } catch (e: java.util.concurrent.TimeoutException) { x.cancel(true) } catch (e: java.util.concurrent.ExecutionException) { if (e.cause is Error) throw e.cause!! }
        return choose(synchronized(found) { found.toList() }.filter { it.leave >= minute - 1 && (by == null || it.arrive <= by) }, by != null, want)
    }

    private fun mix(t: Trains, x: Trains.Journey, a: LL, b: LL, weekday: Int, minute: Int, by: Int?, ask: (LL, LL, Int, Int?) -> List<Pair<String, Route>>, add: (Trip) -> Unit) {
        val first = x.legs.first()
        val last = x.legs.last()
        val farIn = first.train == null && first.meters > Trains.WALK
        val farOut = last.train == null && last.meters > Trains.WALK
        val s1 = t.stations[x.rides.first().a]
        val s2 = t.stations[x.rides.last().b]
        // From the last station a bus, for a given arrival there.
        fun onward(j: Trains.Journey): List<Leg>? {
            val l = j.legs.last()
            val s = t.stations[j.rides.last().b]
            if (l.train != null || l.meters <= Trains.WALK) return null
            val (sys, r) = ask(s.at, b, l.begin + 2, null).minByOrNull { it.second.bus!!.arrive } ?: return null
            return if (r.bus!!.arrive - l.begin > 100) null else bus(sys, r, s.name, true)
        }
        val tail = if (farOut) onward(x) else null
        val middle = x.legs.map { leg(t, it) }
        if (tail != null) add(trip(t, middle.dropLast(1) + tail, x))
        if (!farIn) return
        // To the first station by bus: in time for this train, or for a later one.
        val early = ask(a, s1.at, minute, first.end - 1).filter { it.second.bus!!.leave >= minute && it.second.bus!!.arrive <= first.end + 1 }.maxByOrNull { it.second.bus!!.leave }
        if (early != null) {
            val head = bus(early.first, early.second, s1.name, false)
            add(trip(t, head + middle.drop(1), x))
            if (tail != null) add(trip(t, head + middle.drop(1).dropLast(1) + tail, x))
        } else if (by == null) {
            val (sys, r) = ask(a, s1.at, minute, null).minByOrNull { it.second.bus!!.arrive } ?: return
            val at = r.bus!!.arrive + 3
            val later = t.plan(s1.at, b, weekday, at, 2).firstOrNull { it.rides.first().a == s1.id } ?: return
            val rest = later.legs.map { leg(t, it) }.let { l -> if (later.legs.first().train == null) l.drop(1) else l }
            val head = bus(sys, r, s1.name, false)
            add(trip(t, head + rest, later))
            onward(later)?.let { add(trip(t, head + rest.dropLast(1) + it, later)) }
        }
    }

    private fun trip(t: Trains, legs: List<Leg>, j: Trains.Journey): Trip {
        val c = t.cost(j)
        return Trip(legs.filter { it.end > it.begin || it.kind != Kind.WALK }, (c.second ?: 0) + c.metro, c.known, legs.any { it.bus != null && it.vehicle == "about" })
    }

    private fun leg(t: Trains, x: Trains.Leg): Leg {
        val r = x.train
        if (r != null) return Leg(Kind.RAIL, x.from, x.to, x.begin, x.end, 0.0, x.line, x.color, 0, if (t.lines[r.line].metro) "metro" else "local train", x)
        if (x.meters <= Trains.WALK) return Leg(Kind.WALK, x.from, x.to, x.begin, x.end, x.meters, x.line)
        val q = Fares.short(x.line.first(), x.meters, x.begin)
        return Leg(Kind.RIDE, x.from, x.to, x.begin, x.end, x.meters, x.line, 0, q?.rupees, q?.vehicle ?: "Auto or cab")
    }

    /** [end]: what the far end is called. [from] says whether [name] is where it starts. */
    private fun bus(system: String, r: Route, name: String, from: Boolean): List<Leg> {
        val b = r.bus!!
        val out = ArrayList<Leg>()
        val n = b.legs.size
        // The line of a bus trip is one piece; share it out by the stops it passes.
        for ((i, x) in b.legs.withIndex()) {
            val part = r.parts.getOrNull(b.rides.indexOf(x))?.takeIf { x.bus.isNotEmpty() }
            val before = out.lastOrNull()?.line?.last() ?: r.line.first()
            if (x.bus.isEmpty()) {
                if (x.minutes < 1) continue
                val next = b.legs.drop(i + 1).firstOrNull { it.bus.isNotEmpty() }
                val to = next?.let { r.parts.getOrNull(b.rides.indexOf(it))?.firstOrNull() } ?: if (next == null) r.line.last() else before
                out += Leg(Kind.WALK, if (i == 0 && from) name else "", next?.from ?: if (from) "" else name, x.begin, x.end, x.meters.takeIf { it > 0 } ?: (x.minutes * 75.0), listOf(before, to))
            } else {
                val line = part ?: listOf(before, if (i == n - 1) r.line.last() else before)
                val m = (part?.zipWithNext { p, q -> Geo.meters(p, q) }?.sum() ?: 0.0).takeIf { it > 0 } ?: (x.stops * 380.0)
                out += Leg(Kind.BUS, x.from, x.to, x.begin, x.end, m, line, 0, if (system == "mumbai") Fares.best(m) else null, if (b.rough) "about" else "", bus = x, system = system)
            }
        }
        return out
    }

    /** Leaves out what is worse in every way, and says what each of the rest is good for. */
    fun choose(l: List<Trip>, by: Boolean, want: Int): List<Trip> {
        fun time(x: Trip) = if (by) -x.leave else x.arrive
        fun price(x: Trip) = if (x.known) x.rupees else x.rupees + 15 * x.legs.count { it.rupees == null }
        val u = l.distinctBy { x -> x.legs.joinToString { "${it.kind}${it.begin}${it.to}" } }
        val good = u.filter { x -> u.none { y -> y !== x && y.arrive <= x.arrive && y.leave >= x.leave && price(y) <= price(x) && y.changes <= x.changes && y.walk <= x.walk + 150 && (time(y) < time(x) || price(y) < price(x) || y.changes < x.changes || y.minutes < x.minutes) } }
        val first = good.minOfOrNull(::time) ?: return emptyList()
        val quick = good.minOf { it.minutes }
        val v = good.filter { time(it) <= first + 75 && it.minutes <= quick * 2 + 25 }.sortedWith(compareBy<Trip> { time(it) + price(it) / 12 + it.changes * 4 }.thenBy { it.minutes })
        val keep = LinkedHashSet<Trip>()
        val a = v.minWithOrNull(compareBy({ time(it) }, { price(it) })); val c = v.minWithOrNull(compareBy({ price(it) }, { time(it) })); val d = v.minWithOrNull(compareBy({ it.changes }, { time(it) })); val e = v.minWithOrNull(compareBy({ it.walk }, { time(it) }))
        for (x in listOf(v.firstOrNull(), a, c, d)) if (x != null) keep += x
        for (x in v) if (keep.size < want) keep += x
        val out = v.filter { it in keep }
        if (out.size > 1) for (x in out) x.tags = listOfNotNull("Quickest".takeIf { x === a }, "Cheapest".takeIf { x === c && out.any { y -> price(y) > price(x) } }, "Fewest changes".takeIf { x === d && out.any { y -> y.changes > x.changes } }, "Least walking".takeIf { x === e && out.any { y -> y.walk > x.walk + 300 } })
        return out
    }

    fun route(x: Trip, to: Place): Route {
        val l = x.line.ifEmpty { listOf(to.at, to.at) }
        return Route(Mode.MIX, l.zipWithNext { p, q -> Geo.meters(p, q) }.sum(), x.minutes * 60.0, l, emptyList(), false, false, false, listOf(to), emptyList(), listOf(l.size - 1), door = x)
    }
}
