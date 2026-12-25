package app.naksha.store

import app.naksha.core.*
import kotlin.math.*

/** Street names out of the saved map areas. */
class Streets(private val tile: (Int, Int, Int) -> ByteArray?) {
    private val kept = object : LinkedHashMap<Long, List<Mvt.Road>>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, List<Mvt.Road>>?) = size > 12 }

    /** The road that runs from a to b, or nothing if no saved area covers it. */
    @Synchronized fun name(a: LL, b: LL): String {
        val m = Geo.between(a, b, .5)
        val n = 1 shl 14
        val x = ((m.lon + 180) / 360 * n).toInt()
        val y = ((1 - ln(tan(Math.toRadians(m.lat)) + 1 / cos(Math.toRadians(m.lat))) / PI) / 2 * n).toInt()
        val roads = kept.getOrPut(x.toLong() shl 20 or y.toLong()) { try { tile(14, x, y)?.let { Mvt.roads(it, 14, x, y) } ?: emptyList() } catch (e: RuntimeException) { emptyList() } }
        val way = Geo.bearing(a, b)
        var best = ""
        var least = 20.0
        for (r in roads) {
            val s = Geo.snap(m, r.line) ?: continue
            if (s.off >= least) continue
            val t = abs(Geo.turn(way, Geo.bearing(r.line[s.segment], r.line[s.segment + 1])))
            if (min(t, 180 - t) < 32) { least = s.off; best = r.name }
        }
        return best
    }
}
