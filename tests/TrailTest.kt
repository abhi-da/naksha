import app.naksha.core.*
import app.naksha.net.*
import org.json.JSONObject

/** Made-up hills with a steep edge, a plateau and a cone, the same in every tile. */
fun hills(lat: Double, lon: Double): Double {
    val e = 1 / (1 + Math.exp(-(lon - 73.30 - .02 * Math.sin(lat * 60)) * 140))
    val rough = 60 * Math.sin(lat * 210) * Math.cos(lon * 190) + 35 * Math.sin(lat * 530 + lon * 410) + 14 * Math.sin(lon * 1300) * Math.sin(lat * 1100)
    val cone = 420 * Math.exp(-((lat - 19.064) * (lat - 19.064) + (lon - 73.246) * (lon - 73.246)) / (2 * .008 * .008))
    return maxOf(0.0, 40 + 560 * e + (.35 + e) * rough + cone)
}
fun hillTile(z: Int, x: Int, y: Int) = FloatArray(65536) { i -> hills(Geo2.lat(y + (i / 256 + .5) / 256, z), (x + (i % 256 + .5) / 256) / (1L shl z) * 360 - 180).toFloat() }

fun trails() {
    // heights
    val dem = Dem(::hillTile)
    val p = LL(19.0634, 73.2441)
    check("height between the points", Math.abs(dem.heights(listOf(p))[0] - hills(p.lat, p.lon)) < 3, true)
    check("terrarium colours", Relief.heights(IntArray(65536) { 0xFF000000.toInt() or (131 shl 16) or (232 shl 8) or 128 })[5], 1000.5f)
    val holes = Relief.heights(IntArray(65536) { i -> if (i in 5000..5010) 0xFF6E1000.toInt() else 0xFF000000.toInt() or (128 shl 16) or (200 shl 8) })
    check("holes in the data are filled", holes.min() to holes.max(), 200f to 200f)

    // contour lines
    val z = 13; val tx = Geo.tileX(73.246, z); val ty = Geo.tileY(19.064, z)
    val g = dem.grid(z, tx, ty)!!
    val a = Relief.lines(g, 20)
    var worst = 0.0
    for (l in a) for (i in l.x.indices) { val la = Geo2.lat(ty + (l.y[i] + .5) / 256, z); val lo = (tx + (l.x[i] + .5) / 256) / (1L shl z) * 360 - 180; worst = maxOf(worst, Math.abs(hills(la, lo) - l.height)) }
    check("contours are at their height, worst ${"%.1f".format(worst)} m", worst < 6, true)
    check("contours only end at the edge of a tile", a.all { l -> val n = l.x.size - 1; (l.x[0] == l.x[n] && l.y[0] == l.y[n]) || listOf(0, n).all { l.x[it] == 0f || l.y[it] == 0f || l.x[it] == 256f || l.y[it] == 256f } }, true)
    val b = Relief.lines(dem.grid(z, tx + 1, ty)!!, 20)
    fun ends(l: List<Relief.Line>, x: Float) = l.flatMap { c -> listOf(0, c.x.size - 1).filter { c.x[it] == x }.map { "${c.height} ${"%.2f".format(c.y[it])}" } }.sorted()
    check("contours meet the next tile", ends(a, 256f).isNotEmpty() && ends(a, 256f) == ends(b, 0f), true)
    val t = Relief.tile(a, 20)
    check("contour tile, ${a.size} lines, ${t.size / 1024} KB", t.size in 2000..200000, true)
    check("flat land has none", Relief.lines(Relief.Grid { _, _ -> 7f }, 10).size, 0)
    val t0 = System.nanoTime(); repeat(5) { Relief.lines(g, 10); Relief.paint(g, z, ty, false) }
    println("   one hill tile: ${(System.nanoTime() - t0) / 5_000_000} ms")

    // what the servers really sent on 25 December 2026, shortened
    val f = Trails.parse(JSONObject("""{"elements":[
      {"type":"relation","id":11855347,"bounds":{"minlat":19.0528543,"minlon":73.2260516,"maxlat":19.0989845,"maxlon":73.2530245},"tags":{"name":"Chanderi Fort","network":"rwn","route":"hiking","type":"route"}},
      {"type":"way","id":97379844,"bounds":{"minlat":18.7975612,"minlon":73.4037944,"maxlat":18.8367800,"maxlon":73.4159073},"tags":{"foot":"yes","highway":"track","name":"Rajmachi Trail"}},
      {"type":"way","id":316181688,"bounds":{"minlat":18.7923460,"minlon":73.4025723,"maxlat":18.7975612,"maxlon":73.4047278},"tags":{"highway":"track","name":"Rajmachi Trail"}},
      {"type":"way","id":130725160,"bounds":{"minlat":18.6396447,"minlon":73.7467629,"maxlat":18.6410302,"maxlon":73.7478499},"tags":{"bridge":"yes","highway":"path","name":"Ravet Bandhara","waterway":"dam"}},
      {"type":"way","id":630926498,"bounds":{"minlat":19.2021713,"minlon":73.2386588,"maxlat":19.2082097,"maxlon":73.2421655},"tags":{"highway":"path","name":"kaku path road"}},
      {"type":"way","id":508905734,"bounds":{"minlat":18.8391820,"minlon":73.3840260,"maxlat":18.8394620,"maxlon":73.3843000},"tags":{"highway":"steps","name":"Kondane Cave Route"}},
      {"type":"way","id":860288711,"bounds":{"minlat":19.2348854,"minlon":73.6698988,"maxlat":19.2381979,"maxlon":73.6738497},"tags":{"highway":"path","name":"dhakoba fort trail"}},
      {"type":"node","id":9197072319,"lat":18.7098725,"lon":73.4759959,"tags":{"historic":"fort","name":"लोहगड","name:en":"Lohagad Fort"}},
      {"type":"way","id":972317442,"center":{"lat":18.9922020,"lon":73.5126543},"tags":{"alt_name":"Peth Killa","historic":"fort","name":"Kothaligad","natural":"cliff"}},
      {"type":"node","id":810377785,"lat":18.7096619,"lon":73.4768924,"tags":{"ele":"1032","name":"Lohgad","natural":"peak"}},
      {"type":"node","id":1067904284,"lat":18.7407839,"lon":73.3597905,"tags":{"ele":"736","name":"Duke's Nose","natural":"peak"}}]}"""))
    check("trails found", f.trails.map { it.name + it.ids.size }, listOf("Chanderi Fort1", "Rajmachi Trail2", "dhakoba fort trail1"))
    check("forts and peaks", f.tops.map { "${it.name}, ${it.kind}, ${it.address}" }, listOf("Lohagad Fort, fort, 1032 m high", "Kothaligad, fort, ", "Duke's Nose, peak, 736 m high"))
    check("a list is kept as it was", Trails.Found.of(f.json()).let { x -> x.trails.map { it.ids } to x.tops }, f.trails.map { it.ids } to f.tops)

    // Chanderi: up from Panvel, on to the fort and back, then down to Badlapur. The stretch to the fort counts twice.
    fun geo(v: List<LL>) = v.joinToString(",") { """{"lat":${it.lat},"lon":${it.lon}}""" }
    val w1 = listOf(LL(19.0528543, 73.2260516), LL(19.0570197, 73.2318968), LL(19.0627086, 73.2370386), LL(19.0665340, 73.2415138))
    val w2 = listOf(LL(19.0665340, 73.2415138), LL(19.0649699, 73.2434732), LL(19.0637860, 73.2464129))
    val w3 = listOf(LL(19.0665340, 73.2415138), LL(19.0759, 73.2470), LL(19.0889, 73.2521), LL(19.0989845, 73.2528890))
    val whole = Trails.parseWhole(JSONObject("""{"elements":[{"type":"relation","id":11855347,"tags":{"name":"Chanderi Fort"},"members":[{"type":"way","ref":1,"role":"","geometry":[${geo(w1)}]},{"type":"way","ref":2,"role":"","geometry":[${geo(w2)}]},{"type":"way","ref":2,"role":"backward","geometry":[${geo(w2)}]},{"type":"way","ref":3,"role":"","geometry":[${geo(w3)}]}]}]}"""), listOf("R11855347"), "Chanderi Fort").trail
    check("one way, there and back again", listOf(whole.lines.size, whole.line.first() == w1[0], whole.line.last() == w3.last(), whole.line.count { it == w2[2] }), listOf(1, true, true, 1))
    fun len(l: List<LL>) = l.zipWithNext { x, y -> Geo.meters(x, y) }.sum()
    check("its length", Math.abs(whole.meters - len(w1) - 2 * len(w2) - len(w3)) < 1, true)
    check("the first part is turned if needed", Trail.join(listOf(w1.reversed(), w3)).let { it.size to it[0].first() }, 1 to w1[0])
    check("a real gap stays a gap", Trail.join(listOf(w1, listOf(LL(19.2, 73.3), LL(19.21, 73.31)))).size, 2)
    val est = Trails.parseWhole(JSONObject("""{"elements":[{"type":"relation","id":21100478,"tags":{"name":"Epic Sahyadri Trail"},"members":[{"type":"relation","ref":7},{"type":"relation","ref":8}]},{"type":"relation","id":8,"bounds":{"minlat":19,"minlon":73,"maxlat":19.1,"maxlon":73.1},"tags":{"name":"EST 08"}},{"type":"relation","id":7,"bounds":{"minlat":19,"minlon":73,"maxlat":19.1,"maxlon":73.1},"tags":{"name":"EST 07"}}]}"""), listOf("R21100478"), "Epic Sahyadri Trail")
    check("stages in order", est.stages.map { it.name }, listOf("EST 07", "EST 08"))

    // climb, time, grade
    check("climb without wiggles", Trail.climb(listOf(100.0, 103.0, 99.0, 104.0, 300.0, 296.0, 299.0, 250.0, 270.0)).toInt(), 221)
    check("downhill is no climb", Trail.climb(listOf(300.0, 200.0, 100.0)), 0.0)
    check("time and grade", listOf(Trail.seconds(8000.0, 600.0) / 3600, Trail.grade(8000.0, 600.0), Trail.grade(2800.0, 409.0), Trail.grade(3000.0, 100.0), Trail.grade(18000.0, 1200.0)), listOf(3.0, "Moderate", "Moderate", "Easy", "Very hard"))

    // where am I on a trail that goes there and back
    val half = len(w1) + len(w2)
    val mid = LL((w2[1].lat + w2[2].lat) / 2, (w2[1].lon + w2[2].lon) / 2)
    val out1 = Trail.spot(mid, whole.line, half - 400)!!; val back1 = Trail.spot(mid, whole.line, half + 100)!!
    check("the way there and the way back are kept apart", out1.done < half && back1.done > half, true)
    check("off the trail", Trail.spot(LL(19.0528543, 73.2160516), whole.line)!!.off.toInt() in 1000..1100, true)

    // GPX there and back
    val e = Trail.even(whole.line, 60)
    val tr = Trail("own", "Chanderi & \"back\" <1>", listOf(e.take(30), e.drop(30)), emptyMap(), List(60) { 100.0 + it }, List(60) { 1_798_174_000_000L + it * 60_000 })
    val r = Gpx.read(Gpx.write(tr))!!
    check("GPX survives", listOf(r.name, r.lines.map { it.size }, r.heights, r.times), listOf(tr.name, listOf(30, 30), tr.heights, tr.times))
    check("GPX of others", Gpx.read("""<gpx><rte><name><![CDATA[Fort & sea]]></name><rtept lon='73.1' lat='19.1'/><rtept lon='73.2' lat='19.2'><ele>5</ele></rtept></rte></gpx>""")!!.let { it.name to it.line }, "Fort & sea" to listOf(LL(19.1, 73.1), LL(19.2, 73.2)))
    check("no way in it", Gpx.read("<html>hello</html>"), null)
    val cut = Gpx.trim(tr, 300.0)
    check("ends are cut off", Geo.meters(cut.line.first(), tr.line.first()) > 300 && Geo.meters(cut.line.last(), tr.line.last()) > 300 && cut.times.size == cut.line.size, true)
    check("a loop from home is cut too", Gpx.trim(Trail("", "", listOf(Geo.circle(LL(19.1, 73.1), 800.0))), 200.0).line.let { l -> l.size > 5 && l.none { Geo.meters(it, Geo.circle(LL(19.1, 73.1), 800.0)[0]) < 150 } }, true)

    // recording
    val k = Track("t", whole)
    val steps = Trail.even(whole.line, (whole.meters / 4).toInt())
    var time = 1_798_174_000_000L
    val rnd = java.util.Random(4)
    fun shake(q: LL, m: Double) = LL(q.lat + rnd.nextGaussian() * m / 111000, q.lon + rnd.nextGaussian() * m / 105000)
    for ((i, q) in steps.withIndex()) { time += 3000; k.heard(shake(q, 2.5), 100.0, 8f, time); if (i == 300) k.heard(LL(19.3, 73.5), 0.0, 8f, time + 1); if (i == 500) repeat(200) { time += 3000; k.heard(shake(q, 2.5), 100.0, 8f, time) } }
    val wrong = Math.abs(k.meters / whole.meters - 1)
    check("recorded length is right, ${"%.1f".format(wrong * 100)} % off", wrong < .06, true)
    println("   walked ${steps.size * 3} s, counted ${k.moving / 1000}; ${k.meters.toInt()} of ${whole.meters.toInt()} m"); check("a rest is not walking", Math.abs(k.moving / 1000.0 - steps.size * 3) < 400, true)
    check("the end of the trail is reached", whole.meters - k.done < 40, true)
    check("never said to be lost", k.warned, false)
    repeat(30) { i -> time += 5000; k.heard(LL(19.0989845 + i * .00006, 73.2529 + i * .00004), 0.0, 8f, time) }
    check("told once when off the trail", listOf(k.lost(), k.lost()), listOf(true, false))
    k.paused = true; time += 60000; k.heard(LL(19.12, 73.26), 0.0, 8f, time); k.paused = false
    val before = k.meters; time += 60000; repeat(10) { i -> time += 5000; k.heard(LL(19.13 + i * .00006, 73.27), 0.0, 8f, time) }
    check("a pause leaves a gap", listOf(k.meters - before < 70, k.trail().lines.size), listOf(true, 2))
}
