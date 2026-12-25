package app.naksha.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A walk through the hills: from OpenStreetMap, from a GPX file or recorded by you. */
class Trail(val id: String, val name: String, val lines: List<List<LL>>, val tags: Map<String, String> = emptyMap(), val heights: List<Double> = emptyList(), val times: List<Long> = emptyList()) {
    /** The way in walking order; gaps between parts are walked in a straight line. */
    val line: List<LL> by lazy { lines.flatten() }
    val meters: Double by lazy { lines.sumOf { l -> l.zipWithNext { a, b -> Geo.meters(a, b) }.sum() } }
    val gaps: Int get() = lines.size - 1
    fun with(h: List<Double>) = Trail(id, name, lines, tags, h, times)
    fun named(n: String) = Trail(id, n, lines, tags, heights, times)
    fun back() = Trail(id, name, lines.map { it.reversed() }.reversed(), tags, heights.reversed())

    val up: Double by lazy { climb(heights) }
    val down: Double by lazy { climb(heights.reversed()) }
    val loop: Boolean get() = line.size > 3 && Geo.meters(line.first(), line.last()) < 150

    companion object {
        /** Wiggles under 6 m are errors of the height data, not hills. */
        fun climb(h: List<Double>): Double { var up = 0.0; var low = h.firstOrNull() ?: 0.0; var top = low; for (x in h) { if (x > top) top = x; if (top - x > 6 || x < low) { if (top - low > 6) up += top - low; low = x; top = x } }; if (top - low > 6) up += top - low; return up }

        /** 4 km an hour, and an hour more for every 600 m up. Without rests. */
        fun seconds(meters: Double, up: Double) = meters / 4000 * 3600 + up / 600 * 3600
        fun grade(meters: Double, up: Double): String { val e = meters / 1000 + up / 60; return if (e < 8) "Easy" else if (e < 20) "Moderate" else if (e < 32) "Hard" else "Very hard" }

        /** Joins the parts in the order they are listed, turning each so that it goes on where the last one ended. */
        fun join(parts: List<List<LL>>): List<List<LL>> {
            val out = ArrayList<MutableList<LL>>()
            for (p in parts) {
                if (p.size < 2) continue
                val l = out.lastOrNull()
                if (l == null) { out += p.toMutableList(); continue }
                val tail = l.last()
                val near = 25.0
                if (Geo.meters(tail, p.first()) < near) { l += p.drop(1); continue }
                if (Geo.meters(tail, p.last()) < near) { l += p.reversed().drop(1); continue }
                // Only the very first part can still be turned round.
                if (l.size == (parts.first { it.size > 1 }).size && out.size == 1) {
                    if (Geo.meters(l.first(), p.first()) < near) { l.reverse(); l += p.drop(1); continue }
                    if (Geo.meters(l.first(), p.last()) < near) { l.reverse(); l += p.reversed().drop(1); continue }
                }
                out += p.toMutableList()
            }
            // Parts that were listed out of order.
            var again = true
            while (again) {
                again = false
                loop@ for (i in out.indices) for (k in out.indices) if (i != k) {
                    val a = out[i]; val b = out[k]
                    if (Geo.meters(a.last(), b.first()) < 25) a += b.drop(1)
                    else if (Geo.meters(a.last(), b.last()) < 25) a += b.reversed().drop(1)
                    else if (Geo.meters(a.first(), b.first()) < 25) { a.reverse(); a += b.drop(1) }
                    else continue
                    out.removeAt(k); again = true; break@loop
                }
            }
            return out
        }

        /** Where somebody is on a way: metres done, and metres away from it. [from] keeps the place on a way that crosses itself. */
        class Spot(val done: Double, val off: Double)
        fun spot(p: LL, line: List<LL>, from: Double = -1.0): Spot? {
            if (line.size < 2) return null
            var best: Spot? = null; var score = 1e18; var m = 0.0
            for (i in 1 until line.size) {
                val a = line[i - 1]; val b = line[i]
                val len = Geo.meters(a, b)
                val k = Math.cos(Math.toRadians(p.lat))
                val dx = (b.lon - a.lon) * k; val dy = b.lat - a.lat
                val q = dx * dx + dy * dy
                val t = if (q == 0.0) 0.0 else (((p.lon - a.lon) * k * dx + (p.lat - a.lat) * dy) / q).coerceIn(0.0, 1.0)
                val off = Geo.meters(p, LL(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
                val done = m + len * t
                // Nobody jumps: a place far along costs as much as a little distance.
                val s = off + if (from >= 0) Math.min(Math.abs(done - from) * .08, 60.0) else done * .001
                if (s < score) { score = s; best = Spot(done, off) }
                m += len
            }
            return best
        }

        /** Even steps along a way, to read heights at. */
        fun even(line: List<LL>, n: Int): List<LL> {
            if (line.size < 2) return line
            val run = DoubleArray(line.size).also { for (i in 1 until line.size) it[i] = it[i - 1] + Geo.meters(line[i - 1], line[i]) }
            if (run.last() == 0.0) return listOf(line[0])
            var k = 1
            return (0 until n).map { i -> val m = run.last() * i / (n - 1); while (k < line.size - 1 && run[k] < m) k++; val d = run[k] - run[k - 1]; val t = if (d > 0) ((m - run[k - 1]) / d).coerceIn(0.0, 1.0) else 0.0; LL(line[k - 1].lat + (line[k].lat - line[k - 1].lat) * t, line[k - 1].lon + (line[k].lon - line[k - 1].lon) * t) }
        }
    }
}

/** GPX, the file format that every walking app reads and writes. */
object Gpx {
    private val iso get() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun plain(s: String) = s.removePrefix("<![CDATA[").removeSuffix("]]>").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").trim()

    fun write(t: Trail): String {
        val f = iso
        val s = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Naksha\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<metadata><name>${esc(t.name)}</name></metadata>\n<trk><name>${esc(t.name)}</name>\n")
        var i = 0
        for (l in t.lines) {
            s.append("<trkseg>\n")
            for (p in l) {
                s.append("<trkpt lat=\"%.6f\" lon=\"%.6f\">".format(Locale.US, p.lat, p.lon))
                if (t.heights.size == t.line.size) s.append("<ele>%.1f</ele>".format(Locale.US, t.heights[i]))
                if (t.times.size == t.line.size) s.append("<time>${f.format(Date(t.times[i]))}</time>")
                s.append("</trkpt>\n"); i++
            }
            s.append("</trkseg>\n")
        }
        return s.append("</trk>\n</gpx>\n").toString()
    }

    private val POINT = Regex("<(?:\\w+:)?(trkpt|rtept)\\b([^>]*?)(/>|>(.*?)</(?:\\w+:)?\\1>)", RegexOption.DOT_MATCHES_ALL)
    private val LAT = Regex("\\blat\\s*=\\s*[\"']([-0-9.eE+]+)[\"']")
    private val LON = Regex("\\blon\\s*=\\s*[\"']([-0-9.eE+]+)[\"']")
    private val ELE = Regex("<(?:\\w+:)?ele>\\s*([-0-9.eE+]+)")
    private val TIME = Regex("<(?:\\w+:)?time>\\s*([^<\\s]+)")
    private val NAME = Regex("<(?:\\w+:)?name>(.*?)</", RegexOption.DOT_MATCHES_ALL)

    /** Reads tracks, or else routes. Null if there is no way in it. */
    fun read(text: String, file: String = "Trek"): Trail? {
        val kind = if (text.contains("trkpt")) "trkseg" else "rte"
        val lines = ArrayList<List<LL>>(); val h = ArrayList<Double>(); val times = ArrayList<Long>()
        val f = iso
        var n = 0
        for (part in text.split(Regex("<(?:\\w+:)?$kind[\\s>]")).drop(1)) {
            val l = ArrayList<LL>()
            for (m in POINT.findAll(part)) {
                val lat = LAT.find(m.groupValues[2])?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
                val lon = LON.find(m.groupValues[2])?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || n++ > 200_000) continue
                l += LL(lat, lon)
                ELE.find(m.groupValues[4])?.groupValues?.get(1)?.toDoubleOrNull()?.let { h += it }
                TIME.find(m.groupValues[4])?.groupValues?.get(1)?.let { s -> try { times += f.parse(s.take(19) + "Z")!!.time } catch (e: java.text.ParseException) { } }
            }
            if (l.size > 1) lines += l else { repeat(l.size) { h.removeLastOrNull(); times.removeLastOrNull() } }
        }
        if (lines.isEmpty()) return null
        val all = lines.sumOf { it.size }
        val name = NAME.find(text.substringAfter("<trk", text.substringAfter("<rte", text)))?.groupValues?.get(1)?.let(::plain)?.ifEmpty { null } ?: file.removeSuffix(".gpx")
        return Trail("gpx", name.take(120), lines, emptyMap(), if (h.size == all) h else emptyList(), if (times.size == all) times else emptyList())
    }

    /** Leaves out the first and last [meters], so that nobody can see where you live or parked. */
    fun trim(t: Trail, meters: Double): Trail {
        if (meters <= 0) return t
        val pts = t.line; if (pts.size < 3) return t
        val a = pts.indexOfFirst { Geo.meters(it, pts.first()) > meters }; val b = pts.indexOfLast { Geo.meters(it, pts.last()) > meters }
        if (a < 0 || b - a < 2) return Trail(t.id, t.name, emptyList())
        var i = 0
        val lines = t.lines.map { l -> l.filter { i++ in a..b } }.filter { it.size > 1 }
        val whole = lines.sumOf { it.size } == b - a + 1
        return Trail(t.id, t.name, lines, t.tags, if (whole && t.heights.size == pts.size) t.heights.subList(a, b + 1) else emptyList(), if (whole && t.times.size == pts.size) t.times.subList(a, b + 1) else emptyList())
    }
}

/** A walk being recorded. Weak and doubtful positions are left out. */
class Track(val name: String, val follow: Trail? = null) {
    class Point(val at: LL, val height: Double, val time: Long, val cut: Boolean)
    val points = ArrayList<Point>()
    var meters = 0.0; private set
    var paused = false; set(v) { if (v && !field) gap = true; field = v }
    private var gap = false
    private var soft: LL? = null
    private var softTime = 0L
    var started = 0L; private set
    /** Time on the move, without rests and pauses. */
    var moving = 0L; private set
    var done = 0.0; private set
    var off = 0.0; private set
    private var far = 0
    var warned = false; private set

    /** Returns the new point if it was taken. */
    fun heard(raw: LL, height: Double, accuracy: Float, time: Long): Point? {
        if (started == 0L) started = time
        if (paused || accuracy > 40f) return null
        val last = points.lastOrNull()
        if (last != null && time <= last.time) return null
        // Positions tremble by some metres. The mean of the last few does so less.
        val was = soft
        val p = if (was == null || last == null || gap || time - softTime > 20_000 || Geo.meters(was, raw) > 60) raw else LL(was.lat + (raw.lat - was.lat) * .4, was.lon + (raw.lon - was.lon) * .4)
        if (last != null) {
            if (!gap && Geo.meters(last.at, raw) / ((time - last.time) / 1000.0) > 15) return null       // no one walks at 54 km/h
            soft = p; softTime = time
            val m = Geo.meters(last.at, p)
            if (m < maxOf(10.0, accuracy * .5) && !gap) return null
        } else { soft = p; softTime = time }
        val x = Point(p, height, time, gap && last != null)
        add(x)
        follow?.let { t ->
            Trail.spot(p, t.line, if (points.size > 1) done else -1.0)?.let { v ->
                off = v.off
                if (v.off < 60) done = v.done
                far = if (v.off > 60 + accuracy) far + 1 else 0
                if (far == 0) warned = false
            }
        }
        return x
    }

    fun add(x: Point) {
        val last = points.lastOrNull()
        if (started == 0L) started = x.time
        if (last != null && !x.cut) { val m = Geo.meters(last.at, x.at); meters += m; val s = x.time - last.time; if (m / (s / 1000.0) > .25) moving += s }
        gap = false
        points += x
    }

    /** True once each time you leave the trail for longer. */
    fun lost(): Boolean { if (far >= 3 && !warned) { warned = true; return true }; return false }

    fun trail(title: String = name): Trail {
        val lines = ArrayList<MutableList<Point>>()
        for (p in points) if (lines.isEmpty() || p.cut) lines += mutableListOf(p) else lines.last() += p
        val l = lines.filter { it.size > 1 }
        return Trail("own", title, l.map { x -> x.map { it.at } }, emptyMap(), l.flatten().map { it.height }.let { h -> if (h.any { it.isNaN() }) emptyList() else h }, l.flatten().map { it.time })
    }
}
