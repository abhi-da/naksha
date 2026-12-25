package app.naksha.core

import kotlin.math.*

/** A point on the earth, in degrees. */
data class LL(val lat: Double, val lon: Double) {
    fun ok() = lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
}

data class Box(val south: Double, val west: Double, val north: Double, val east: Double) {
    val center get() = LL((south + north) / 2, (west + east) / 2)
    operator fun contains(p: LL) = p.lat in south..north && p.lon in west..east

    companion object {
        fun of(points: List<LL>) = Box(points.minOf { it.lat }, points.minOf { it.lon }, points.maxOf { it.lat }, points.maxOf { it.lon })
    }
}

object Geo {
    private const val R = 6371008.8

    fun meters(a: LL, b: LL): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    /** Compass direction from a to b, 0 to 360. */
    fun bearing(a: LL, b: LL): Double {
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val d = Math.toRadians(b.lon - a.lon)
        return (Math.toDegrees(atan2(sin(d) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(d))) + 360) % 360
    }

    fun turn(from: Double, to: Double): Double = ((to - from + 540) % 360) - 180

    /** Google's polyline format. Valhalla uses 6 decimals. */
    fun decode(s: String, decimals: Int = 6): List<LL> {
        val f = 10.0.pow(-decimals)
        val out = ArrayList<LL>(s.length / 4)
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < s.length) {
            for (k in 0..1) {
                var shift = 0
                var r = 0L
                while (i < s.length) {
                    val b = s[i++].code - 63
                    r = r or ((b and 31).toLong() shl shift)
                    shift += 5
                    if (b < 32) break
                }
                val d = if (r and 1L != 0L) (r shr 1).inv() else r shr 1
                if (k == 0) lat += d else lon += d
            }
            out.add(LL(lat * f, lon * f))
        }
        return out
    }

    fun encode(line: List<LL>, decimals: Int = 6): String {
        val f = 10.0.pow(decimals)
        val b = StringBuilder(line.size * 6)
        var lat = 0L
        var lon = 0L
        fun put(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 32) { b.append(((32 or (x and 31).toInt()) + 63).toChar()); x = x shr 5 }; b.append((x.toInt() + 63).toChar()) }
        for (p in line) { val y = Math.round(p.lat * f); val x = Math.round(p.lon * f); put(y - lat); put(x - lon); lat = y; lon = x }
        return b.toString()
    }

    /** A circle of so many metres, as points. */
    fun circle(p: LL, m: Double, n: Int = 40): List<LL> = (0..n).map { val a = 2 * PI * it / n; LL(p.lat + m * cos(a) / 110574, p.lon + m * sin(a) / (111320 * cos(Math.toRadians(p.lat)))) }

    class Snap(val point: LL, val segment: Int, val t: Double, val off: Double)

    /** The nearest point of a line, looking only at segments from..to. */
    fun snap(p: LL, line: List<LL>, from: Int = 0, to: Int = line.size - 2): Snap? {
        if (line.size < 2) return null
        val kx = cos(Math.toRadians(p.lat)) * 111320.0
        val ky = 110574.0
        var best = Double.MAX_VALUE
        var bi = 0
        var bt = 0.0
        for (i in max(0, from)..min(to, line.size - 2)) {
            val ax = (line[i].lon - p.lon) * kx
            val ay = (line[i].lat - p.lat) * ky
            val dx = (line[i + 1].lon - line[i].lon) * kx
            val dy = (line[i + 1].lat - line[i].lat) * ky
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d < best) { best = d; bi = i; bt = t }
        }
        if (best == Double.MAX_VALUE) return null
        return Snap(between(line[bi], line[bi + 1], bt), bi, bt, best)
    }

    fun between(a: LL, b: LL, t: Double) = LL(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    fun tileX(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    }
}

/** Text for distances, durations and clock times. */
object Fmt {
    var miles = false

    fun distance(m: Double): String = if (miles) {
        val ft = m * 3.28084
        val mi = m / 1609.344
        when {
            ft < 1000 -> "${(ft / 50).roundToInt() * 50} ft"
            mi < 10 -> "${one(mi)} mi"
            else -> "${group(mi.roundToInt())} mi"
        }
    } else when {
        m < 30 -> "${m.roundToInt()} m"
        m < 995 -> "${(m / 10).roundToInt() * 10} m"
        m < 9950 -> "${one(m / 1000)} km"
        else -> "${group((m / 1000).roundToInt())} km"
    }

    /** Rounded the way a person would say it before a turn. */
    fun near(m: Double): String = if (miles) distance(m) else when {
        m < 995 && m >= 100 -> "${(m / 50).roundToInt() * 50} m"
        else -> distance(m)
    }

    fun spoken(m: Double): String {
        val s = near(m)
        return s.replace(" km", if (s == "1 km" || s == "1.0 km") " kilometre" else " kilometres").replace(" mi", " miles").replace(" ft", " feet").replace(Regex(" m$"), " metres").replace("1.0 ", "1 ")
    }

    fun duration(sec: Double): String {
        val min = (sec / 60).roundToInt()
        return when {
            min < 1 -> "1 min"
            min < 60 -> "$min min"
            min < 24 * 60 -> if (min % 60 == 0) "${min / 60} hr" else "${min / 60} hr ${min % 60}"
            else -> "${min / 1440} d ${min % 1440 / 60} hr"
        }
    }

    private fun one(v: Double) = ((v * 10).roundToInt() / 10.0).let { if (it == floor(it)) it.toInt().toString() else it.toString() }
    private fun group(v: Int) = v.toString().reversed().chunked(3).joinToString(",").reversed()
}
