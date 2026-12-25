package app.naksha.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where you were, day by day. It lives in files on this phone and goes nowhere. */
class Days(private val dir: File) {
    class Fix(val time: Long, val at: LL, val error: Float)
    /** A stay has one place, a way has a line. */
    class Part(val stay: Boolean, val begin: Long, val end: Long, val at: LL, val line: List<LL>, val meters: Double) {
        val minutes get() = ((end - begin) / 60_000).toInt()
        /** Metres a second on the way. */
        val pace get() = if (end > begin) meters / ((end - begin) / 1000.0) else 0.0
        val walked get() = pace < 2.1
    }

    private fun name(t: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))
    private fun file(day: String) = File(dir, "$day.csv")

    @Synchronized fun add(f: Fix) {
        if (!f.at.ok() || f.error > 600) return
        dir.mkdirs()
        file(name(f.time)).appendText("%d,%.5f,%.5f,%.0f\n".format(Locale.US, f.time, f.at.lat, f.at.lon, f.error))
    }
    @Synchronized fun days(): List<String> = (dir.list() ?: emptyArray()).filter { it.matches(Regex("\\d{4}-\\d\\d-\\d\\d\\.csv")) }.map { it.removeSuffix(".csv") }.sortedDescending()
    @Synchronized fun read(day: String): List<Fix> = file(day).takeIf { it.exists() }?.readLines()?.mapNotNull { l -> val x = l.split(","); if (x.size < 4) null else Fix(x[0].toLongOrNull() ?: return@mapNotNull null, LL(x[1].toDoubleOrNull() ?: return@mapNotNull null, x[2].toDoubleOrNull() ?: return@mapNotNull null), x[3].toFloatOrNull() ?: 0f) }?.sortedBy { it.time } ?: emptyList()
    fun raw(day: String) = file(day).readText()
    /** Puts back a day that is not here. */
    @Synchronized fun put(day: String, text: String) { if (day.matches(Regex("\\d{4}-\\d\\d-\\d\\d")) && !file(day).exists()) { dir.mkdirs(); file(day).writeText(text) } }
    @Synchronized fun delete(day: String) { file(day).delete() }
    @Synchronized fun clear() { dir.listFiles()?.forEach { it.delete() } }
    /** Keeps only the last [n] days. */
    fun keep(n: Int, now: Long) { val first = name(now - n * 86_400_000L); for (d in days()) if (d < first) delete(d) }

    // What a stay is called, once you have asked for it.
    private val names = File(dir, "names.json")
    private fun cell(p: LL) = "%.3f,%.3f".format(Locale.US, p.lat, p.lon)
    @Synchronized private fun known() = try { org.json.JSONObject(names.readText()) } catch (e: java.io.IOException) { org.json.JSONObject() } catch (e: org.json.JSONException) { org.json.JSONObject() }
    fun called(p: LL): String = known().optString(cell(p))
    @Synchronized fun call(p: LL, n: String) { dir.mkdirs(); names.writeText(known().put(cell(p), n).toString()) }

    companion object {
        private const val NEAR = 170.0
        private const val STAY = 8 * 60_000L

        /** Turns positions into stays and ways. The phone is silent while it lies still, so a gap at one place is a stay. */
        fun parts(all: List<Fix>, now: Long): List<Part> {
            // A single far jump between two close ones is a mistake of the network.
            val f = all.filterIndexed { i, x -> val a = all.getOrNull(i - 1); val b = all.getOrNull(i + 1); a == null || b == null || !(Geo.meters(a.at, x.at) > 1500 && Geo.meters(x.at, b.at) > 1500 && Geo.meters(a.at, b.at) < 400) }
            if (f.isEmpty()) return emptyList()
            class S(val a: Int, val b: Int, val at: LL, val begin: Long, val end: Long)
            val stays = ArrayList<S>()
            var i = 0
            while (i < f.size) {
                var lat = f[i].at.lat; var lon = f[i].at.lon; var n = 1
                var j = i
                while (j + 1 < f.size && Geo.meters(LL(lat / n, lon / n), f[j + 1].at) < NEAR + minOf(f[j + 1].error, 150f)) { j++; lat += f[j].at.lat; lon += f[j].at.lon; n++ }
                val at = LL(lat / n, lon / n)
                // It was left some time before the next position came: at the pace of a bus, or half way through a short gap.
                val end = if (j + 1 < f.size) { val m = Geo.meters(at, f[j + 1].at); maxOf(f[j].time, f[j + 1].time - (m / 4.5 * 1000).toLong()) } else minOf(now, f[j].time + 6 * 3600_000L)
                if (end - f[i].time >= STAY) { stays += S(i, j, at, f[i].time, end); i = j + 1 } else i++
            }
            val out = ArrayList<Part>()
            fun way(from: S?, a: Int, b: Int, to: S?) {
                val line = listOfNotNull(from?.at) + (a..b).map { f[it].at } + listOfNotNull(to?.at)
                if (line.size < 2) return
                val m = line.zipWithNext { p, q -> Geo.meters(p, q) }.sum()
                val begin = from?.end ?: f[a].time
                val end = to?.begin ?: f[b].time
                if (m > 250 && end > begin) out += Part(false, begin, end, line.last(), line, m)
            }
            var at = 0
            var last: S? = null
            for (s in stays) {
                val old = last
                // Back at the same spot after a moment: still the same stay.
                if (old != null && Geo.meters(old.at, s.at) < NEAR && s.a - at < 3 && s.begin - old.end < 12 * 60_000) { out.removeAt(out.size - 1); val x = S(old.a, s.b, old.at, old.begin, s.end); out += Part(true, x.begin, x.end, x.at, listOf(x.at), 0.0); last = x; at = s.b + 1; continue }
                way(old, at, s.a - 1, s)
                out += Part(true, s.begin, s.end, s.at, listOf(s.at), 0.0)
                last = s; at = s.b + 1
            }
            way(last, at, f.size - 1, null)
            return out
        }
    }
}
