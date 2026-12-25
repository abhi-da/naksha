import app.naksha.core.*
import java.io.File
import java.util.Calendar
import kotlin.math.abs

var bad = 0
var good = 0
fun check(name: String, got: Any?, want: Any?) { if (got == want) good++ else { bad++; println("FAIL $name: got $got, want $want") } }
fun near(name: String, a: LL?, lat: Double, lon: Double, tol: Double = 1e-5) { if (a != null && abs(a.lat - lat) < tol && abs(a.lon - lon) < tol) good++ else { bad++; println("FAIL $name: got $a, want $lat,$lon") } }

fun hours() {
    fun st(s: String, d: Int, h: Int, m: Int = 0) = Hours.parse(s)!!.at(d, h * 60 + m)
    check("24/7", st("24/7", 3, 3).open, true)
    check("weekday open", st("Mo-Fr 09:00-18:00; Sa 10:00-14:00", 0, 10).open, true)
    check("closes", st("Mo-Fr 09:00-18:00", 0, 10).change, 1080)
    check("sat closed", st("Mo-Fr 09:00-18:00; Sa 10:00-14:00", 5, 15).open, false)
    check("sat next is monday", st("Mo-Fr 09:00-18:00; Sa 10:00-14:00", 5, 15).inDays, 2)
    check("past midnight", st("Mo-Su 18:00-02:00", 2, 1).open, true)
    check("past midnight closes", st("Mo-Su 18:00-02:00", 2, 1).change, 120)
    check("split day", st("Mo-Su 11:00-15:00,19:00-23:30", 2, 16).change, 1140)
    check("off", st("Mo-Su 10:00-20:00; We off", 2, 12).open, false)
    check("holiday rule ignored", st("Mo-Sa 10:00-20:00; PH off", 0, 12).open, true)
    check("wrap days", st("Sa-Mo 10:00-20:00", 6, 12).open, true)
    check("no days", st("10:00-20:00", 6, 12).open, true)
    check("until midnight", st("Mo-Su 10:00-24:00", 6, 23).change, 0)
    check("midnight to midnight", st("Mo-Su 00:00-24:00", 6, 23).open, true)
    check("unknown", Hours.parse("Apr-Oct: Mo-Fr 08:00-18:00"), null)
    check("sunset", Hours.parse("sunrise-sunset"), null)
    check("comment", Hours.parse("\"by appointment\""), null)
    check("closed text", Hours.parse("Mo-Fr 09:30-17:00")!!.day(6), "Closed")
    check("day text", Hours.parse("Mo-Fr 09:30-17:00")!!.day(0), "9:30 am – 5 pm")
    val c = Calendar.getInstance().apply { set(2026, 11, 25, 17, 30) }     // a Friday
    check("line soon", Hours.parse("Mo-Fr 09:00-18:00")!!.line(c), true to "Closes soon, at 6 pm")
    c.set(2026, 11, 25, 19, 30)
    check("line monday", Hours.parse("Mo-Fr 09:00-18:00")!!.line(c), false to "Closed, opens Monday 9 am")
    check("line tomorrow", Hours.parse("Mo-Su 09:00-18:00")!!.line(c), false to "Closed, opens tomorrow 9 am")
}

fun links() {
    fun r(s: String, n: LL? = null) = Links.read(s, n)
    near("plain", r("19.1545, 72.8512")?.at, 19.1545, 72.8512)
    near("dms", r("19°09'18.0\"N 72°50'58.2\"E")?.at, 19.155, 72.8495)
    near("hemisphere", r("33.8568° S, 151.2153° E")?.at, -33.8568, 151.2153)
    near("geo", r("geo:19.1545,72.8512?z=15")?.at, 19.1545, 72.8512)
    val g = r("geo:0,0?q=19.1545,72.8512(Film%20City)")
    near("geo label", g?.at, 19.1545, 72.8512); check("geo label text", g?.label, "Film City")
    check("geo query", r("geo:0,0?q=Film City%20Goregaon")?.query, "Film City Goregaon")
    near("google q", r("https://maps.google.com/?q=19.1545,72.8512")?.at, 19.1545, 72.8512)
    near("google pin beats view", r("https://www.google.com/maps/place/Some+Place/@19.1000,72.8000,17z/data=!3m1!4b1!4m5!3m4!1s0x0:0x0!8m2!3d19.1545!4d72.8512")?.at, 19.1545, 72.8512)
    check("google name", r("https://www.google.com/maps/place/Some+Place/@19.1000,72.8000,17z")?.label, "Some Place")
    near("google view", r("https://www.google.com/maps/@19.1000,72.8000,17z")?.at, 19.1, 72.8)
    near("google search pin", r("https://www.google.com/maps/search/19.1545,+72.8512?entry=tts")?.at, 19.1545, 72.8512)
    check("google text", r("https://www.google.com/maps/search/?api=1&query=Gateway+of+India")?.query, "Gateway of India")
    check("short link", r("Look: https://maps.app.goo.gl/AbC123")?.resolve, "https://maps.app.goo.gl/AbC123")
    near("osm", r("https://www.openstreetmap.org/?mlat=19.1545&mlon=72.8512#map=17/19.15/72.85")?.at, 19.1545, 72.8512)
    near("osm view", r("https://www.openstreetmap.org/#map=17/19.1545/72.8512")?.at, 19.1545, 72.8512)
    check("not a place", r("coffee near me"), null)
    check("pin code", r("400065"), null)
    check("two numbers", r("12 34"), null)
    // Published Open Location Code examples
    near("plus full", r("7FG49QCJ+2V")?.at, 20.3700625, 2.7821875, 1e-6)
    near("plus full 2", r("8FVC9G8F+6X")?.at, 47.3655625, 8.5249375, 1e-6)
    near("plus short", r("9G8F+6X", LL(47.4, 8.6))?.at, 47.3655625, 8.5249375, 1e-6)
    near("plus short with town", r("9G8F+6X Zurich", LL(47.4, 8.6))?.at, 47.3655625, 8.5249375, 1e-6)
    check("plus encode", Links.plusCode(LL(47.3655625, 8.5249375)), "8FVC9G8F+6X")
    val m = LL(19.1545, 72.8512); near("plus round trip", r(Links.plusCode(m))?.at, m.lat, m.lon, 7e-5)
}

fun enc(p: List<LL>): String { val b = StringBuilder(); var a = 0L; var o = 0L
    fun w(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 32) { b.append(((32 or (x and 31).toInt()) + 63).toChar()); x = x shr 5 }; b.append((x + 63).toInt().toChar()) }
    for (q in p) { val y = Math.round(q.lat * 1e6); val x = Math.round(q.lon * 1e6); w(y - a); w(x - o); a = y; o = x }; return b.toString() }

fun guide() {
    // 1 km north, right turn, 1 km east, left turn, 500 m north. About 9 m between points.
    val o = LL(19.15, 72.85); val k = 1 / 110574.0; val e = 1 / (111320 * Math.cos(Math.toRadians(19.15)))
    val line = (0..100).map { LL(o.lat + it * 10 * k, o.lon) } + (1..100).map { LL(o.lat + 1000 * k, o.lon + it * 10 * e) } + (1..50).map { LL(o.lat + (1000 + it * 10) * k, o.lon + 1000 * e) }
    check("polyline", Geo.decode(enc(line)).size, line.size); near("polyline end", Geo.decode(enc(line)).last(), line.last().lat, line.last().lon, 2e-6)
    fun s(t: Int, x: String, m: Double, b: Int, f: Int) = Step(t, x, x, x, "", "", m, m / 10, b, f, 0, false)
    val r = Route(Mode.CAR, 2500.0, 250.0, line, listOf(s(1, "Drive north.", 1000.0, 0, 100), s(10, "Turn right.", 1000.0, 100, 200), s(15, "Turn left.", 500.0, 200, 250), s(4, "You have arrived.", 0.0, 250, 250)), false, false, false, listOf(Place("Shop", line.last())), emptyList(), listOf(250))
    val g = Guide(r); val said = ArrayList<Pair<Int, String>>()
    for (i in 0..250) g.update(Guide.Fix(LL(line[i].lat + 3 * k, line[i].lon + 4 * e), 10.0, null, 8.0, i * 1000L))?.let { said += i to it }
    check("start is spoken", said.first().second.startsWith("Drive north. Then, in"), true)
    check("turn announced twice", said.count { it.second.contains("urn right") && it.first > 0 }, 2)
    check("last call close to the turn", said.last { it.second.contains("urn right") }.first in 94..99, true)
    check("left turn announced", said.count { it.second.contains("urn left") } >= 2, true)
    check("arrives", g.arrived, true); check("arrival text", said.last().second, "You have arrived at Shop.")
    val h = Guide(r); for (i in 0..50) h.update(Guide.Fix(line[i], 10.0, null, 8.0, 0))
    check("half of step one", h.toNext in 495.0..505.0, true); check("time left", h.secondsLeft in 195.0..205.0, true); check("not off", h.off, false)
    for (i in 1..4) h.update(Guide.Fix(LL(line[50].lat, line[50].lon - i * 40 * e), 10.0, 270.0, 8.0, 0))
    check("off route", h.off, true)
    // A stray fix does not reroute
    val j = Guide(r); for (i in 0..50) j.update(Guide.Fix(line[i], 10.0, null, 8.0, 0)); j.update(Guide.Fix(LL(line[50].lat, line[50].lon - 200 * e), 10.0, null, 8.0, 0)); j.update(Guide.Fix(line[51], 10.0, null, 8.0, 0))
    check("one stray fix", j.off, false)
}

fun tiles() {
    val f = File("/home/claude/w/tiles/14/8425/5405.pbf").takeIf { it.exists() } ?: return
    val n = Mvt.names(f.readBytes(), 14, 8425, 5405)
    val d = n.firstOrNull { it.name == "Domtoren" }
    near("tower position", d?.at, 52.09071, 5.12138, 3e-4)
    println("   names in one tile: ${n.size}, for example " + n.take(4).joinToString { it.name + "/" + it.kind })
}

fun main() {
    hours(); links(); guide(); tiles(); trains(); ways(); osm(); live(); trails(); warns(); around { n, ok -> check(n, ok, true) }; door { n, ok -> check(n, ok, true) }; village()
    check("m", Fmt.distance(847.0), "850 m"); check("km", Fmt.distance(1234.0), "1.2 km"); check("km2", Fmt.distance(12345.0), "12 km"); check("km3", Fmt.distance(1234567.0), "1,235 km"); check("1km", Fmt.distance(1000.0), "1 km")
    check("spoken", Fmt.spoken(812.0), "800 metres"); check("spoken km", Fmt.spoken(1980.0), "2 kilometres"); check("min", Fmt.duration(5000.0), "1 hr 23"); check("min2", Fmt.duration(100.0), "2 min")
    check("tile", Geo.tileX(5.1195, 14) to Geo.tileY(52.0905, 14), 8424 to 5405)
    println("$good passed, $bad failed"); if (bad > 0) System.exit(1)
}
