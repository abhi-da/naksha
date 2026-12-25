package app.naksha.core

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max

/** One train on one day, and where it is: by your own GPS when you are on board, by a live service, or only by the timetable. */
class Run(val number: String, val title: String, val stops: List<Stop>, private val day0: Long) {
    /** Minutes from midnight of the first day. */
    class Stop(val name: String, val code: String, val at: LL?, val arrive: Int, val leave: Int)
    enum class How { CLOCK, PHONE, SERVER }
    /** Between stop [before] and the next, [part] of the way along. [late] in minutes. */
    class Spot(val before: Int, val part: Double, val late: Int, val how: How, val time: Long, val speed: Double = -1.0)

    fun minute(now: Long) = (now - day0) / 60_000.0
    fun time(minute: Int) = day0 + minute * 60_000L
    val begin get() = stops.first().leave
    val end get() = stops.last().arrive

    /** Where it should be if it is [late] minutes behind. */
    fun clock(now: Long, late: Int = 0, how: How = How.CLOCK): Spot {
        val m = minute(now) - late
        if (m <= begin) return Spot(0, 0.0, late, how, now)
        for (i in 0 until stops.size - 1) {
            if (m < stops[i].leave) return Spot(i, 0.0, late, how, now)
            val a = stops[i + 1].arrive
            if (m < a) return Spot(i, ((m - stops[i].leave) / max(1.0, (a - stops[i].leave).toDouble())).coerceIn(0.0, 1.0), late, how, now)
        }
        return Spot(stops.size - 1, 0.0, late, how, now)
    }

    /** Where the phone says it is. Null if you are nowhere near the line. */
    fun phone(p: LL, now: Long, speed: Double = -1.0, last: Spot? = null): Spot? {
        val m = minute(now)
        var best: Spot? = null
        var least = Double.MAX_VALUE
        val known = stops.indices.filter { stops[it].at != null }
        for (i in known) {
            val s = stops[i]
            val d = Geo.meters(s.at!!, p)
            if (d > 900) continue
            // Standing at a station: late only once the planned departure has passed, or if it came in late.
            val late = if (m > s.leave) m - s.leave else if (m < s.arrive) m - s.arrive else 0.0
            val score = d / 1000 + abs(late) / 60 + back(last, i, 0.0)
            if (score < least) { least = score; best = Spot(i, 0.0, Math.round(late).toInt(), How.PHONE, now, speed) }
        }
        for ((i, j) in known.zipWithNext()) {
            val a = stops[i].at!!
            val b = stops[j].at!!
            val long = Geo.meters(a, b)
            val x = Geo.snap(p, listOf(a, b)) ?: continue
            // The track bends, the line between two stations does not.
            if (x.off > max(1500.0, long * .22).coerceAtMost(30_000.0)) continue
            val plan = stops[i].leave + (stops[j].arrive - stops[i].leave) * x.t
            val late = m - plan
            val score = x.off / 1000 / max(1.0, long / 20_000) + abs(late) / 60 + back(last, i, x.t) + .15
            if (score < least) { least = score; best = Spot(i, x.t, Math.round(late).toInt(), How.PHONE, now, speed) }
        }
        return best?.takeIf { abs(it.late) < 16 * 60 }
    }

    /** A train does not go back. */
    private fun back(last: Spot?, i: Int, t: Double) = if (last != null && last.how == How.PHONE && i + t < last.before + last.part - .3) 5.0 else 0.0

    fun place(s: Spot): LL? {
        val a = (s.before downTo 0).firstOrNull { stops[it].at != null } ?: return stops.firstNotNullOfOrNull { it.at }
        val b = (s.before + 1 until stops.size).firstOrNull { stops[it].at != null } ?: return stops[a].at
        return Geo.between(stops[a].at!!, stops[b].at!!, if (a == s.before) s.part else 0.5)
    }

    /** The next stop still to come. */
    fun next(s: Spot, now: Long): Int = if (s.part > 0 || minute(now) - s.late >= stops[s.before].leave) s.before + 1 else s.before
    fun started(s: Spot, now: Long) = s.how != How.CLOCK || minute(now) - s.late >= begin
    fun over(s: Spot) = s.before >= stops.size - 1

    /** When it will probably be at a stop. A late train is not promised to catch up. */
    fun expected(i: Int, s: Spot): Int = stops[i].arrive + max(0, s.late)

    fun words(s: Spot, now: Long): String = when {
        !started(s, now) -> "Has not started yet"
        over(s) -> "Has arrived at ${stops.last().name}"
        s.part == 0.0 -> "At ${stops[s.before].name}"
        s.part > .9 -> "Reaching ${stops[s.before + 1].name}"
        else -> "Between ${stops[s.before].name} and ${stops[s.before + 1].name}"
    }

    companion object {
        fun lateness(m: Int) = if (m > 1) "${Fmt.duration(m * 60.0)} late" else if (m < -1) "${Fmt.duration(-m * 60.0)} early" else "On time"

        private fun midnight(c: Calendar) = (c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }

        /** The run that is on its way now, or else the next one within a week. */
        fun of(n: India, t: India.Train, now: Calendar): Run? {
            val stops = t.stops.indices.filter { t.time(it) != India.NONE }.map { i -> val s = n.stations[t.stops[i]]; Stop(s.name, s.code, s.at, if (t.arrive[i] != India.NONE) t.arrive[i] else t.leave[i], t.time(i)) }
            if (stops.size < 2) return null
            for (back in 4 downTo -7) {
                val d = midnight(now).apply { add(Calendar.DAY_OF_MONTH, -back) }
                if (!t.starts(Trains.weekday(d)) || !t.season(India.monthDay(d))) continue
                val r = Run(t.number, t.name, stops, d.timeInMillis)
                // Trains can be hours late, so yesterday's stays on for a while.
                if (r.minute(now.timeInMillis) < r.end + 150) return r
            }
            return null
        }

        /** A local or metro train. [shift]: minutes between today and its service day, 0, -1440 or 1440. */
        fun of(t: Trains, x: Trains.Train, shift: Int, now: Calendar) = Run(x.number, t.lines[x.line].name, x.stops.indices.map { i -> val s = t.stations[x.stops[i]]; Stop(s.name, "", s.at, x.arrive(i), x.leave(i)) }, midnight(now).timeInMillis + shift * 60_000L)
    }
}

/** Airports with scheduled flights, from OurAirports (public domain). */
class Airports(text: String) {
    class Airport(val iata: String, val icao: String, val name: String, val city: String, val at: LL, val site: String)
    val all = text.split('\n').filter { it.isNotEmpty() }.map { l -> val f = l.split('\t'); Airport(f[0], f[1], f[2], f[3], LL(f[4].toDouble(), f[5].toDouble()), f.getOrElse(6) { "" }) }
    fun near(p: LL, n: Int = 5) = all.map { it to Geo.meters(it.at, p) }.sortedBy { it.second }.take(n)
    fun at(p: LL) = near(p, 1).firstOrNull { it.second < 6000 }?.first
}

/** A trip by bus. Minutes from the start of today. */
/** [rough]: the timetable had impossible running times, so ours are used from the first bus on. */
class BusTrip(val leave: Int, val arrive: Int, val changes: Int, val legs: List<Leg>, val rough: Boolean = false) {
    /** [bus] is empty for a walk. */
    class Leg(val bus: String, val towards: String, val from: String, val to: String, val begin: Int, val end: Int, val stops: Int, val every: Int, val meters: Double, val minutes: Int, val a: String, val b: String)
    val rides get() = legs.filter { it.bus.isNotEmpty() }
}
