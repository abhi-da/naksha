package app.naksha.core

/** Will it rain on the way, and would leaving a little later help? */
object Rain {
    /** A point of the way and how many seconds after leaving you are there. */
    class Spot(val name: String, val at: LL, val after: Double)
    /** Chance in per cent and amount in mm for each hour, the first being the hour that has begun. */
    class Hours(val chance: IntArray, val mm: DoubleArray) { fun wet(h: Int) = h in chance.indices && chance[h] >= 50 && mm[h] >= .2 }
    class Advice(val text: String, val later: Int)

    /** Up to six points, evenly spread over the time of the trip. */
    fun spots(r: Route): List<Spot> {
        val j = r.journey
        // On a train you are dry. Only the ways to, between and from the stations count.
        if (j != null) return j.legs.filter { it.train == null && it.end > it.begin }.map { Spot(if (it.from.isEmpty()) "the start" else if (it.to.isEmpty()) "the end" else it.to, it.line.last(), (it.begin - j.leave) * 60.0) }
        val n = (r.seconds / 900).toInt().coerceIn(1, 5)
        return (0..n).map { k ->
            val i = r.secs.indexOfFirst { it >= r.secs.last() * k / n }.coerceAtLeast(0)
            Spot(if (k == 0) "the start" else if (k == n) "the end" else r.steps.lastOrNull { it.begin <= i && it.street.isNotEmpty() }?.street ?: "the middle of the way", r.line[i], r.seconds * k / n)
        }
    }

    /** [start]: seconds from the beginning of the first hour until you leave. [clock]: turns minutes from leaving into a time to show. */
    fun advise(spots: List<Spot>, sky: List<Hours>, start: Double, clock: (Int) -> String): Advice? {
        fun wet(later: Int) = spots.indices.firstOrNull { sky.getOrNull(it)?.wet(((start + later * 60 + spots[it].after) / 3600).toInt()) == true }
        val i = wet(0) ?: return null
        val better = (15..180 step 15).firstOrNull { wet(it) == null }
        val near = spots[i].name.let { if (it == "the start") "when you leave" else if (it == "the end") "when you arrive" else "near $it" }
        return Advice("Rain likely $near, around ${clock((spots[i].after / 60).toInt())}" + if (better != null) ". Leaving ${Fmt.duration(better * 60.0)} later looks dry." else ". It looks wet for the next hours.", better ?: 0)
    }
}
