package app.naksha.core

/** Turns a city's network into things to draw. */
object Transit {
    class Piece(val points: List<LL>, val color: Int, val side: Double)
    class Stop(val name: String, val at: LL, val color: Int, val rank: Int)

    fun lines(t: Trains, only: Int = -1): List<Piece> = t.links.flatMap { k ->
        // Neighbouring pieces have to run the same way, or lines side by side would swap places.
        val way = Geo.bearing(k.points.first(), k.points.last())
        val p = if (way in 135.0..315.0) k.points.reversed() else k.points
        val on = t.lines.filter { k.lines shr it.id and 1 != 0 && (only < 0 || only == it.id) }.distinctBy { it.color }
        on.mapIndexed { i, l -> Piece(p, l.color, i - (on.size - 1) / 2.0) }
    }

    /** Where several lines meet, one name is enough. */
    fun stops(t: Trains, only: Int = -1): List<Stop> {
        val out = ArrayList<Stop>()
        for ((s, l) in t.stations.map { it to t.linesAt(it) }.filter { x -> x.second.isNotEmpty() && (only < 0 || x.second.any { it.id == only }) }.sortedByDescending { it.second.size }) {
            val near = out.any { it.name.equals(s.name, true) && Geo.meters(it.at, s.at) < 400 }
            val c = if (only >= 0) t.lines[only].color else if (l.size > 1) 0xFF56615C.toInt() else l[0].color
            if (!near) out += Stop(s.name, s.at, c, -l.size)
        }
        return out
    }
}
