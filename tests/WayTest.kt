import app.naksha.core.*
import app.naksha.net.*
import app.naksha.store.Streets
import org.json.JSONObject
import java.io.File
import java.util.Random

fun ways() {
    val T = "/home/claude/w/tiles"
    val streets = Streets { z, x, y -> File("$T/$z/$x/$y.pbf").takeIf { it.exists() }?.let { Http.gunzip(it.readBytes()) } }
    val l = Local(File("/home/claude/ext/gtfs/mt/tmp/segments"), File("app/src/main/assets/router"), streets::name)
    check("square", Local.square(LL(19.17, 72.88)), "E70_N15"); check("square south west", Local.square(LL(-1.0, -1.0)), "W5_S5"); check("box", Local.box("E70_N15"), Box(15.0, 70.0, 20.0, 75.0)); check("names are unique squares", Local.INDIA.keys.all { it == Local.square(Local.box(it).center) }, true)
    val a = Place("A", LL(52.0905, 5.1100)); val b = Place("B", LL(52.0705, 5.1450)); val v = Place("V", LL(52.0850, 5.1300)); val o = Services.Options()
    check("covers", l.covers(listOf(a, b)), true); check("covers not", l.covers(listOf(a, Place("", LL(48.0, 2.0)))), false)
    for (m in listOf(Mode.CAR, Mode.BIKE, Mode.WALK, Mode.CYCLE)) {
        val r = l.routes(listOf(a, b), m, o, 2, null)
        println("   $m: " + r.map { "${it.meters.toInt()} m ${(it.seconds / 60).toInt()} min via ${it.via} bumps ${it.bumps.size}" })
        if (m == Mode.CAR) r[0].steps.forEach { println("      ${it.text} ${it.meters.toInt()} m, ${it.seconds.toInt()} s") }
        for (x in r) {
            check("$m starts", Geo.meters(x.line.first(), a.at) < (if (m.driving) 150 else 60) && Geo.meters(x.line.last(), b.at) < 150, true)
            check("$m steps join", x.steps.zipWithNext().all { (p, q) -> p.end == q.begin }, true); check("$m step ends", x.steps.last().type to x.steps.last().begin, 4 to x.line.size - 1)
            check("$m seconds add up", Math.abs(x.steps.sumOf { it.seconds } - x.seconds) < 2, true); check("$m meters add up", Math.abs(x.steps.sumOf { it.meters } - x.meters) < 5, true); check("$m time rises", x.secs.toList().zipWithNext().all { (p, q) -> q >= p }, true)
            check("$m offline", x.offline, true)
            // Follow it from end to end as if driving.
            val g = Guide(x); val said = ArrayList<String>(); var d = 0.0; var t = 0L
            while (!g.arrived && t < 20000) { d += 6; t++; val i = x.along.indexOfFirst { it >= d }.let { if (it < 1) x.line.size - 1 else it }; val f = (d - x.along[i - 1]) / (x.along[i] - x.along[i - 1]).coerceAtLeast(.1); g.update(Guide.Fix(Geo.between(x.line[i - 1], x.line[i], f.coerceIn(0.0, 1.0)), 6.0, null, 5.0, t * 1000))?.let { said += it }; if (g.off) break }
            check("$m guided to the end", g.arrived, true); check("$m speaks", said.size >= x.steps.size / 2, true)
        }
    }
    check("two wheels have speed breakers", l.routes(listOf(a, b), Mode.BIKE, o, 0, null)[0].bumps.isNotEmpty(), true)
    val s = l.routes(listOf(a, v, b), Mode.CAR, o, 2, null); check("by way of", s.size to s[0].legEnds.size, 1 to 2); check("stop reached", Geo.meters(s[0].line[s[0].legEnds[0]], v.at) < 60, true)
    // Where the two-wheeler may not go: ask for both ends of a real motorway piece in the data
    val car = l.routes(listOf(Place("", LL(52.0600, 5.0700)), Place("", LL(52.1050, 5.0650))), Mode.CAR, o, 0, null)[0]; val moto = l.routes(listOf(Place("", LL(52.0600, 5.0700)), Place("", LL(52.1050, 5.0650))), Mode.BIKE, o, 0, null)[0]
    println("   motorway: car ${car.highway} ${car.meters.toInt()}, two-wheeler ${moto.highway} ${moto.meters.toInt()}"); check("two-wheeler keeps off the motorway", moto.highway, false)
    try { l.routes(listOf(a, Place("", LL(52.0905, 9.9))), Mode.CAR, o, 0, null); check("no data is an error", false, true) } catch (e: Services.NoRoute) { println("   beyond the data: ${e.message}"); good++ }
    // The server's answer and the phone's, with the same road memory
    val r = l.routes(listOf(a, b), Mode.CAR, o, 0, null)[0]; val pc = Pace.pieces(r)
    check("pieces cover the route", Math.abs(pc.sumOf { it.seconds } - r.secs.last()) < 1.0, true); check("pieces join", pc.zipWithNext().all { (p, q) -> p.to == q.from }, true)
    val mem = HashMap<Long, Pair<Double, Double>>(); var got = 0
    for (trip in 1..3) { val log = Pace.Log(r); var d = 0.0; var t = 1000L; while (d < r.meters) { val i = r.along.indexOfFirst { it >= d }.coerceAtLeast(1); val v0 = (r.along[i] - r.along[i - 1]) / (r.secs[i] - r.secs[i - 1]).coerceAtLeast(.05); d += v0.coerceIn(.5, 30.0) / 2; t += 1000; for ((k, e, s2) in log.moved(d.coerceAtMost(r.meters), t)) { got++; val m = mem[k] ?: (0.0 to 0.0); mem[k] = m.first + e to m.second + s2 } } }
    val g = Pace.guess(r, 9) { k, sl -> if (sl == 9) mem[k]?.let { Pace.Seen(it.first, it.second) } else null }
    println("   memory: ${pc.size} pieces, $got learnt, map says ${r.seconds.toInt()} s, own trips at half speed say ${g.seconds.toInt()} s, ${(g.known * 100).toInt()} % known"); check("learns half speed", g.seconds / r.seconds in 1.5..2.1 && g.known > .85, true)
    check("knows nothing at night", Pace.guess(r, 2) { _, sl -> if (sl == 9) Pace.Seen(1.0, 9.0) else null }.let { it.known to Math.round(it.seconds / r.secs.last() * 100) }, 0.0 to 100L)
    check("a jump is not learnt", Pace.Log(r).let { q -> q.moved(0.0, 1000); q.moved(3000.0, 2000).size }, 0)
    // Order against every permutation
    val rnd = Random(4); var bad2 = 0
    for (n in 3..7) for (end in listOf(true, false)) repeat(12) { val c = Array(n) { DoubleArray(n) { rnd.nextInt(100) + 1.0 } }
        fun len(p: List<Int>): Double = p.zipWithNext { x, y -> c[x][y] }.sum()
        fun perm(x: List<Int>): List<List<Int>> = if (x.isEmpty()) listOf(emptyList()) else x.flatMap { h -> perm(x - h).map { t -> listOf(h) + t } }
        val all = perm((1 until n).toList()).map { listOf(0) + it }.filter { !end || it.last() == n - 1 }.minOf(::len); val o2 = Order.best(c, end); if (len(o2) != all || o2.toSet().size != n || o2[0] != 0 || end && o2.last() != n - 1) bad2++ }
    check("best order", bad2, 0)
    // Rain
    val sp = listOf(Rain.Spot("the start", a.at, 0.0), Rain.Spot("Dadar", v.at, 1800.0), Rain.Spot("the end", b.at, 3600.0)); fun h(vararg c: Int) = Rain.Hours(c, DoubleArray(c.size) { if (c[it] >= 50) 1.0 else 0.0 })
    val clock = { m: Int -> Hours.clock(9 * 60 + 40 + m) }
    check("dry", Rain.advise(sp, List(3) { h(0, 0, 0, 0) }, 2400.0, clock), null)
    val ad = Rain.advise(sp, listOf(h(0, 0, 0, 0, 0), h(0, 80, 0, 0, 0), h(0, 0, 0, 0, 0)), 2400.0, clock); println("   ${ad?.text}"); check("rain on the way", ad?.later, 60)
    check("always wet", Rain.advise(sp, List(3) { h(90, 90, 90, 90, 90, 90) }, 0.0, clock)?.later, 0); check("a trace is no rain", Rain.advise(sp, List(3) { Rain.Hours(intArrayOf(90, 90), doubleArrayOf(.1, .1)) }, 0.0, clock), null)
    check("rain reply", Services.parseRain("""[{"hourly":{"precipitation_probability":[10,null],"precipitation":[0.0,1.5]}},{"hourly":{"precipitation_probability":[60],"precipitation":[2]}}]""").map { it.wet(0) }, listOf(false, true))
    // Server replies
    val rj = Services.parseRoutes(JSONObject(File("/home/claude/w/valhalla-auto.json").readText()), Mode.CAR, listOf(a, b))[0]
    check("seconds of a server route", Math.abs(rj.secs.last() - rj.seconds) < 3, true)
    val p1 = rj.line[rj.line.size / 2]; check("speed breaker on the line", Services.parseBumps(JSONObject("""{"elements":[{"lat":${p1.lat},"lon":${p1.lon}},{"lat":${p1.lat + .01},"lon":${p1.lon}}]}"""), rj).map { Geo.meters(rj.line[it], p1) < 1 }, listOf(true))
    check("matrix", Services.parseMatrix(JSONObject("""{"sources_to_targets":[[{"time":0},{"time":5}],[{"time":null},{"time":0}]]}"""), 2).map { it.toList() }, listOf(listOf(0.0, 5.0), listOf(1e7, 0.0)))
    check("limits", Services.parseLimits(JSONObject("""{"edges":[{"speed_limit":50,"begin_shape_index":0,"end_shape_index":2},{"speed_limit":"unlimited","begin_shape_index":2,"end_shape_index":3}]}"""), 4).toList(), listOf(50, 50, 0, 0))
}
