package app.naksha.core

import java.io.DataInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.zip.GZIPInputStream

/** Long-distance trains of Indian Railways, from the yearly book "Trains at a Glance". */
class India(input: InputStream) {
    class Station(val id: Int, val code: String, val name: String, val at: LL?)
    /** Minutes from midnight of the first day, or NONE. [sure] is false when the first stop in the book may not be where the train starts. */
    class Train(val number: String, val name: String, private val days: Int, val sure: Boolean, private val from: Int, private val to: Int, val stops: IntArray, val arrive: IntArray, val leave: IntArray) {
        fun time(i: Int) = if (leave[i] != NONE) leave[i] else arrive[i]
        val knowsDays get() = days != 0
        /** Does it start on this weekday (0 is Monday)? */
        fun starts(weekday: Int) = days == 0 || days shr weekday and 1 != 0
        /** Some trains keep other times in the monsoon. */
        fun season(monthDay: Int) = from == 0 || if (from <= to) monthDay in from..to else monthDay >= from || monthDay <= to
        fun days(): String = if (days == 0) "Days not given" else if (days == 127) "Every day" else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> days shr i and 1 != 0 }.joinToString(", ")
    }

    val stations: List<Station>
    val trains: List<Train>

    init {
        val d = DataInputStream(GZIPInputStream(input).buffered(1 shl 15))
        fun text() = ByteArray(d.readUnsignedByte()).also(d::readFully).toString(Charsets.UTF_8)
        d.use {
            require(d.readInt() == 0x4E495231) { "not a timetable" }
            stations = List(d.readUnsignedShort()) { val c = text(); val n = text(); val p = LL(d.readInt() / 1e6, d.readInt() / 1e6); Station(it, c, n, p.takeIf(LL::ok)) }
            trains = List(d.readUnsignedShort()) {
                val number = text(); val name = text(); val days = d.readUnsignedByte(); val sure = d.readUnsignedByte() == 1; val f = d.readUnsignedShort(); val t = d.readUnsignedShort()
                val n = d.readUnsignedByte(); val s = IntArray(n); val a = IntArray(n); val l = IntArray(n)
                for (i in 0 until n) { s[i] = d.readUnsignedShort(); a[i] = d.readUnsignedShort(); l[i] = d.readUnsignedShort() }
                Train(number, name, days, sure, f, t, s, a, l)
            }
        }
    }

    fun station(name: String, at: LL): Station? {
        val n = name.lowercase()
        fun same(s: Station) = s.name.lowercase().split(' ', '.').any { it.length > 3 && it in n } || s.code.isNotEmpty() && name.split(' ', '(', ')').contains(s.code)
        return stations.filter { it.at != null }.map { it to Geo.meters(it.at!!, at) }.filter { it.second < if (same(it.first)) 2500 else 700 }.minByOrNull { it.second + if (same(it.first)) 0 else 2000 }?.first
    }

    fun near(p: LL, m: Double): List<Pair<Station, Double>> = stations.mapNotNull { s -> s.at?.let { s to Geo.meters(it, p) } }.filter { it.second < m }.sortedBy { it.second }

    /** A train at a stop. [day]: days from today, [minute]: time of that day. */
    class Call(val train: Train, val index: Int, val day: Int, val minute: Int)

    private fun Calendar.plus(days: Int) = (clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, days) }

    /** Trains that leave a station in the next [hours]. */
    fun board(s: Station, now: Calendar, hours: Int = 24): List<Call> {
        val from = Trains.minute(now)
        val out = ArrayList<Call>()
        for (t in trains) for (i in 0 until t.stops.size - 1) if (t.stops[i] == s.id) for (d in 0..(from / 60 + hours) / 24) {
            val m = t.time(i)
            if (m == NONE) continue
            val at = d * 1440 + m % 1440
            if (at < from || at > from + hours * 60) continue
            val start = now.plus(d - m / 1440)
            if (t.starts(Trains.weekday(start)) && t.season(monthDay(start))) out += Call(t, i, d, m % 1440)
        }
        return out.sortedBy { it.day * 1440 + it.minute }
    }

    /** A direct train. The times are those at the two stations, [days] is how many midnights lie between. */
    class Trip(val train: Train, val a: Int, val b: Int, val day: Int, val leave: Int, val arrive: Int) { val minutes get() = train.arrive[b].let { if (it != NONE) it else train.leave[b] } - train.time(a) }

    /** Direct trains between two places, from stations up to [reach] metres away, leaving within two days. */
    fun between(a: LL, b: LL, now: Calendar, reach: Double = 25_000.0, days: Int = 2): List<Trip> {
        val from = near(a, reach).associate { it.first.id to it.second }
        val to = near(b, reach).associate { it.first.id to it.second }
        if (from.isEmpty() || to.isEmpty()) return emptyList()
        val out = ArrayList<Trip>()
        for (t in trains) {
            // The stop nearest to each end, not the first that is close enough.
            val i = t.stops.indices.filter { t.stops[it] in from }.minByOrNull { from[t.stops[it]]!! } ?: continue
            val j = t.stops.indices.filter { it > i && t.stops[it] in to }.minByOrNull { to[t.stops[it]]!! } ?: continue
            val m = t.time(i)
            val z = if (t.arrive[j] != NONE) t.arrive[j] else t.leave[j]
            if (m == NONE || z == NONE) continue
            for (d in 0 until days) {
                val at = d * 1440 + m % 1440
                if (at < Trains.minute(now) + 20) continue
                val start = now.plus(d - m / 1440)
                if (t.starts(Trains.weekday(start)) && t.season(monthDay(start))) { out += Trip(t, i, j, d, m % 1440, z % 1440); break }
            }
        }
        return out.sortedBy { it.day * 1440 + it.leave }
    }

    fun find(q: String): List<Train> { val s = q.trim(); return if (s.length < 3) emptyList() else trains.filter { if (s.all(Char::isDigit)) it.number.startsWith(s) else it.name.contains(s, true) }.distinctBy { it.number }.take(8) }

    companion object {
        const val NONE = 0xFFFF
        fun monthDay(c: Calendar) = (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }
}
