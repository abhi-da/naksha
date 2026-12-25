import app.naksha.core.*
import app.naksha.net.*
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.zip.GZIPInputStream

fun live() {
    val A = "/home/claude/naksha/app/src/main/assets/transit/"
    val n = India(File(A + "india.bin").inputStream()); val now = Calendar.getInstance().apply { set(2026, 11, 25, 20, 30, 0); set(Calendar.MILLISECOND, 0) }; val t = now.timeInMillis
    val r = Run.of(n, n.find("12951").first(), now)!!; check("today's run", r.minute(t).toInt(), 1230)
    val c = r.clock(t); check("by the clock", r.words(c, t), "Between Surat and Vadodara"); check("next", r.stops[r.next(c, t)].name, "Vadodara")
    check("in the morning it is yesterday's", Run.of(n, n.find("12951").first(), (now.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 7) })!!.let { it.words(it.clock(t - 13 * 3600_000L - 1800_000), t - 13 * 3600_000L - 1800_000) }, "Between Kota and New Delhi")
    check("before it starts", r.words(r.clock(t - 5 * 3600_000), t - 5 * 3600_000), "Has not started yet"); check("after it ends", r.over(r.clock(t + 20 * 3600_000)), true)
    // On board: put the phone on the line at the place the timetable gives, but 25 minutes later
    val su = r.stops.first { it.name == "Surat" }; val va = r.stops.first { it.name == "Vadodara" }
    val p = Geo.between(su.at!!, va.at!!, .5); val plan = (su.leave + va.arrive) / 2
    val s = r.phone(p, r.time(plan + 25))!!; check("on board", listOf(r.words(s, t), s.late), listOf("Between Surat and Vadodara", 25)); check("expected at Vadodara", r.expected(r.stops.indexOf(va), s), va.arrive + 25)
    check("in a station early", r.phone(va.at!!, r.time(va.arrive - 10))!!.let { it.late to r.words(it, t) }, -10 to "At Vadodara"); check("waiting there on time", r.phone(va.at!!, r.time(va.arrive + 5))!!.late, 0); check("held there", r.phone(va.at!!, r.time(va.leave + 7))!!.late, 7)
    check("not on this train", r.phone(LL(12.97, 77.59), t), null); check("words", listOf(Run.lateness(0), Run.lateness(75), Run.lateness(-5)), listOf("On time", "1 hr 15 late", "5 min early"))
    // Every local of the day from stop to stop, with the phone moving along: never far wrong
    val m = Trains(File(A + "mumbai.bin").inputStream()); var bad3 = 0; var seen = 0
    for (x in m.trains.filter { it.runs(4) && !m.lines[it.line].metro }.filterIndexed { i, _ -> i % 40 == 0 }) { val q = Run.of(m, x, 0, now); var last: Run.Spot? = null; for (i in 0 until q.stops.size - 1) { val a = q.stops[i]; val b = q.stops[i + 1]; if (b.arrive - a.leave < 1) continue; val f = q.phone(Geo.between(a.at!!, b.at!!, .5), q.time((a.leave + b.arrive) / 2 + 4), last = last); seen++; if (f == null || Math.abs(f.late - 4) > 2) bad3++; last = f } }
    println("   locals followed: $seen places, $bad3 wrong by more than 2 min"); check("locals followed", bad3 < seen / 50, true)
    // The live service
    val d = JSONObject("""{"trainNumber":"12951","status":"running","delayMinutes":12,"lastUpdatedAt":"2026-12-25T20:29:00+05:30","currentLocation":{"stationCode":"BH","stationName":"Bharuch","status":"departed","distanceFromOriginKm":320.0,"speedKmh":110},"route":[{"stationCode":"MMCT","status":"departed","distance":0,"actualDeparture":"2026-12-25T17:02:00+05:30","platform":"3"},{"stationCode":"BVI","distance":30},{"stationCode":"ST","status":"departed","distance":263,"actualDeparture":"2026-12-25T19:58:00+05:30","platform":"1"},{"stationCode":"BRC","distance":392,"status":"upcoming"},{"stationCode":"NDLS","distance":1384}]}""")
    val v = Rail.parse(d, r); check("live place", v.spot?.let { listOf(it.before, Math.round(it.part * 100).toInt(), it.late, r.words(it, t)) }, listOf(2, 44, 12, "Between Surat and Vadodara")); check("live words", v.words, "Left Bharuch"); check("real departures", v.actual, mapOf("MMCT" to (1022 to "3"), "ST" to (1198 to "1")))
    check("at a station", Rail.parse(JSONObject("""{"delayMinutes":4,"currentLocation":{"stationCode":"BRC","status":"at-station","isHalt":true}}"""), r).spot!!.let { r.stops[it.before].name to it.part }, "Vadodara" to 0.0)
    check("station board", Rail.parseStation(JSONObject("""{"trains":[{"train":{"number":"12920","name":"Malwa","destination":"DADN"},"stop":{"arrival":"23:35","departure":"23:50","platform":"4"},"live":{"type":"upcoming","delayMinutes":20}},{"train":{"number":"1","name":"x","destination":"y"},"stop":{"departure":"10:00"},"live":{"type":"departed"}}]}""")).map { listOf(it.number, it.expected, it.platform) }, listOf(listOf("12920", 10, "4")))
    // What reclaim.city really sent on 25 December 2026, shortened
    val real = Buses.parseBoard(JSONObject("""{"system":"mumbai","stop":{"name":"Goregaon Station (E)"},"time":{"from":"10:31","to":"11:01"},"live":{"feed_age_s":12,"buses":[{"at":"10:36","route":"347 AS","towards":"Goregaon Station (E)","delay_min":-4,"bus":"7498","ac":true,"trip":"timetabled","in_min":4},{"at":"10:31","route":"15-E","towards":"K","delay_min":3,"bus":"1","in_min":-1}]},"timetable":{"routes":[{"route":"349","towards":"Marol Depot","departures":1,"first":"10:30","last":"10:30","every_min":null}],"departures":[{"at":"10:30","route":"349","towards":"Marol Depot"},{"at":"10:36","route":"347 AS","towards":"Gokuldham"}],"more":13}}"""))
    check("a bus that ends here is not a departure", real.calls.map { "${it.route} ${it.towards} ${it.ends} ${it.inMinutes}" }, listOf("349 Marol Depot false -1", "347 AS Goregaon Station (E) true 4", "347 AS Gokuldham false 5"))
    check("no gap given", real.lines[0].every, 0)
    val far = listOf(19.164314 to 72.850944, 19.165299 to 72.850392, 19.166276 to 72.852939, 19.166422 to 72.855962, 19.16926 to 72.858632, 19.174619 to 72.86072, 19.175452 to 72.864912, 19.175706 to 72.867137, 19.175608 to 72.869733, 19.175781 to 72.873003, 19.172548 to 72.874517, 19.173507 to 72.877492, 19.173246 to 72.879536, 19.172397 to 72.880829, 19.169985 to 72.881401, 19.167754 to 72.881497)
    fun way(total: Int) = Buses.parseRoute(JSONObject("""{"system":"mumbai","route":"327","directions":[{"towards":"S","trips_a_day":162,"first":"05:37","last":"23:42","stops":[${far.mapIndexed { i, (a, o) -> """{"id":"$i","name":"$i","lat":$a,"lon":$o,"min_from_start":${total * i / 15}}""" }.joinToString(",")}]}]}"""))[0]
    val w5 = way(5)
    check("5 km in 5 minutes is not believed", w5.rough && w5.stops.last().minute in 18..28, true)
    check("a timetable that can be true is kept", way(20).let { it.rough to it.stops.last().minute }, false to 20)
    val kurla = Buses.parsePlan(JSONObject("""{"options":[{"leave":"10:32","arrive":"11:07","changes":1,"legs":[{"walk_min":2,"walk_m":130},{"bus":"341 AS","towards":"Antop Hill","board":"G","board_at":"10:34","alight":"V","arrive_at":"10:49","stops":23,"every_min":9},{"walk_min":1,"walk_m":40},{"bus":"320","towards":"K","board":"V","board_at":"10:50","alight":"K","arrive_at":"11:04","stops":13,"every_min":8},{"walk_min":3,"walk_m":240}]}]}"""), 631)[0]
    val h = Buses.honest(kurla) { 0.0 }
    check("Goregaon to Kurla takes its time", h.rough && h.arrive - h.leave in 60..90, true)
    check("legs follow each other", h.legs.zipWithNext().all { (a, b) -> b.begin >= a.end } && h.legs.last().end == h.arrive, true)
    check("an honest plan is left alone", Buses.honest(kurla) { 3000.0 } === kurla, true)
    check("stops of one name are one", Buses.merge(listOf(Buses.Stop("m", "1", "Goregaon Station (E)", LL(19.1656, 72.8505), listOf("346"), 0), Buses.Stop("m", "2", "Peru Baug", LL(19.1663, 72.8528), listOf("327"), 0), Buses.Stop("m", "3", "Goregaon Station (E)", LL(19.1653, 72.8503), listOf("327", "346"), 3)), LL(19.1649, 72.8495)).map { "${it.id} ${it.routes} ${it.more}" }, listOf("3 [327, 346] 3", "2 [327] 0"))
    val sky = Flights.parse(JSONObject("""{"ac":[{"flight":"VTHNB ","alt_baro":2950,"gs":142.0,"lat":19.3,"lon":71.8},{"flight":"AIC3303 ","alt_baro":3100,"gs":249.8,"track":216.04,"baro_rate":2240,"lat":19.065170,"lon":72.785748},{"flight":"VTTYB ","alt_baro":"ground","gs":4.2,"lat":19.092888,"lon":72.859808},{"flight":"AIC4XV ","alt_baro":1750,"gs":164.0,"track":269.30,"baro_rate":-704,"lat":19.090188,"lon":72.974537},{"flight":"AKJ917P ","alt_baro":38000,"gs":411.0,"track":180.56,"baro_rate":-64,"lat":18.825256,"lon":73.586082}]}"""))
    println("sky " + sky.map { it.call })
    check("planes on a real morning", Flights.sort(sky, Airports.Airport("BOM", "VABB", "Mumbai", "Mumbai", LL(19.0887, 72.8679), "")).map { "${it.p.call} ${it.kind}" }.sorted(), listOf("AIC3303 LEFT", "AIC4XV LANDING"))

    // Buses, in the shape the service sends
    val st = Buses.parseStops(JSONObject("""{"system":"mumbai","stops":[{"id":"BEST_25109","name":"Goregaon Station (E)","lat":19.165299,"lon":72.850392,"walk_m":135,"routes":["346","327"],"routes_count":5},{"id":"x","name":"y","lat":1,"lon":2,"routes":"344 RING, 646 RING","routes_count":2}]}""")); check("bus stops", st.map { it.routes to it.more }, listOf(listOf("346", "327") to 3, listOf("344 RING", "646 RING") to 0))
    val b = Buses.parseBoard(JSONObject("""{"system":"mumbai","stop":{"name":"Dadar TT"},"time":{"from":"23:50","to":"00:50"},"live":{"feed_age_s":12,"buses":[{"at":"23:58","route":"174 AS","towards":"Plaza","delay_min":5,"bus":"894","ac":true,"in_min":8},{"at":"23:40","route":"9","towards":"z","in_min":-10}]},"timetable":{"routes":[{"route":"174 AS","towards":"Plaza","departures":4,"first":"23:53","last":"00:40","every_min":15}],"departures":[{"at":"23:53","route":"174 AS","towards":"Plaza"},{"at":"00:08","route":"174 AS","towards":"Plaza"}]}}"""))
    check("board", b.calls.map { listOf(it.inMinutes, it.live, it.late) }, listOf(listOf(8, true, 5), listOf(18, false, 0))); check("line", b.lines.map { it.every }, listOf(15))
    val pl = Buses.parsePlan(JSONObject("""{"options":[{"label":"Best","leave":"23:50","arrive":"00:20","changes":1,"legs":[{"walk_min":3,"walk_m":200,"role":"access"},{"bus":"327","towards":"G","board":"a","alight":"b","board_stop_id":"1","alight_stop_id":"2","board_at":"23:53","arrive_at":"00:05","stops":10,"every_min":6},{"walk_min":2,"walk_m":120,"role":"egress"}]},{"leave":"10:00","arrive":"10:05","legs":[{"walk_min":5,"walk_m":300}]}]}"""), 1420)
    check("bus trip past midnight", pl.map { listOf(it.leave, it.arrive, it.rides[0].begin, it.rides[0].end, it.legs.last().begin) }, listOf(listOf(1430, 1460, 1433, 1445, 1445)))
    // Flights
    val air = Airports(GZIPInputStream(File(A + "airports.bin").inputStream()).readBytes().toString(Charsets.UTF_8)); val bom = air.near(LL(19.1745, 72.879), 2); check("nearest airports", bom.map { it.first.iata }, listOf("BOM", "NMI")); check("airport here", air.at(LL(19.0887, 72.8679))?.iata, "BOM"); println("   ${air.all.size} airports")
    val ac = JSONObject("""{"ac":[{"flight":"VTHNB  ","lat":19.36,"lon":72.38,"alt_baro":2850,"gs":128,"track":278},{"flight":"AKJ476P ","lat":18.86,"lon":72.852,"alt_baro":6425,"gs":240,"track":10,"baro_rate":-896},{"flight":"IGO123","lat":19.2,"lon":72.7,"alt_baro":5000,"gs":250,"track":300,"baro_rate":2200},{"flight":"UAE5","lat":19.3,"lon":72.9,"alt_baro":37000,"gs":480,"track":270,"baro_rate":0},{"flight":"AIC101","lat":19.09,"lon":72.86,"alt_baro":"ground","gs":12}]}""")
    val f = Flights.sort(Flights.parse(ac), bom[0].first); check("flights", f.map { it.p.number to it.kind }, listOf("IndiGo 6E 123" to Flights.Kind.LEFT, "Akasa Air (AKJ476P)" to Flights.Kind.LANDING)); check("minutes to land", f[1].minutes in 3..6, true)
    Http.stand = { u, _ -> if ("routeset" in u) """[{"callsign":"IGO123","plausible":true,"_airports":[{"iata":"BOM","location":"Mumbai"},{"iata":"DEL","location":"Delhi"}]},{"callsign":"UAE5","plausible":false,"_airports":[{"iata":"DXB"},{"iata":"BOM"}]}]""" else ac.toString() }
    check("from and to", Flights.around(bom[0].first).first().p.let { it.from to it.to }, "Mumbai" to "Delhi"); Http.stand = null
}
