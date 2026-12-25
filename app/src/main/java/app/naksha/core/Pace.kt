package app.naksha.core

import java.util.Calendar
import kotlin.math.floor
import kotlin.math.max

/**
 * How long your own trips really take. Every road is cut into short pieces by place and direction, and each piece
 * remembers the time it took against the time the map expected, for each hour of the day.
 */
object Pace {
    class Piece(val key: Long, val from: Double, val to: Double, val seconds: Double)
    class Seen(val expected: Double, val actual: Double)

    /** A square of about 270 m, and one of eight directions. */
    fun key(p: LL, bearing: Double): Long = (floor((p.lat + 90) * 400).toLong() shl 24) or (floor((p.lon + 180) * 400).toLong() shl 4) or (Math.round(bearing / 45) % 8)

    fun slot(c: Calendar): Int = (when (c.get(Calendar.DAY_OF_WEEK)) { Calendar.SUNDAY -> 2; Calendar.SATURDAY -> 1; else -> 0 }) * 24 + c.get(Calendar.HOUR_OF_DAY)

    fun pieces(r: Route): List<Piece> {
        val out = ArrayList<Piece>()
        val total = r.along.lastOrNull() ?: return out
        var i = 0
        fun seconds(d: Double): Double { while (i < r.along.size - 2 && r.along[i + 1] < d) i++; val a = r.along[i]; val b = r.along[i + 1]; return r.secs[i] + (r.secs[i + 1] - r.secs[i]) * if (b > a) ((d - a) / (b - a)).coerceIn(0.0, 1.0) else 1.0 }
        var d = 0.0
        var t = 0.0
        while (d < total - 1) {
            val e = minOf(total, d + 110)
            val z = seconds(e)
            val k = key(Geo.between(r.line[i], r.line[i + 1], .5).let { if (r.along[i + 1] - r.along[i] > 200) Geo.between(r.line[i], r.line[i + 1], ((d + e) / 2 - r.along[i]).coerceAtLeast(0.0) / (r.along[i + 1] - r.along[i])) else it }, Geo.bearing(r.line[i], r.line[i + 1]))
            val last = out.lastOrNull()
            if (last != null && last.key == k) out[out.size - 1] = Piece(k, last.from, e, last.seconds + z - t) else out += Piece(k, d, e, z - t)
            d = e
            t = z
        }
        return out
    }

    class Guess(val seconds: Double, val known: Double)

    /** What this route will probably take. [known] is the share of it that you have travelled before at such a time. */
    fun guess(r: Route, slot: Int, look: (Long, Int) -> Seen?): Guess {
        val day = slot / 24 * 24
        var all = 0.0
        var known = 0.0
        for (p in pieces(r)) {
            var e = 0.0
            var a = 0.0
            for ((h, w) in listOf(0 to 1.0, -1 to .4, 1 to .4)) { val s = slot - day + h; if (s in 0..23) look(p.key, day + s)?.let { e += it.expected * w; a += it.actual * w } }
            if (e > 0) known += p.seconds
            // One trip alone may have been odd, so a little of the map's own guess is always mixed in.
            all += p.seconds * ((a + p.seconds * .5) / (e + p.seconds * .5)).coerceIn(.4, 6.0)
        }
        return Guess(all, if (r.seconds > 0) known / max(1.0, r.secs.last()) else 0.0)
    }

    /** Watches a trip and gives out each piece once it is behind you. Pieces that were entered halfway do not count. */
    class Log(r: Route) {
        private val list = pieces(r)
        private var n = -1
        private var since = 0L
        private var last = -1.0
        private var lastTime = 0L

        fun moved(done: Double, time: Long): List<Triple<Long, Double, Double>> {
            val out = ArrayList<Triple<Long, Double, Double>>()
            val gap = time - lastTime
            if (last < 0 || done < last - 60 || done > last + 1500 || gap > 60_000) { n = list.indexOfFirst { it.from >= done }.let { if (it < 0) list.size else it }; since = 0 }
            else while (n < list.size && done >= (if (since == 0L) list[n].from else list[n].to)) {
                val at = if (since == 0L) list[n].from else list[n].to
                val t = lastTime + if (done > last) ((at - last) / (done - last) * gap).toLong().coerceIn(0, gap) else gap
                if (since == 0L) { since = t; continue }
                val p = list[n++]
                val s = (t - since) / 1000.0
                if (p.to - p.from > 60 && s > 1 && s < p.seconds * 12 + 600) out += Triple(p.key, p.seconds, s)
                since = t
            }
            last = done
            lastTime = time
            return out
        }
    }
}
