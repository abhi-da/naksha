package app.naksha.core

import kotlin.math.max
import kotlin.math.min

/**
 * Follows a route: where you are on it, what comes next, what to say and when to look for a new route.
 * It knows nothing about Android, so all of it can be tested on a computer.
 */
class Guide(val route: Route) {
    class Fix(val at: LL, val speed: Double, val bearing: Double?, val accuracy: Double, val time: Long)

    var segment = 0; private set
    var done = 0.0; private set                 // metres travelled along the route
    var place: LL = route.line.first(); private set
    var heading = if (route.line.size > 1) Geo.bearing(route.line[0], route.line[1]) else 0.0; private set
    var step = 0; private set                   // the step being driven; the next turn is step + 1
    var arrived = false; private set
    var off = false; private set
    var stopsPassed = 0; private set
    private var strays = 0
    private val said = HashSet<Int>()

    val total = route.along.lastOrNull() ?: 0.0
    val left get() = max(0.0, total - done)
    val next get() = route.steps.getOrNull(step + 1)
    val afterNext get() = route.steps.getOrNull(step + 2)
    val toNext get() = next?.let { max(0.0, route.along[it.begin] - done) } ?: left

    /** Time left: whole steps ahead, plus the open part of this one. */
    val secondsLeft: Double get() {
        val s = route.steps.getOrNull(step) ?: return 0.0
        val a = route.along[s.begin]
        val b = route.along[min(s.end, route.along.size - 1)]
        val part = if (b > a) ((b - done) / (b - a)).coerceIn(0.0, 1.0) else 0.0
        return s.seconds * part + route.steps.drop(step + 1).sumOf { it.seconds }
    }

    /** Takes a new position and returns what to say, if anything. */
    fun update(f: Fix): String? {
        if (arrived) return null
        // Look near the last place first, so that a road crossing the route does not cause a jump.
        val reach = max(300.0, f.speed * 20)
        var to = segment
        while (to < route.line.size - 2 && route.along[to] < done + reach) to++
        var from = segment
        while (from > 0 && route.along[from] > done - 60) from--
        var s = Geo.snap(f.at, route.line, from, to) ?: return null
        val limit = (if (route.mode.driving) 40.0 else 28.0) + min(f.accuracy, 45.0)
        if (s.off > limit) Geo.snap(f.at, route.line)?.let { if (it.off < limit * .7) s = it }
        if (s.off > limit) {
            if (++strays >= 3) off = true
            place = f.at
            f.bearing?.let { heading = it }
            return null
        }
        strays = 0
        off = false
        segment = s.segment
        done = route.along[segment] + (route.along[segment + 1] - route.along[segment]) * s.t
        place = s.point
        if (route.line[segment] != route.line[segment + 1]) heading = Geo.bearing(route.line[segment], route.line[segment + 1])
        while (step < route.steps.size - 1 && done >= route.along[route.steps[step + 1].begin] - 4) step++
        while (stopsPassed < route.legEnds.size - 1 && done >= route.along[route.legEnds[stopsPassed]] - 25) stopsPassed++
        if (left < (if (route.mode.driving) 30 else 18)) {
            arrived = true
            return "You have arrived" + (route.stops.lastOrNull()?.name?.takeIf { it.isNotEmpty() && it != "Dropped pin" }?.let { " at $it" } ?: "") + "."
        }
        return speech(f.speed)
    }

    private fun speech(speed: Double): String? {
        val n = next
        if (said.add(-1)) {
            val first = route.steps.first()
            said += (step + 1) * 4 + 2
            if (toNext < 220) said += (step + 1) * 4 + 1
            return first.pre.ifEmpty { first.text } + if (n != null && toNext > 60) " Then, in ${Fmt.spoken(toNext)}, ${coming(n)}" else ""
        }
        n ?: return null
        val v = max(speed, if (route.mode.driving) 8.0 else 1.2)
        val d = toNext
        val key = (step + 1) * 4
        val now = max(if (route.mode.driving) 35.0 else 12.0, v * 4.5)
        val soon = if (route.mode.driving) max(180.0, v * 16) else 60.0
        val far = if (route.mode.driving) max(900.0, v * 50) else 0.0
        return when {
            // The end of the way has its own words, spoken on arrival.
            d <= now && n.type in 4..6 -> null
            d <= now -> if (said.add(key)) { said += key + 1; said += key + 2; n.pre.ifEmpty { n.text } } else null
            d <= soon -> if (said.add(key + 1)) { said += key + 2; "In ${Fmt.spoken(d)}, ${coming(n)}" } else null
            d <= far && d > soon * 1.8 -> if (said.add(key + 2)) "In ${Fmt.spoken(d)}, ${coming(n)}" else null
            else -> null
        }
    }

    private fun coming(n: Step) = if (n.type in 4..6) "you will arrive." else n.alert.ifEmpty { n.text }.replaceFirstChar { it.lowercase() }

    /** The part of the route still ahead, starting where you are. */
    fun ahead(): List<LL> = listOf(place) + route.line.subList(min(segment + 1, route.line.size - 1), route.line.size)

    fun remainingStops() = route.stops.drop(stopsPassed)
}
