package app.naksha.nav

import android.location.Location
import android.os.SystemClock
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.Services
import app.naksha.net.Ways

/** A trip under way. The screen and the notification both watch this one object. */
class Trip(route: Route, private val options: Services.Options, val practice: Boolean, private val learnt: ((List<Triple<Long, Double, Double>>) -> Unit)? = null, private val breakers: Boolean = true, private val speak: (String) -> Unit) {
    var guide = Guide(route); private set
    val mode = route.mode
    var speed = 0.0; private set
    var finding = false; private set
    var lost = false; private set                  // no position for a while
    var watch: (() -> Unit)? = null
    var ended = false; private set
    private var lastTry = 0L
    private var lastFix = SystemClock.elapsedRealtime()
    private var driven = 0.0
    private var told = false
    private var limits = IntArray(0)
    val limit get() = limits.getOrElse(guide.segment) { 0 }
    private var bumps: List<Int> = emptyList()
    private val warned = HashSet<Int>()
    private var log = Pace.Log(route)
    /** Metres to the next speed breaker, if it is close. */
    val bump: Double? get() { if (!breakers || !mode.driving) return null; return bumps.firstNotNullOfOrNull { i -> (guide.route.along[i] - guide.done).takeIf { it > 3 } }?.takeIf { it < maxOf(110.0, speed * 9) } }
    /** The last known place, for sharing. */
    val at get() = guide.place

    init { learn() }

    /** Speed limits come after the start, so that they never hold it up. */
    private fun learn() {
        limits = IntArray(0)
        bumps = guide.route.bumps
        warned.clear()
        log = Pace.Log(guide.route)
        val r = guide.route
        if (!mode.driving || r.meters > 150_000) return
        Bg.run({ Services.limits(r) }) { x -> if (!ended && guide.route === r) x.onSuccess { limits = it } }
        if (breakers && !r.offline) Bg.run({ Services.bumps(r) }) { x -> if (!ended && guide.route === r) x.onSuccess { bumps = it } }
    }

    /** Goes by another place first, then on to the end. */
    fun addStop(p: Place, done: (String?) -> Unit) {
        val stops = listOf(Place("", guide.place, "me"), p) + guide.remainingStops()
        Bg.run({ Ways.routes(stops, mode, options, 0, if (speed > 1.5) guide.heading else null).first() }) { r ->
            if (ended) return@run
            r.onSuccess { guide = Guide(it); driven = 0.0; learn(); watch?.invoke(); done(null) }
            r.onFailure { done(if (it is Services.NoRoute) it.message else "No connection. The trip goes on as before") }
        }
    }

    fun heard(l: Location) {
        if (practice) return
        val at = LL(l.latitude, l.longitude)
        val v = if (l.hasSpeed()) l.speed.toDouble() else 0.0
        take(Guide.Fix(at, v, if (l.hasBearing() && v > 1.5) l.bearing.toDouble() else null, l.accuracy.toDouble(), l.time))
    }

    private fun take(f: Guide.Fix) {
        if (ended) return
        speed = f.speed
        lastFix = SystemClock.elapsedRealtime()
        lost = false
        val said = guide.update(f)
        if (said != null) speak(said)
        // On two wheels a speed breaker is worth a word, but never over a turn.
        else if (mode == Mode.BIKE && speed > 5 && guide.toNext > 120) bump?.let { m -> val i = bumps.first { guide.route.along[it] - guide.done > 3 }; if (m < 90 && warned.add(i)) speak("Speed breaker.") }
        if (!practice && !guide.off && f.accuracy < 60) log.moved(guide.done, f.time).takeIf { it.isNotEmpty() }?.let { learnt?.invoke(it) }
        if (guide.off) reroute(f) else told = false
        watch?.invoke()
    }

    /** Called every second: moves a practice trip on, and notices when GPS has gone quiet. */
    fun tick() {
        if (ended) return
        if (practice) {
            val g = guide
            if (g.arrived) return
            val base = g.route.steps.getOrNull(g.step)?.let { if (it.seconds > 0) it.meters / it.seconds else 5.0 } ?: 5.0
            val v = minOf(base.coerceIn(1.2, 30.0), maxOf(4.0, g.toNext / 3)) * if (mode.driving) 2.0 else 5.0
            driven += v
            val i = g.route.along.indexOfFirst { it >= driven }.let { if (it < 0) g.route.line.size - 1 else it }.coerceAtLeast(1)
            val a = g.route.along[i - 1]
            val b = g.route.along[i]
            val at = Geo.between(g.route.line[i - 1], g.route.line[i], if (b > a) ((driven - a) / (b - a)).coerceIn(0.0, 1.0) else 1.0)
            take(Guide.Fix(at, v, null, 5.0, System.currentTimeMillis()))
        } else if (SystemClock.elapsedRealtime() - lastFix > 9000 && !lost) {
            lost = true
            watch?.invoke()
        }
    }

    private fun reroute(f: Guide.Fix) {
        val now = SystemClock.elapsedRealtime()
        if (finding || now - lastTry < 7000) return
        finding = true
        lastTry = now
        // Without a connection this repeats every few seconds. Saying it once is enough.
        if (!told) speak("You have left the route. Finding a new one.")
        told = true
        val stops = listOf(Place("", f.at, "me")) + guide.remainingStops()
        Bg.run({ Ways.routes(stops, mode, options, 0, f.bearing).first() }) { r ->
            finding = false
            if (ended) return@run
            r.onSuccess { guide = Guide(it); told = false; learn() }
            watch?.invoke()
        }
    }

    fun end() { ended = true; watch = null }
}
