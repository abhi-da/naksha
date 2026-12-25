package app.naksha.core

import java.io.DataInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.min

/** The local trains and metro of one city: which train next, how to get from one place to another, and what it costs. Needs no connection. */
class Trains(input: InputStream) {
    class Line(val id: Int, val name: String, val color: Int, val metro: Boolean)
    class Station(val id: Int, val name: String, val at: LL, val metro: Boolean)
    /** Stops, and minutes after the first departure. Many trains share one. */
    class Pattern(val stops: IntArray, val arrive: IntArray, val leave: IntArray) { var fast = false }
    class Train(val number: String, val line: Int, private val days: Int, private val flags: Int, val pattern: Pattern, val start: Int) {
        val stops get() = pattern.stops
        val ac get() = flags and 1 != 0
        /** Metro lines often publish "every 8 minutes" and no exact times. */
        val about get() = flags and 2 != 0
        val fast get() = pattern.fast
        fun arrive(i: Int) = start + pattern.arrive[i]
        fun leave(i: Int) = start + pattern.leave[i]
        /** weekday: 0 is Monday. */
        fun runs(weekday: Int) = days shr weekday and 1 != 0
    }
    /** The track between two neighbouring stations, and the lines that use it. */
    class Link(val a: Int, val b: Int, val lines: Int, val points: List<LL>)
    private class Table(val name: String, val kind: Int, val at: Map<Int, Int>, val prices: IntArray, val m: ByteArray) {
        fun price(a: Int, b: Int): Int? { val i = at[a] ?: return null; val j = at[b] ?: return null; val v = m[i * at.size + j].toInt() and 255; return if (v == 255) null else prices[v] }
    }

    val city: String
    val lines: List<Line>
    val stations: List<Station>
    val links: List<Link>
    val trains: List<Train>
    private val tables: List<Table>
    private val track = HashMap<Int, List<LL>>()
    private val near = HashMap<Int, MutableList<Int>>()

    init {
        val d = DataInputStream(GZIPInputStream(input).buffered(1 shl 15))
        fun text() = ByteArray(d.readUnsignedByte()).also(d::readFully).toString(Charsets.UTF_8)
        fun point() = LL(d.readInt() / 1e6, d.readInt() / 1e6)
        d.use {
            require(d.readInt() == 0x4E545232) { "not a timetable" }
            city = text()
            lines = List(d.readUnsignedByte()) { i -> val n = text(); val c = (d.readUnsignedByte() shl 16) or d.readUnsignedShort(); Line(i, n, c or (255 shl 24), d.readUnsignedByte() == 1) }
            stations = List(d.readUnsignedShort()) { Station(it, text(), point(), d.readUnsignedByte() == 1) }
            links = List(d.readUnsignedShort()) { Link(d.readUnsignedShort(), d.readUnsignedShort(), d.readInt(), List(d.readUnsignedByte()) { point() }) }
            for (k in links) { track[k.a * 1024 + k.b] = k.points; near.getOrPut(k.a) { ArrayList() } += k.b; near.getOrPut(k.b) { ArrayList() } += k.a }
            val patterns = List(d.readUnsignedShort()) {
                val n = d.readUnsignedByte()
                var t = 0
                val s = IntArray(n); val a = IntArray(n); val l = IntArray(n)
                for (i in 0 until n) { s[i] = d.readUnsignedShort(); t += d.readUnsignedByte(); a[i] = t; t += d.readUnsignedByte(); l[i] = t }
                Pattern(s, a, l)
            }
            trains = List(d.readInt()) { val line = d.readUnsignedByte(); val days = d.readUnsignedByte(); val f = d.readUnsignedByte(); val p = patterns[d.readUnsignedShort()]; val s = d.readUnsignedShort(); Train(text(), line, days, f, p, s) }
            tables = List(d.readUnsignedByte()) {
                val name = text(); val kind = d.readUnsignedByte(); val n = d.readUnsignedShort()
                val at = (0 until n).associateBy { d.readUnsignedShort() }
                val prices = IntArray(d.readUnsignedByte()) { d.readUnsignedShort() }
                Table(name, kind, at, prices, ByteArray(n * n).also(d::readFully))
            }
            val skipped = HashMap<Int, Int>()
            for (p in patterns) if (!stations[p.stops[0]].metro) p.fast = (1 until p.stops.size).sumOf { i -> skipped.getOrPut(p.stops[i - 1] * 1024 + p.stops[i]) { max(0, hops(p.stops[i - 1], p.stops[i]).size - 2) } } >= 3
        }
    }

    /** The stations between two others along the track, both included. */
    private fun hops(a: Int, b: Int): List<Int> {
        if (a == b) return listOf(a)
        if (track.containsKey(min(a, b) * 1024 + max(a, b))) return listOf(a, b)
        val from = HashMap<Int, Int>()
        val cost = hashMapOf(a to 0.0)
        val q = PriorityQueue<Pair<Double, Int>>(compareBy { it.first }).apply { add(0.0 to a) }
        while (q.isNotEmpty()) {
            val (c, s) = q.poll()!!
            if (s == b) break
            if (c > cost[s]!!) continue
            for (n in near[s] ?: continue) { val x = c + Geo.meters(stations[s].at, stations[n].at); if (x < (cost[n] ?: 1e12)) { cost[n] = x; from[n] = s; q.add(x to n) } }
        }
        val out = arrayListOf(b)
        while (out.last() != a) out += from[out.last()] ?: return listOf(a, b)
        return out.reversed()
    }

    private fun along(stops: List<Int>): List<LL> = stops.zipWithNext().flatMap { (a, b) -> hops(a, b).zipWithNext().flatMap { (x, y) -> track[min(x, y) * 1024 + max(x, y)]?.let { if (x < y) it else it.reversed() } ?: listOf(stations[x].at, stations[y].at) } }

    /** The track of a whole train. */
    fun line(t: Train): List<LL> = along(t.stops.toList())

    /** The station a place on the map stands for, if it is one. */
    fun station(name: String, at: LL): Station? {
        val n = name.lowercase()
        fun same(s: Station) = s.name == "CSMT" && "shivaji" in n && "term" in n || n.contains(s.name.lowercase().substringBefore(' '))
        val wantsMetro = n.contains("metro")
        return stations.map { it to Geo.meters(it.at, at) }.filter { it.second < if (same(it.first)) 600 else 220 }.minByOrNull { (s, m) -> m + (if (same(s)) 0 else 400) + (if (wantsMetro && !s.metro) 300 else 0) }?.first
    }

    /** Lines that stop at a station. */
    fun linesAt(s: Station): List<Line> { val m = links.filter { it.a == s.id || it.b == s.id }.fold(0) { x, k -> x or k.lines }; return lines.filter { m shr it.id and 1 != 0 } }

    /** The stations of a line from one end to the other, and after that each branch, beginning where it leaves the main part. */
    fun branches(line: Line): List<List<Station>> {
        val byLength = trains.filter { it.line == line.id }.map { it.pattern }.distinct().sortedByDescending { it.stops.size }
        val out = ArrayList<ArrayList<Int>>()
        for (p in byLength) {
            // Fast trains pass stations by, so the track in between is filled in.
            val all = p.stops.toList().zipWithNext().flatMap { (a, b) -> hops(a, b).dropLast(1) } + p.stops.last()
            if (out.isEmpty()) { out += ArrayList(all.distinct()); continue }
            var i = 0
            while (i < all.size) {
                if (out.any { all[i] in it }) { i++; continue }
                var j = i
                while (j < all.size && out.none { all[j] in it }) j++
                val run = ArrayList(all.subList(i, j).distinct())
                if (i > 0) run.add(0, all[i - 1]) else if (j < all.size) { run += all[j]; run.reverse() }
                if (run.size > 1) out += run
                i = j
            }
        }
        return out.map { l -> l.map { stations[it] } }
    }
    fun stops(line: Line): List<Station> = branches(line).flatten().distinct()

    /** First and last departure of a line on a day. A train at half past midnight is the last one of the evening. */
    fun hours(line: Line, weekday: Int): Pair<Int, Int>? = trains.filter { it.line == line.id && it.runs(weekday) }.map { if (it.start < 200) it.start + 1440 else it.start }.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }

    // The next trains at a station ----------------------------------------------------------------

    class Departure(val train: Train, val index: Int, val minute: Int, val to: Station)

    /** A service day runs past midnight, so yesterday's last trains are looked at too. */
    fun departures(s: Station, weekday: Int, minute: Int, within: Int = 180): List<Departure> {
        val out = ArrayList<Departure>()
        for ((day, now) in listOf((weekday + 6) % 7 to minute + 1440, weekday to minute, (weekday + 1) % 7 to minute - 1440)) for (t in trains) if (t.runs(day)) for (i in 0 until t.stops.size - 1)
            if (t.stops[i] == s.id && t.leave(i) in max(now, 0)..now + within) out += Departure(t, i, t.leave(i) - now, stations[t.stops.last()])
        return out.sortedBy { it.minute }
    }

    /** Where trains of this station go, as the two ways a platform sign would show. */
    fun ways(list: List<Departure>): Map<String, List<Departure>> = list.groupBy { d -> lines[d.train.line].name + "|" + d.train.stops[d.index + 1].let { n -> hops(d.train.stops[d.index], n)[1] } }.values
        .map { g -> g.groupBy { it.to.name }.maxByOrNull { it.value.size }!!.key to g }.groupBy({ it.first }, { it.second }).mapValues { e -> e.value.flatten().sortedBy { it.minute } }.toList().sortedByDescending { it.second.size }.toMap()

    // From one place to another ---------------------------------------------------------------------

    /** Part of a journey. train is null for getting to, from and between stations. Minutes are counted from the start of today. */
    class Leg(val train: Train?, val from: String, val to: String, val begin: Int, val end: Int, val line: List<LL>, val stops: Int, val towards: String, val meters: Double, val a: Int = -1, val b: Int = -1, val color: Int = 0)
    class Journey(val legs: List<Leg>) {
        val leave get() = legs.first().begin
        val arrive get() = legs.last().end
        val rides get() = legs.filter { it.train != null }
        val minutes get() = arrive - leave
    }

    private class Access(val station: Int, val minutes: Int, val meters: Double)
    /** Minutes in an auto cost money, so they weigh half as much again when stations are compared. */
    private fun dear(x: Access) = if (x.meters > WALK) x.minutes * 3 / 2 else x.minutes
    private class Hop(val train: Int, val i: Int, val dep: Int, val arr: Int, val shift: Int)

    private val lineBits: IntArray by lazy { IntArray(stations.size).also { m -> for (k in links) { m[k.a] = m[k.a] or k.lines; m[k.b] = m[k.b] or k.lines } } }

    /** Stations near a point: the two nearest of every line, but none that is much further than the nearest of all. */
    private fun access(p: LL, foot: Boolean): List<Access> { val l = access(p); return if (foot) l.filter { it.meters <= WALK }.ifEmpty { l } else l }
    private fun access(p: LL): List<Access> {
        val all = stations.map { it to Geo.meters(p, it.at) }.filter { it.second < REACH }.sortedBy { it.second }
        val limit = (all.firstOrNull()?.second ?: return emptyList()) * 1.8 + 1200
        return lines.flatMap { l -> all.asSequence().filter { lineBits[it.first.id] shr l.id and 1 != 0 && it.second <= limit }.take(2).toList() }.distinct().map { (s, m) -> Access(s.id, gettingThere(m), m * 1.3) }
    }

    fun covers(a: LL, b: LL): Boolean = Geo.meters(a, b) > 1_500 && stations.any { Geo.meters(it.at, a) < REACH } && stations.any { Geo.meters(it.at, b) < REACH }

    private val transfers: List<List<Access>> by lazy { stations.map { a -> stations.filter { it.id != a.id && Geo.meters(it.at, a.at) < 550 }.map { b -> val m = Geo.meters(a.at, b.at); Access(b.id, (m * 1.3 / 75).toInt() + 3, m * 1.3) } } }

    /** Every ride from one stop to the next that leaves in a span of time, in order. */
    private fun rides(weekday: Int, from: Int, to: Int): Array<Hop> {
        val out = ArrayList<Hop>(4096)
        for ((day, shift) in listOf((weekday + 6) % 7 to -1440, weekday to 0, (weekday + 1) % 7 to 1440)) for (k in trains.indices) {
            val t = trains[k]
            if (!t.runs(day) || t.start + shift > to) continue
            for (i in 0 until t.stops.size - 1) { val x = t.leave(i) + shift; if (x in from..to) out += Hop(k, i, x, t.arrive(i + 1) + shift, shift) }
        }
        return out.toTypedArray().also { a -> a.sortWith { p, q -> if (p.dep != q.dep) p.dep - q.dep else p.arr - q.arr } }
    }

    /** The best journeys that leave from [minute] on. A change is only offered when it really saves time. */
    fun plan(a: LL, b: LL, weekday: Int, minute: Int, want: Int = 4, foot: Boolean = false): List<Journey> {
        val first = access(a, foot)
        val last = access(b, foot)
        if (first.isEmpty() || last.isEmpty()) return emptyList()
        val hops = rides(weekday, minute, minute + 330)
        val found = ArrayList<Journey>()
        var start = minute
        for (tries in 1..want * 5) {
            val batch = once(first, last, start, hops, a, b)
            if (batch.isEmpty()) break
            add(found, batch)
            if (found.size > want + 3) break
            start = batch.minOf { it.leave } + 1
        }
        return choose(found).sortedWith(compareBy({ it.arrive }, { -it.leave })).take(want)
    }

    private fun add(found: ArrayList<Journey>, batch: List<Journey>) {
        for (j in batch) if (found.none { it.leave >= j.leave && it.arrive <= j.arrive && it.rides.size <= j.rides.size }) {
            found.removeAll { j.leave >= it.leave && j.arrive <= it.arrive && j.rides.size <= it.rides.size }
            found += j
        }
    }

    /** A change has to be worth it: five minutes at least. */
    private fun choose(found: List<Journey>): List<Journey> {
        val best = found.minOfOrNull { it.minutes } ?: return emptyList()
        return found.filter { j -> found.none { it !== j && it.rides.size < j.rides.size && it.leave >= j.leave - 2 && it.arrive <= j.arrive + 5 } }.filter { it.minutes <= best * 1.7 + 20 }
    }

    /** The latest journeys that arrive by [deadline] and leave from [now] on, the latest first. */
    fun planBy(a: LL, b: LL, weekday: Int, deadline: Int, now: Int = -10_000, want: Int = 4, foot: Boolean = false): List<Journey> {
        val first = access(a, foot)
        val last = access(b, foot)
        if (first.isEmpty() || last.isEmpty()) return emptyList()
        var back = 60
        while (back <= 480) {
            val begin = max(deadline - back, now)
            val hops = rides(weekday, begin, deadline)
            val found = ArrayList<Journey>()
            var start = begin
            while (true) {
                val batch = once(first, last, start, hops, a, b, deadline)
                if (batch.isEmpty()) break
                add(found, batch)
                start = batch.minOf { it.leave } + 1
            }
            if (found.size >= want || begin == now && found.isNotEmpty() || back >= 240 && found.isNotEmpty()) return choose(found).sortedByDescending { it.leave }.take(want)
            if (begin == now) break
            back *= 2
        }
        return emptyList()
    }

    /** The last way home of this service day. Trains after 3:30 count as the next morning's. */
    fun lastOfNight(a: LL, b: LL, weekday: Int, now: Int): Journey? = if (now < 210) planBy(a, b, weekday, 210, now, 2).firstOrNull() else planBy(a, b, weekday, 1440 + 210, now, 2).firstOrNull()

    private fun once(first: List<Access>, last: List<Access>, start: Int, hops: Array<Hop>, a: LL, b: LL, deadline: Int = FAR): List<Journey> {
        val n = stations.size
        val rounds = 3
        val time = Array(rounds + 1) { IntArray(n) { FAR } }
        val how = Array(rounds + 1) { arrayOfNulls<IntArray>(n) }          // [train, board, alight, shift] or [-1, from station]
        for (x in first) time[0][x.station] = min(time[0][x.station], start + x.minutes)
        var from = 0
        while (from < hops.size && hops[from].dep < start) from++
        val out = ArrayList<Journey>()
        var best = FAR
        val on = IntArray(trains.size * 3)                                     // where each train of each day was boarded, plus one
        for (k in 1..rounds) {
            on.fill(0)
            val before = time[k - 1]
            val wait = if (k > 1) CHANGE else 2
            for (z in from until hops.size) {
                val h = hops[z]
                if (h.dep >= best) break
                val key = h.train * 3 + h.shift / 1440 + 1
                val s = trains[h.train].pattern.stops
                if (on[key] == 0 && before[s[h.i]] + wait <= h.dep) on[key] = h.i + 1
                val board = on[key] - 1
                if (board < 0) continue
                val e = s[h.i + 1]
                if (h.arr < time[k][e]) { time[k][e] = h.arr; how[k][e] = intArrayOf(h.train, board, h.i + 1, h.shift) }
            }
            val ridden = time[k].copyOf()
            for (s in 0 until n) if (ridden[s] < FAR) for (x in transfers[s]) { val z = ridden[s] + x.minutes; if (z < time[k][x.station]) { time[k][x.station] = z; how[k][x.station] = intArrayOf(-1, s) } }
            val x = last.filter { time[k][it.station] < FAR && how[k][it.station]?.get(0) != -1 && time[k][it.station] + it.minutes <= deadline }.minByOrNull { time[k][it.station] + dear(it) } ?: continue
            val end = time[k][x.station] + x.minutes
            if (end >= best) continue
            best = end
            build(k, x, first, time, how, a, b)?.let { out += it }
        }
        return out
    }

    private fun build(k: Int, x: Access, first: List<Access>, time: Array<IntArray>, how: Array<Array<IntArray?>>, a: LL, b: LL): Journey? {
        val legs = ArrayList<Leg>()
        var s = x.station
        legs += Leg(null, stations[s].name, "", time[k][s], time[k][s] + x.minutes, listOf(stations[s].at, b), 0, "", x.meters, s)
        for (r in k downTo 1) {
            var h = how[r][s] ?: return null
            if (h[0] == -1) {
                val f = stations[h[1]]
                val begin = how[r][h[1]]!!.let { if (it[0] < 0) return null else trains[it[0]].arrive(it[2]) + it[3] }
                legs += Leg(null, f.name, stations[s].name, begin, time[r][s], listOf(f.at, stations[s].at), 0, "", Geo.meters(f.at, stations[s].at) * 1.3, h[1], s)
                s = h[1]
                h = how[r][s]!!
            }
            val t = trains[h[0]]
            val ids = t.stops.slice(h[1]..h[2])
            legs += Leg(t, stations[ids.first()].name, stations[ids.last()].name, t.leave(h[1]) + h[3], t.arrive(h[2]) + h[3], along(ids), ids.size - 1, stations[t.stops.last()].name, 0.0, ids.first(), ids.last(), lines[t.line].color)
            s = ids.first()
        }
        val f = first.filter { it.station == s }.minByOrNull { it.minutes } ?: return null
        // Leave as late as the first train allows.
        val board = legs.last().begin
        legs += Leg(null, "", stations[s].name, board - f.minutes - 2, board - 2, listOf(a, stations[s].at), 0, "", f.meters, -1, s)
        return Journey(legs.reversed())
    }

    // What it costs ---------------------------------------------------------------------------------

    /** Rupees. Rail prices are null where the tables have none. */
    class Cost(val second: Int?, val first: Int?, val metro: Int, val auto: Int, val metroKnown: Boolean) { val least get() = (second ?: 0) + metro + auto; val known get() = metroKnown && second != null }

    /** One ticket covers local trains in a row, and metro lines in a row of the same company. */
    fun cost(j: Journey): Cost {
        var second: Int? = 0
        var first: Int? = 0
        var metro = 0
        var known = true
        val groups = ArrayList<MutableList<Leg>>()
        fun table(x: Leg) = if (stations[x.a].metro) tables.firstOrNull { it.kind == 2 && it.at.containsKey(x.a) && it.at.containsKey(x.b) } else null
        for (r in j.rides) { val g = groups.lastOrNull(); if (g != null && stations[g[0].a].metro == stations[r.a].metro && table(g[0]) === table(r)) g += r else groups += arrayListOf(r) }
        for (g in groups) {
            val a = g.first().a
            val b = g.last().b
            if (stations[a].metro) { val p = table(g[0])?.price(a, b); if (p == null) known = false else metro += p }
            else if (g.any { it.train!!.ac }) { val p = tables.firstOrNull { it.kind == 1 }?.price(a, b); second = if (p == null || second == null) null else second + p; first = if (p == null || first == null) null else first + p }
            else { val t = tables.filter { it.kind == 0 }; val p = t.getOrNull(0)?.price(a, b); val q = t.getOrNull(1)?.price(a, b); second = if (p == null || second == null) null else second + p; first = if (q == null || first == null) null else first + q }
        }
        return Cost(second, first, metro, j.legs.filter { it.train == null && it.meters > WALK }.sumOf { Fares.short(it.line.first(), it.meters, it.begin)?.rupees ?: 0 }, known)
    }

    /** The cheapest ticket between two stations of one system. */
    fun fare(a: Station, b: Station): Int? = tables.firstNotNullOfOrNull { t -> if (t.kind != 1) t.price(a.id, b.id) else null }

    companion object {
        private const val FAR = 1_000_000
        private const val REACH = 12_000
        const val CHANGE = 5
        /** On foot up to about a kilometre, beyond that by auto or bus. */
        fun gettingThere(m: Double) = if (m * 1.3 <= WALK) (m * 1.3 / 78).toInt() + 1 else (m * 1.4 / 270).toInt() + 5
        const val WALK = 1300.0
        fun weekday(c: Calendar) = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
        fun minute(c: Calendar) = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }
}

/** The cities with a file of their own. */
class City(val name: String, val file: String, val box: Box, val lines: Int, val stations: Int) {
    fun near(p: LL, m: Double = 12_000.0): Boolean { val d = m / 111_000; return p.lat in box.south - d..box.north + d && p.lon in box.west - d * 1.08..box.east + d * 1.08 }
    companion object { fun list(json: String) = org.json.JSONArray(json).objects().map { City(it.getString("name"), it.getString("file"), Box(it.getDouble("s"), it.getDouble("w"), it.getDouble("n"), it.getDouble("e")), it.getInt("lines"), it.getInt("stations")) } }
}
