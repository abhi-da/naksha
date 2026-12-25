import app.naksha.core.*
import java.io.File
import java.util.Calendar
import java.util.zip.ZipFile

private const val A = "/home/claude/naksha/app/src/main/assets/transit/"
private fun csv(f: File): List<Map<String, String>> { val l = f.readLines(); val h = split(l[0].removePrefix("\uFEFF")); return l.drop(1).filter { it.isNotEmpty() }.map { h.zip(split(it)).toMap() } }
private fun split(s: String): List<String> { val o = ArrayList<String>(); val b = StringBuilder(); var q = false; for (c in s) when { c == '"' -> q = !q; c == ',' && !q -> { o += b.toString(); b.clear() }; else -> b.append(c) }; o += b.toString(); return o }

private fun nm(r: Map<String, String>) = if (r["stop_id"] == "CSMT") "CSMT" else r["stop_name"]!!.substringBefore(" (")

fun trains() {
    for (c in City.list(File(A + "index.json").readText())) {
        val t0 = System.nanoTime(); val t = Trains(File(A + c.file).inputStream()); val ms = (System.nanoTime() - t0) / 1000000
        check("${c.name} city", t.city, c.name); check("${c.name} every station on a line", t.stations.filter { t.linesAt(it).isEmpty() }.map { it.name }, emptyList<String>())
        check("${c.name} stations in box", t.stations.all { c.near(it.at, 200.0) }, true)
        // Track must run from one station to the other, and not wander.
        val off = t.links.count { k -> Geo.meters(k.points.first(), t.stations[k.a].at) > 5 || Geo.meters(k.points.last(), t.stations[k.b].at) > 5 }; check("${c.name} track ends", off, 0)
        val odd = t.links.filter { k -> k.points.zipWithNext { x, y -> Geo.meters(x, y) }.sum() > Geo.meters(t.stations[k.a].at, t.stations[k.b].at) * 1.8 + 300 }
        if (odd.isNotEmpty()) println("   ${c.name}: long way round ${odd.map { t.stations[it.a].name + "–" + t.stations[it.b].name }}")
        val one = t.branches(t.lines.maxByOrNull { l -> t.trains.count { it.line == l.id } }!!)[0]; val a = one.first(); val b = one.maxByOrNull { Geo.meters(it.at, a.at) }!!
        val t1 = System.nanoTime(); val j = t.plan(a.at, b.at, 0, 600); val pm = (System.nanoTime() - t1) / 1000000; check("${c.name} plan", j.isNotEmpty(), true)
        println("   ${c.name}: read $ms ms, plan $pm ms, ${a.name} to ${b.name}: " + (j.firstOrNull()?.let { x -> "${x.minutes} min, " + x.rides.joinToString(" > ") { "${t.lines[it.train!!.line].name} ${it.from}–${it.to}" } + ", ₹" + t.cost(x).let { k -> "${k.metro}/${k.second} known ${k.known}" } } ?: "none"))
    }
    val t = Trains(File(A + "mumbai.bin").inputStream())
    // Every stop time of the locals against the source, apart from the trains whose times had to be mended.
    val g = File("/home/claude/ext/gtfs/ms/gtfs"); val mended = "98901 98903 98905 98907 98909 98911 98913 98915 98917 91039 98902 98904 98906 98908 98910 98912 98914 98916 98918".split(" ").toSet()
    fun min(s: String) = s.split(":").let { it[0].toInt() * 60 + it[1].toInt() }
    val name = csv(File(g, "stops.txt")).associate { it["stop_id"]!! to nm(it) }; val trip = csv(File(g, "trips.txt")).associateBy { it["trip_id"]!! }
    val src = csv(File(g, "stop_times.txt")).groupBy { it["trip_id"]!! }.filter { trip[it.key]!!["trip_short_name"] !in mended }.map { e -> trip[e.key]!!["trip_short_name"] + e.value.joinToString { name[it["stop_id"]]!! + min(it["departure_time"]!!) } }.sorted()
    val got = t.trains.filter { !t.lines[it.line].metro && it.number !in mended }.map { x -> x.number + x.stops.indices.joinToString { t.stations[x.stops[it]].name + x.leave(it) } }.sorted()
    check("all ${src.size} locals as in the source", got.toSet() == src.toSet(), true)
    val fares = csv(File(g, "fare_leg_rules.txt")).filter { it["fare_product_id"]!!.startsWith("sj_second") }; val code = csv(File(g, "stops.txt")).associate { "area_" + it["stop_id"] to nm(it) }
    fun st(s: String, metro: Boolean = false) = t.stations.first { it.name == s && it.metro == metro }
    val by = t.stations.filter { !it.metro }.groupBy { it.name }
    check("fares", fares.filter { by[code[it["from_area_id"]]!!]!!.size == 1 && by[code[it["to_area_id"]]!!]!!.size == 1 }.count { t.fare(st(code[it["from_area_id"]]!!), st(code[it["to_area_id"]]!!)) != it["fare_product_id"]!!.substringAfterLast('_').toInt() }, 0)
    val gor = st("Goregaon"); val d = t.departures(gor, 0, 540); check("in order", d.zipWithNext().all { (a, b) -> a.minute <= b.minute }, true)
    println("   ways at Goregaon: " + t.ways(d).map { "${it.key} ${it.value.size}" }); println("   metro at Andheri: " + t.ways(t.departures(t.station("Andheri metro", st("Andheri").at)!!, 0, 540)).map { "${it.key} ${it.value.size}" })
    for (l in t.lines) println("   ${l.name}: " + t.branches(l).joinToString(" | ") { it.first().name + "–" + it.last().name + " " + it.size } + ", " + t.hours(l, 0)?.let { Hours.clock(it.first % 1440) + "–" + Hours.clock(it.second % 1440) }); check("branches hold every station", t.lines.all { l -> t.stops(l).map { it.id }.toSet() == t.stations.filter { l in t.linesAt(it) }.map { it.id }.toSet() }, true)
    fun show(n: String, j: List<Trains.Journey>) { println("   $n"); for (x in j) println("      ${Hours.clock(x.leave % 1440)} to ${Hours.clock(x.arrive % 1440)}, ${x.minutes} min, ₹${t.cost(x).least}: " + x.legs.joinToString(" > ") { l -> if (l.train == null) "${if (l.meters <= 1300) "walk" else "auto"} ${l.end - l.begin}" else "${t.lines[l.train!!.line].name.substringBefore(" (")} ${l.from} ${Hours.clock(l.begin % 1440)} to ${l.to} ${Hours.clock(l.end % 1440)}" }) }
    val film = LL(19.1745, 72.8790); val csmt = LL(18.9398, 72.8354)
    for ((n, a, b) in listOf(Triple("Film City to CSMT", film, csmt), Triple("Film City to Ghatkopar", film, LL(19.0860, 72.9090)), Triple("Film City to BKC", film, LL(19.0625, 72.8600)), Triple("Churchgate to Dombivli", st("Churchgate").at, st("Dombivli").at), Triple("Versova to Uran", LL(19.1310, 72.8140), st("Uran").at))) {
        val j = t.plan(a, b, 0, 545); show(n, j); check("$n found", j.isNotEmpty(), true)
        for (x in j) { check("$n legs join", x.legs.zipWithNext().all { (p, q) -> q.begin >= p.end }, true); check("$n not before now", x.leave >= 545, true)
            for (l in x.rides) { val tr = l.train!!; val p = tr.stops.indexOf(l.a); val q = tr.stops.indexOf(l.b); check("$n real train", p in 0 until q && tr.leave(p) == l.begin && tr.arrive(q) == l.end && tr.runs(0), true) } }
        val by2 = t.planBy(a, b, 0, 600); show("$n by 10", by2.take(2)); check("$n in time", by2.isNotEmpty() && by2.all { it.arrive <= 600 }, true)
        // Nothing that leaves later may still make it, unless it needs a longer and dearer auto ride.
        val best = by2.maxOf { it.leave }; check("$n latest", (best + 3..best + 25).none { m -> t.plan(a, b, 0, m).any { it.arrive <= 600 && t.cost(it).auto <= t.cost(by2.first()).auto } }, true)
    }
    // The same promise for many random trips
    val rnd = java.util.Random(7); var miss = 0; var n0 = 0
    repeat(60) { val a = t.stations[rnd.nextInt(t.stations.size)].at.let { LL(it.lat + rnd.nextGaussian() * .008, it.lon + rnd.nextGaussian() * .008) }; val b = t.stations[rnd.nextInt(t.stations.size)].at.let { LL(it.lat + rnd.nextGaussian() * .008, it.lon + rnd.nextGaussian() * .008) }
        if (t.covers(a, b)) { val x = t.planBy(a, b, rnd.nextInt(7).coerceAtMost(0), 1080); if (x.isNotEmpty()) { n0++; val m = x.maxOf { it.leave }; val c0 = t.cost(x.first()).auto; if ((m + 6..m + 30 step 6).any { q -> t.plan(a, b, 0, q).any { it.arrive <= 1080 && t.cost(it).auto <= c0 && it.rides.size <= x.first().rides.size } }) { miss++; println("   missed: $a to $b") } } } }
    println("   $n0 random trips to a deadline"); check("no later way missed", miss, 0)
    val last = t.lastOfNight(st("Churchgate").at, st("Borivali").at, 0, 1200)!!; show("last to Borivali", listOf(last)); check("last is late", last.leave in 1440..1520, true); check("after it none", t.planBy(st("Churchgate").at, st("Borivali").at, 0, 1650, last.leave + 1).isEmpty(), true)
    check("after midnight", t.plan(st("Churchgate").at, st("Borivali").at, 0, 1430).any { it.arrive > 1440 }, true); check("yesterday's last trains", t.departures(st("Churchgate"), 1, 20).isNotEmpty(), true)
    check("outside", t.covers(LL(28.6, 77.2), LL(28.7, 77.1)), false); check("station found", t.station("Goregaon", gor.at)?.name, "Goregaon"); check("not a station", t.station("Shop", film), null)

    val t2 = System.nanoTime(); val n = India(File(A + "india.bin").inputStream()); println("   India read in ${(System.nanoTime() - t2) / 1000000} ms, ${n.trains.size} trains")
    val day = Calendar.getInstance().apply { set(2026, 11, 25, 9, 10) }
    val raj = n.find("12951").first(); check("Rajdhani", raj.stops.map { n.stations[it].code }, listOf("MMCT", "BVI", "ST", "BRC", "RTM", "NAD", "KOTA", "NDLS")); check("its times", listOf(raj.leave[0], raj.arrive[7]), listOf(1020, 1440 + 512))
    val vb = n.find("22229"); val all = n.trains.filter { it.number == "22229" }; check("monsoon and winter times", all.count { it.season(1225) } to all.count { it.season(701) }, 1 to 1); check("found once", vb.size, 1)
    val go = n.between(film, LL(28.6430, 77.2190), day); println("   to Delhi: " + go.take(5).map { "${it.train.number} ${it.train.name} ${n.stations[it.train.stops[it.a]].name} ${Hours.clock(it.leave)} day ${it.day}, ${it.minutes / 60} h" }); check("Delhi", go.any { it.train.number == "12951" }, true)
    val pune = n.between(csmt, LL(18.5286, 73.8743), day); check("Pune", pune.any { it.train.number == "12127" || it.train.number == "11009" }, true); check("sorted", pune.zipWithNext().all { (a, b) -> a.day * 1440 + a.leave <= b.day * 1440 + b.leave }, true)
    val cs = n.station("Chhatrapati Shivaji Maharaj Terminus", csmt); check("CSMT", cs?.code, "CSMT"); val bo = n.board(cs!!, day); println("   from CSMT next 24 h: ${bo.size}, first ${bo.take(4).map { it.train.number + " " + Hours.clock(it.minute) }}"); check("board", bo.size > 30, true); check("no train twice in a day", bo.groupBy { it.train.number }.all { it.value.size <= 2 }, true)
}
