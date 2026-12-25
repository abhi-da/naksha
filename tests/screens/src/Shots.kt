import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.FrameLayout
import app.naksha.core.*
import app.naksha.nav.*
import app.naksha.net.*
import app.naksha.store.*
import app.naksha.ui.*
import com.android.layoutlib.bridge.intensive.BridgeClient
import com.android.layoutlib.bridge.intensive.setup.ConfigGenerator
import com.android.ide.common.rendering.api.RenderSession
import com.android.resources.Density
import org.json.*
import java.io.File
import javax.imageio.ImageIO

const val W = "/home/claude/w"
var only: String? = null
val here = LL(52.0893747, 5.1089)

/** Records what the app asks of the map, and shows a picture of exactly that, drawn from the same style. */
class FakeMap(c: Context, val name: String) : MapHost {
    val pic = File("$W/bg/$name.png").takeIf { it.exists() }?.let { BitmapFactory.decodeByteArray(it.readBytes(), 0, it.length().toInt()) }
    val st = JSONObject().put("zoom", 15.2).put("lat", 52.0915).put("lon", 5.1165)
    override val view = object : View(c) { override fun onDraw(k: Canvas) { k.drawColor(if (Kit.look.dark) 0xFF141817.toInt() else 0xFFEFF1EF.toInt()); pic?.let { k.drawBitmap(it, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG)) } } }
    override var ear: MapHost.Ear? = null
    override var follow = MapHost.Follow.NO; set(v) { field = v; st.put("follow", v.name) }
    override val center get() = LL(st.getDouble("lat"), st.getDouble("lon"))
    override val zoom get() = st.getDouble("zoom")
    override val box get() = Box(center.lat - .012, center.lon - .009, center.lat + .012, center.lon + .009)
    override fun look(dark: Boolean, layer: String, buildings: Boolean, english: Boolean, traffic: String, street: String) { st.put("dark", dark); st.put("layer", layer) }
    override fun space(top: Int, bottom: Int) { st.put("top", top); st.put("bottom", bottom) }
    override fun go(p: LL, zoom: Double?, animate: Boolean) { st.put("lat", p.lat).put("lon", p.lon); if (zoom != null) st.put("zoom", zoom); st.remove("fit") }
    override fun fit(points: List<LL>) { val b = Box.of(points); st.put("fit", JSONArray(listOf(b.west, b.south, b.east, b.north))) }
    override fun north() {}
    override fun sketch(points: List<LL>) { st.put("routes", JSONArray(if (points.size > 1) listOf(JSONObject().put("line", ll(points)).put("on", 1).put("walk", 0)) else emptyList<Any>())) }
    override fun trail(plan: List<List<LL>>, own: List<List<LL>>) { st.put("routes", JSONArray(plan.map { JSONObject().put("line", ll(it)).put("on", 1).put("walk", 0) } + own.map { JSONObject().put("line", ll(it)).put("on", 1).put("walk", 0).put("c", "#D92D20") })) }
    override fun facing(degrees: Float) {}
    override fun navigating(on: Boolean) {}
    override fun smooth(on: Boolean) {}
    override fun transit(t: Trains?, only: Int) { st.put("transit", JSONArray(if (t == null) emptyList<Any>() else Transit.lines(t, only).map { JSONObject().put("line", ll(it.points)).put("c", "#%06x".format(it.color and 0xFFFFFF)).put("o", it.side) } + Transit.stops(t, only).map { JSONObject().put("x", it.at.lon).put("y", it.at.lat).put("name", it.name).put("n", it.rank).put("c", "#%06x".format(it.color and 0xFFFFFF)) })) }
    override fun pins(all: List<Place>, chosen: Place?) { st.put("pins", JSONArray(all.map { JSONObject().put("x", it.at.lon).put("y", it.at.lat).put("name", if (it.kind == "pin") "" else it.name).put("on", if (it.key == chosen?.key) 1 else 0).put("icon", if (it.role.isEmpty()) "pin-spot" else "pin-" + it.role) })) }
    private fun ll(l: List<LL>) = JSONArray(l.map { JSONArray(listOf(it.lon, it.lat)) })
    override fun routes(all: List<Route>, chosen: Int, start: LL?, end: LL?) { st.put("routes", JSONArray(all.mapIndexed { i, r -> r.door?.legs?.filter { i == chosen && it.line.size > 1 }?.map { l -> JSONObject().put("line", ll(l.line)).put("on", 1).put("walk", if (l.kind == Door.Kind.WALK) 1 else 0).also { o -> if (l.color != 0) o.put("c", "#%06x".format(l.color and 0xFFFFFF)) } } ?: r.journey?.legs?.filter { i == chosen }?.map { l -> JSONObject().put("line", ll(l.line)).put("on", 1).put("walk", if (l.train == null) 1 else 0).also { o -> if (l.color != 0) o.put("c", "#%06x".format(l.color and 0xFFFFFF)) } } ?: listOf(JSONObject().put("line", ll(r.line)).put("on", if (i == chosen) 1 else 0).put("walk", if (r.mode == Mode.WALK) 1 else 0)) }.flatten())); start?.let { st.put("start", JSONArray(listOf(it.lon, it.lat))) } }
    override fun ahead(points: List<LL>, route: Route) { st.put("routes", JSONArray(listOf(JSONObject().put("line", ll(points)).put("on", 1).put("walk", 0)))) ; st.remove("fit"); st.remove("start") }
    override fun me(at: LL, bearing: Float?, accuracy: Float, speed: Float) { st.put("me", JSONArray(listOf(at.lon, at.lat))); if (bearing != null) st.put("bearing", bearing.toDouble()) }
}

class FakeHands : Hands {
    var trip: Trip? = null
    override fun askLocation(then: (Boolean) -> Unit) = then(true)
    override fun listenToSpeech(then: (String) -> Unit) {}
    override fun open(i: android.content.Intent) {}
    override fun awake(on: Boolean) {}
    override fun mini(on: Boolean) {}
    override fun redraw() {}
    override fun startTrip(route: Route, o: Services.Options, practice: Boolean) = Trip(route, o, practice) { println("   says: $it") }.also { trip = it }
    override fun endTrip() { trip?.end() }
    override fun keyboard(v: View, show: Boolean) {}
    override fun muted(on: Boolean) {}
    var report: String? = null
    override fun crash() = report
    override fun uncrash() { report = null }
    override val villages = Villages(File("/tmp/villages-shots").apply { deleteRecursively() })
    /** A few lines of the GeoNames list. */
    fun list() {
        fun l(n: String, a: Double, b: Double, c: String, d: String, x: String, y: String, w: String): String = listOf("1", n, n, "", "$a", "$b", c, d, "IN", "", x, y, w, "", "0", "", "1", "", "").joinToString("\t") + "\n"
        val o = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(o).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("IN.txt"))
            z.write((l("Bihar", 25.0, 85.0, "A", "ADM1", "34", "", "") + l("Banka", 24.9, 86.2, "A", "ADM2", "34", "238", "") + l("Jhajha", 24.8, 86.3, "A", "ADM3", "34", "238", "1530") + l("Sonajor", 24.51234, 86.61234, "P", "PPL", "34", "238", "1530")).toByteArray())
        }
        villages.pack(java.io.ByteArrayInputStream(o.toByteArray()))
    }
    var usual = Pace.Guess(0.0, 0.0)
    val reminders = ArrayList<Triple<Long, String, String>>()
    var alarm = ""
    override fun guess(r: Route, at: java.util.Calendar) = usual
    override fun remind(leave: Long, to: String, detail: String) { reminders += Triple(leave, to, detail) }
    override fun bells() = reminders.map { it.first to "Time to leave for ${it.second}" }
    override fun unbell(time: Long) { reminders.removeAll { it.first == time } }
    override fun wake(name: String, at: LL, due: Long) { alarm = name }
    override fun waking() = alarm
    override fun unwake() { alarm = "" }
    override fun signIn(client: String) {}
    override fun signOut() {}
    override val dem = Dem { z, x, y -> if (Net.broken) throw java.net.UnknownHostException("no") else hillTile(z, x, y) }
    override val treks = app.naksha.store.Treks(File("/tmp/treks").apply { deleteRecursively() })
    override var track: Track? = null
    override val days = Days(File("/tmp/timeline-shots").apply { deleteRecursively() })
    var prefs: Prefs? = null
    override fun diary(on: Boolean) { prefs!!.flag("diary", false, on) }
    override fun always() = true
    override fun askAlways(then: (Boolean) -> Unit) = then(true)
    var given: Pair<String, ByteArray> = "" to ByteArray(0)
    var filed: Pair<String, ByteArray>? = null
    override fun pickBytes(then: (String, ByteArray) -> Unit) = then(given.first, given.second)
    override fun saveFile(name: String, data: ByteArray, then: (Boolean) -> Unit) { filed = name to data; then(true) }
    var shared = ""
    override fun startTrek(t: Track) { treks.begin(t); track = t }
    override fun followTrek(t: Trail) { track = Track(track!!.name, t).also { n -> track!!.points.forEach { n.add(it) } } }
    override fun pauseTrek(on: Boolean) { track?.paused = on }
    override fun endTrek() { track = null; treks.end() }
    override fun shareTrek(file: String) { shared = file }
    override fun pickFile(then: (String, String) -> Unit) = then("fort.gpx", "<gpx><trk><name>Fort by GPX</name><trkseg>" + (0..40).joinToString("") { "<trkpt lat='${19.05 + it * .0004}' lon='${73.23 + it * .0005}'><ele>${100 + it * 9}</ele></trkpt>" } + "</trkseg></trk></gpx>")
    override val roads = object : RoadBox { override fun have() = listOf("E70_N15"); override fun size(name: String) = 148_000_000L; override fun look() = listOf(Roads.State("E75_N25", 61_000_000, 171_000_000, "")); override fun fetch(name: String, anyNetwork: Boolean) {}; override fun stop(name: String) {}; override fun delete(name: String) {}; override fun ask(name: String) = 1L }
}

object Net {
    @JvmStatic @Volatile var busy = false
    var broken = false; @JvmStatic @Volatile var town = false; @JvmStatic @Volatile var storm = false
    val calls = ArrayList<String>(); var sent = ""
    fun answer(url: String, post: String?): String {
        synchronized(calls) { calls += url.take(110) }
        if (broken) throw java.net.UnknownHostException("no network")
        if (busy && url.contains("overpass")) { Thread.sleep(20000); throw java.net.SocketTimeoutException("busy") }
        return when {
            url.contains("wikivoyage") && url.contains("geosearch") -> """{"query":{"geosearch":[{"title":"Mumbai/North"}]}}"""
            url.contains("wikivoyage") -> JSONObject().put("query", JSONObject().put("pages", JSONObject().put("1", JSONObject().put("title", "Mumbai/North").put("revisions", JSONArray().put(JSONObject().put("slots", JSONObject().put("main", JSONObject().put("*", File("/home/claude/k/h/guide.txt").readText())))))))).toString()
            url.contains("wikipedia") && url.contains("geosearch") -> File("/home/claude/k/h/wiki.json").readText()
            url.contains("notes.json?bbox") -> """{"features":[{"geometry":{"coordinates":[72.8780,19.1740]},"properties":{"id":9,"date_created":"2026-10-01 10:00:00 UTC","comments":[{"text":"Is the footpath behind the school open to everybody?"}]}}]}"""
            url.contains("overpass") && post?.contains(Http.q("[!opening_hours]")) == true -> """{"elements":[{"type":"node","id":71,"lat":19.1738,"lon":72.8769,"tags":{"shop":"convenience","name":"Patel Stores"}},{"type":"node","id":72,"lat":19.1729,"lon":72.8781,"tags":{"shop":"tailor"}},{"type":"node","id":73,"lat":19.1741,"lon":72.8760,"tags":{"amenity":"pharmacy","name":"Vedant Medical"}}]}"""
            url.contains("overpass") && post?.contains(Http.q("way[highway](around")) == true -> """{"elements":[{"type":"way","id":1,"tags":{"lit":"yes"},"geometry":[{"lat":52.05,"lon":5.05},{"lat":52.12,"lon":5.2}]}]}"""
            url.contains("list-type=2") -> "<Prefix>tiles/2026-12-16.0/</Prefix>"
            url.contains("overpass") && post?.contains("sac") != true && post?.contains(Http.q("out geom")) == true -> File("/home/claude/k/h/chanderi.json").readText()
            url.contains("overpass") && post?.contains("hiking") == true -> File("/home/claude/k/h/treks.json").readText()
            url.contains("overpass") && post?.contains(Http.q("place~")) == true -> """{"elements":[{"type":"node","id":1,"lat":19.0989,"lon":73.2529,"tags":{"place":"village","name":"Chinchavli"}},{"type":"node","id":2,"lat":19.0529,"lon":73.2261,"tags":{"place":"village","name":"Tamsai"}}]}"""
            url.contains("rss_india") -> if (!storm) "<rss></rss>" else """<rss><item><title>Heavy rain in next 24 hours</title><link>https://x/FetchXMLFile?identifier=111</link><pubDate>${java.text.SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss zzz", java.util.Locale.US).format(java.util.Date())}</pubDate></item><item><title>Dense fog in next 24 hours</title><link>https://x/FetchXMLFile?identifier=222</link><pubDate>${java.text.SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss zzz", java.util.Locale.US).format(java.util.Date())}</pubDate></item></rss>"""
            url.contains("FetchPolygon") -> if (url.endsWith("111")) "<alert><polygon>18.7,72.7 18.7,73.6 19.05,73.75 19.4,73.5 19.35,72.75 18.7,72.7</polygon></alert>" else "<alert><polygon>26,75 26,77 28,77 28,75 26,75</polygon></alert>"
            url.contains("FetchXMLFile") -> { val n = java.time.OffsetDateTime.now(java.time.ZoneOffset.ofHoursMinutes(5, 30)).withNano(0); val r = url.endsWith("111"); "<cap:alert><cap:sender>${if (r) "IMD-Mumbai" else "Rajasthan-SDMA"}</cap:sender><cap:status>Actual</cap:status><cap:msgType>Alert</cap:msgType><cap:info><cap:language>en-IN</cap:language><cap:event>${if (r) "Heavy Rain" else "Dense Fog"}</cap:event><cap:severity>${if (r) "Severe" else "Moderate"}</cap:severity><cap:onset>${n.minusHours(1)}</cap:onset><cap:expires>${n.plusHours(5)}</cap:expires><cap:headline>${if (r) "Heavy to very heavy rain with thunder and gusty winds of 40 to 50 km/h is very likely at isolated places over Mumbai, Thane and Raigad." else "Dense fog over Ajmer and Jaipur."}</cap:headline><cap:instruction>${if (r) "Avoid waterlogged roads and stay away from trees and hoardings." else "Drive slowly."}</cap:instruction><cap:area><cap:areaDesc>${if (r) "3 districts of Maharashtra" else "20 districts of Rajasthan"}</cap:areaDesc></cap:area></cap:info></cap:alert>" }
            url.contains("marine-api") -> { val n = java.time.LocalDateTime.now(); """{"current":{"time":"${n.withNano(0).withSecond(0)}","wave_height":0.9,"wave_period":6.5,"sea_surface_temperature":26.2},"hourly":{"wave_height":[${(0 until 48).joinToString(",") { if (it > n.hour + 4) "1.6" else "0.9" }}],"sea_level_height_msl":[${(0 until 48).joinToString(",") { "%.3f".format(2 * Math.cos((it - 11.2) / 12.42 * 2 * Math.PI)) }}]}}""" }
            url.contains("flood-api") -> """{"daily":{"time":[${(0 until 34).joinToString(",") { "\"" + java.time.LocalDate.now().plusDays(it - 30L) + "\"" }}],"river_discharge":[${List(30) { if (storm) 6.0 else .2 }.joinToString(",")},7,40,60,30]}}""".let { if (storm) it else it.replace("7,40,60,30", "0.2,0.2,0.2,0.2") }
            url.contains("graph.mapillary") -> { val f = { id: Int, pano: Boolean -> """{"id":"$id","captured_at":17${50 + id}000000000,"compass_angle":80,"is_pano":$pano,"sequence":"q","creator":{"username":"asha"},"thumb_1024_url":"https://img/$id","thumb_2048_url":"https://img/$id","computed_geometry":{"type":"Point","coordinates":[72.8495,19.1649]}}""" }; if ("/images?" in url) """{"data":[${f(2, false)}]}""" else if ("image_ids" in url) """{"data":[{"id":"1"},{"id":"2"},{"id":"3"}]}""" else f(3, true) }
            url.contains("/gpx") -> "4711"
            url.contains("reclaim.city") && town -> """{"system":"jabalpur","stops":[]}"""
            url.contains("reclaim.city") && url.contains("/stops?") -> if ("msrtc" in url) """{"system":"msrtc","stops":[{"id":"mh1","name":"Goregaon Depot (ST)","lat":19.1702,"lon":72.8601,"routes":[],"routes_count":4}]}""" else """{"system":"mumbai","stops":[{"id":"BEST_25188","name":"Hospital Vedant","lat":19.1742,"lon":72.8782,"walk_m":90,"routes":["327","343"],"routes_count":2},{"id":"BEST_25295","name":"Shivshahi Prakalp; Mantri Park","lat":19.1677,"lon":72.8815,"routes":["327","344 RING","646 RING","346","452 AS","341 AS"],"routes_count":9},{"id":"BEST_3","name":"Film City","lat":19.1731,"lon":72.8745,"routes":["343"],"routes_count":1}]}"""
            url.contains("reclaim.city") && url.contains("/departures") -> if ("msrtc" in url) """{"system":"msrtc","stop":{"name":"Goregaon"},"time":{"from":"10:20"},"live":{},"timetable":{"routes":[],"departures":[{"at":"11:15","route":"GRG-PUN","towards":"Pune (Swargate)"}]}}""" else """{"system":"mumbai","stop":{"name":"Goregaon Station (E)"},"time":{"from":"10:20","to":"11:50"},"live":{"feed_age_s":12,"buses":[{"at":"10:23","route":"327","towards":"Shivshahi Prakalp; Mantri Park","delay_min":2,"bus":"7380","ac":true,"in_min":3},{"at":"10:29","route":"341 AS","towards":"Antop Hill","delay_min":0,"bus":"7754","in_min":9},{"at":"10:24","route":"447","towards":"Goregaon Station (E)","delay_min":9,"bus":"6630","in_min":4}]},"timetable":{"routes":[{"route":"327","towards":"Shivshahi Prakalp; Mantri Park","departures":11,"first":"10:21","last":"11:19","every_min":6},{"route":"346","towards":"Majas Depot","departures":5,"first":"10:32","last":"10:57","every_min":6},{"route":"349","towards":"Marol Depot","departures":1,"first":"10:30","last":"10:30","every_min":null}],"departures":[{"at":"10:21","route":"327","towards":"Shivshahi Prakalp; Mantri Park"},{"at":"10:27","route":"327","towards":"Shivshahi Prakalp; Mantri Park"},{"at":"10:33","route":"327","towards":"Shivshahi Prakalp; Mantri Park"},{"at":"10:36","route":"646 RING","towards":"Goregaon Station (E)"},{"at":"10:39","route":"327","towards":"Shivshahi Prakalp; Mantri Park"},{"at":"10:45","route":"327","towards":"Shivshahi Prakalp; Mantri Park"},{"at":"11:40","route":"346","towards":"Majas Depot"}]}}"""
            url.contains("reclaim.city") && url.contains("/buses") -> """{"system":"mumbai","feed_age_s":12,"buses":[{"bus":"7380","lat":19.1700,"lon":72.8655,"bearing":0,"fix_age_s":27,"route":"327","ac":true},{"bus":"7754","lat":19.1735,"lon":72.8800,"fix_age_s":140,"route":"327"}]}"""
            url.contains("reclaim.city") && url.contains("/route") -> """{"system":"mumbai","route":"327","directions":[{"towards":"Shivshahi Prakalp; Mantri Park","trips_a_day":152,"first":"05:50","last":"23:54","run_min":14,"stops":[${listOf("a" to "Goregaon Station (E)", "b" to "Aarey Road", "c" to "Oberoi Mall", "d" to "Dindoshi Depot", "BEST_25188" to "Hospital Vedant", "f" to "Shivshahi Prakalp; Mantri Park").mapIndexed { i, (k, n) -> """{"id":"$k","name":"$n","lat":${19.1653 + i * .0016},"lon":${72.8504 + i * .0058},"min_from_start":${i * 3}}""" }.joinToString(",")}]},{"towards":"Goregaon Station (E)","trips_a_day":152,"first":"05:50","last":"23:54","stops":[]}]}"""
            url.contains("reclaim.city") && url.contains("/plan") -> """{"system":"mumbai","options":[{"label":"Best","leave":"${hm(4)}","arrive":"${hm(36)}","total_min":42,"changes":1,"legs":[{"walk_min":3,"walk_m":200,"role":"access"},{"bus":"327","towards":"Shivshahi Prakalp; Mantri Park","board":"Oberoi Mall","alight":"Hospital Vedant","board_stop_id":"c","alight_stop_id":"BEST_25188","board_at":"${hm(7)}","arrive_at":"${hm(13)}","stops":2,"every_min":6},{"bus":"341 AS","towards":"Antop Hill","board":"Hospital Vedant","alight":"Kurla Depot","board_stop_id":"x","alight_stop_id":"y","board_at":"${hm(16)}","arrive_at":"${hm(34)}","stops":28,"every_min":12},{"walk_min":2,"walk_m":120,"role":"egress"}]}]}"""
            url.contains("routeset") -> """[{"callsign":"IGO123","plausible":true,"_airports":[{"iata":"BOM","location":"Mumbai"},{"iata":"DEL","location":"Delhi"}]},{"callsign":"AIC658","plausible":true,"_airports":[{"iata":"BLR","location":"Bengaluru"},{"iata":"BOM","location":"Mumbai"}]}]"""
            url.contains("adsb.lol") -> """{"ac":[{"flight":"VTHNB","lat":19.3,"lon":72.4,"alt_baro":2850},{"flight":"AKJ476P","lat":18.86,"lon":72.852,"alt_baro":6425,"gs":240,"track":10,"baro_rate":-896},{"flight":"AIC658","lat":18.7,"lon":73.1,"alt_baro":11200,"gs":290,"track":320,"baro_rate":-1200},{"flight":"IGO123","lat":19.2,"lon":72.7,"alt_baro":5000,"gs":250,"track":300,"baro_rate":2200}]}"""
            url.contains("railradar") -> """{"success":true,"data":{"trainNumber":"12951","status":"running","delayMinutes":18,"lastUpdatedAt":"${java.time.OffsetDateTime.now().minusMinutes(1).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)}","currentLocation":{"stationCode":"BH","stationName":"Bharuch","status":"departed","distanceFromOriginKm":320.0,"speedKmh":104},"route":[{"stationCode":"MMCT","status":"departed","distance":0,"actualDeparture":"${java.time.OffsetDateTime.now().minusMinutes(218).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)}","platform":"3"},{"stationCode":"BVI","distance":30,"status":"departed"},{"stationCode":"ST","status":"departed","distance":263,"actualDeparture":"${java.time.OffsetDateTime.now().minusMinutes(34).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)}","platform":"1"},{"stationCode":"BRC","distance":392,"status":"upcoming"},{"stationCode":"NDLS","distance":1384}]}}"""
            url.contains("trace_attributes") -> """{"edges":[{"speed_limit":30,"begin_shape_index":0,"end_shape_index":400}]}"""
            url.contains("air-quality") -> """{"current":{"us_aqi":158}}"""
            url.contains("hourly=precipitation_probability") -> """{"hourly":{"precipitation_probability":[80,80,80,10,0,0],"precipitation":[1,1.2,2,0,0,0]}}""".let { x -> "[" + List(url.substringAfter("latitude=").substringBefore("&").split(",").size) { x }.joinToString(",") + "]" }
            url.contains("sources_to_targets") -> { val n = JSONObject(post!!).getJSONArray("sources").length(); JSONObject().put("sources_to_targets", JSONArray(List(n) { a -> JSONArray(List(n) { b -> JSONObject().put("time", if (a == b) 0 else 300 + (a * 7 + b * 13) % 11 * 70) }) })).toString() }
            url.contains("details.json") -> """{"user":{"display_name":"asha","changesets":{"count":7},"traces":{"count":2}}}"""
            url.endsWith("changeset/create") -> "77"
            url.endsWith("node/create") -> { sent = post ?: ""; "1234" }
            url.contains("changeset/77") -> ""
            url.contains("photon") && url.contains("Sonajore") -> """{"features":[]}"""
            url.contains("photon") && url.contains("Sai+Kirana") -> """{"features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[72.8772,19.1737]},"properties":{"osm_type":"N","osm_id":5,"osm_key":"shop","osm_value":"convenience","name":"Sai Kirana","city":"Mumbai","country":"India"}}]}"""
            url.contains("/notes.json") -> """{"properties":{"id":4242}}"""
            url.contains("open-meteo") -> """{"current":{"temperature_2m":24.3,"apparent_temperature":26.1,"relative_humidity_2m":61,"weather_code":2,"is_day":1},"hourly":{"time":[${(8..19).joinToString { "\"2026-12-25T%02d:00\"".format(it) }}],"temperature_2m":[${(8..19).joinToString { "${20 + it % 9}" }}],"precipitation_probability":[0,0,0,5,10,20,55,60,20,0,0,0],"weather_code":[0,1,1,2,2,3,61,61,3,2,1,0]}}"""
            url.contains("/route") -> File("$W/valhalla-${JSONObject(post!!).getString("costing").replace("motorcycle", "motorcycle")}.json").readText()
            url.contains("photon") && url.contains("/reverse") -> """{"features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[5.1213,52.0907]},"properties":{"osm_type":"W","osm_id":1,"osm_key":"highway","osm_value":"residential","name":"Domplein","city":"Utrecht","district":"Binnenstad","state":"Utrecht","country":"Netherlands"}}]}"""
            url.contains("photon") -> File("$W/photon.json").readText()
            url.contains("nominatim") -> File("$W/nominatim.json").readText()
            url.contains("overpass") && (post?.contains("%2819.") == true || post?.contains("%2818.") == true) -> """{"elements":[]}"""
            url.contains("overpass") -> File("$W/overpass.json").readText()
            url.contains("wikipedia") -> """{"type":"standard","title":"Dom Tower of Utrecht","extract":"The Dom Tower of Utrecht is the tallest church tower in the Netherlands. The Gothic tower was built between 1321 and 1382 as part of the Cathedral of Saint Martin.","content_urls":{"mobile":{"page":"https://en.m.wikipedia.org/wiki/Dom_Tower_of_Utrecht"}}}"""
            else -> throw java.io.IOException("unexpected $url")
        }
    }
}

class Harness : BridgeClient() {
    override fun getAppTestDir() = "/home/claude/k/h"
    override fun getAppTestRes() = "/home/claude/k/h/res"
    override fun getAppResources() = "/home/claude/k/h/res"
    override fun getAppGoldenDir() = "/tmp"
    override fun getAppTestAsset() = "/home/claude/naksha/app/src/main/assets"
    override fun getAppClassesLocation() = "/home/claude/k/h/rcls/"
    var problems = 0

    fun shot(name: String, dark: Boolean = false, font: Float = 1f, w: Int = 1080, h: Int = 2412, dpi: Density = Density(420), play: Play.() -> Unit) {
        if (only != null && !Regex(only!!).containsMatchIn(name)) return
        beforeTestCase(); setPackageName("app.naksha")
        val cfg = ConfigGenerator().setScreenHeight(h).setScreenWidth(w).setXdpi(420).setYdpi(420).setDensity(dpi).setSoftButtons(false)
        val p = createSessionParams(null, cfg).apply { setForceNoDecor(); setFontScale(font) }
        val s = sBridge.createSession(p)
        if (!s.result.isSuccess) { println("session failed: " + s.result.errorMessage); s.result.exception?.printStackTrace(); problems++; return }
        try { Play(this, s, name, dark).apply { play(); finish() } } catch (e: Throwable) { println("FAIL $name: $e"); e.printStackTrace(); problems++ } finally { runCatching { com.android.layoutlib.bridge.Bridge.getLock().let { l -> while (l.isHeldByCurrentThread) l.unlock() } }; s.dispose() }
    }
    fun begin() { beforeClass() }
}

class Play(val hs: Harness, val s: RenderSession, val name: String, dark: Boolean) {
    val root = s.rootViews[0].viewObject as ViewGroup
    val c: Context = root.context
    val map: FakeMap
    val hands = FakeHands()
    val prefs = Prefs(c)
    val loc = Loc(c).apply { at = here }
    lateinit var shell: Shell
    private var now = 1_000_000_000L
    private val inner = s.javaClass.getDeclaredField("mSession").apply { isAccessible = true }.get(s) as com.android.layoutlib.bridge.impl.RenderSessionImpl
    fun hold() { com.android.layoutlib.bridge.Bridge.prepareThread(); inner.acquire(5000) }
    fun letGo() { inner.release() }
    init {
        s.setSystemBootTimeNanos(0); s.setSystemTimeNanos(now)
        hold(); Bg.main
        Kit.start(c, dark) { Typeface.createFromFile("/home/claude/naksha/app/src/main/assets/fonts/$it.ttf") }
        map = FakeMap(c, name)
    }
    fun start() {
        shell = Shell(c, hands, map, prefs, Tiles(c), loc)
        shell.openTransit = { File("/home/claude/naksha/app/src/main/assets/transit/$it").inputStream() }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))
        shell.insets(dp(34), dp(20))
        pump(300)
        map.ear!!.ready()
        map.me(here, null, 12f, 0f)
        pump(500)
    }
    /** Lets time pass: animations, delayed work and answers from background threads. */
    private fun step() { now += 16_000_000L; s.setSystemTimeNanos(now); s.executeCallbacks(now); hold(); if (lay++ % 6 == 0) { letGo(); s.measure(); hold() } }
    fun pump(ms: Int) { val end = now + ms * 1_000_000L; while (now < end) { step(); Thread.sleep(1) } }
    /** Waits, in real time, for something that a background thread delivers. */
    fun wait(what: String, gone: Boolean = false) { val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < 9000) { if (texts().any { it.contains(what, true) } != gone) { pump(500); return }; step(); Thread.sleep(6) }; println("FAIL $name: waited for “$what”. There is: ${texts().take(30)}"); hs.problems++ }
    private var lay = 0
    fun all(v: View = root): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } } ?: emptyList())
    private fun seen(v: View): Boolean { var x: View? = v; while (x != null) { if (x.visibility != View.VISIBLE) return false; x = x.parent as? View }; return true }
    fun texts() = all().filterIsInstance<android.widget.TextView>().filter(::seen).map { it.text.toString() }.filter { it.isNotEmpty() }
    fun has(t: String) { if (texts().none { it.contains(t, true) }) { println("FAIL $name: “$t” is not on the screen. There is: ${texts().take(40)}"); hs.problems++ } }
    fun hasNot(t: String) { if (texts().any { it.contains(t, true) }) { println("FAIL $name: “$t” should not be on the screen"); hs.problems++ } }
    fun tap(t: String) {
        val v = all().filter(::seen).firstOrNull { it.isClickable && it.contentDescription?.toString()?.equals(t, true) == true }
            ?: all().filter(::seen).filterIsInstance<android.widget.TextView>().firstOrNull { it.text.toString().contains(t, true) }?.let { x -> var y: View? = x; while (y != null && !y.isClickable) y = y.parent as? View; y }
        if (v == null) { println("FAIL $name: nothing to tap called “$t”"); hs.problems++; return }
        v.performClick(); pump(700)
    }
    fun drag(x: Int, y0: Int, y1: Int) {
        var t = 1000L
        fun ev(a: Int, y: Float) { val e = MotionEvent.obtain(1000L, t, a, dp(x).toFloat(), y, 0); root.dispatchTouchEvent(e); e.recycle() }
        ev(MotionEvent.ACTION_DOWN, dp(y0).toFloat())
        for (i in 1..12) { t += 14; ev(MotionEvent.ACTION_MOVE, dp(y0 + (y1 - y0) * i / 12).toFloat()); pump(16) }
        t += 60; ev(MotionEvent.ACTION_MOVE, dp(y1).toFloat()); t += 60
        ev(MotionEvent.ACTION_UP, dp(y1).toFloat()); pump(600)
    }
    fun finish() {
        pump(200)
        val credit = all().firstOrNull { it.contentDescription == "Map credits" }
        for (v in all()) if (v is android.widget.TextView && seen(v) && v.layout != null && v.width > 0) {
            val l = v.layout
            if (v.ellipsize == null && (0 until l.lineCount).any { l.getLineWidth(it) > v.width - v.paddingLeft - v.paddingRight + 2 }) { println("CUT $name: “${v.text}”") }
            if (v.height > 0 && l.height > v.height - v.paddingTop - v.paddingBottom + dp(2) && v !is android.widget.EditText) println("CLIPPED $name: “${v.text}” ${l.height} in ${v.height}")
        }
        for (v in all()) if (v !== credit && v.isClickable && v.hasOnClickListeners() && seen(v) && v.width > 0 && (v.width < dp(39) || v.height < dp(35))) println("SMALL $name: ${v.contentDescription ?: (v as? android.widget.TextView)?.text} ${(v.width / Kit.density).toInt()}x${(v.height / Kit.density).toInt()}")
        File("$W/state").mkdirs(); File("$W/state/$name.json").writeText(map.st.put("w", root.width).put("h", root.height).toString())
        letGo()
        val r = s.render(20000)
        if (!r.isSuccess) { println("render: " + r.errorMessage); r.exception?.printStackTrace() }
        File("$W/shots").mkdirs(); ImageIO.write(s.image, "png", File("$W/shots/$name.png"))
        println("ok $name")
    }
}

fun hm(m: Int): String = java.time.LocalTime.now().plusMinutes(m.toLong()).let { "%02d:%02d".format(it.hour, it.minute) }

fun hills(lat: Double, lon: Double): Double {
    val e = 1 / (1 + Math.exp(-(lon - 73.30 - .02 * Math.sin(lat * 60)) * 140))
    val rough = 60 * Math.sin(lat * 210) * Math.cos(lon * 190) + 35 * Math.sin(lat * 530 + lon * 410) + 14 * Math.sin(lon * 1300) * Math.sin(lat * 1100)
    val cone = 420 * Math.exp(-((lat - 19.064) * (lat - 19.064) + (lon - 73.246) * (lon - 73.246)) / (2 * .008 * .008))
    return maxOf(0.0, 40 + 560 * e + (.35 + e) * rough + cone)
}
fun hillTile(z: Int, x: Int, y: Int) = FloatArray(65536) { i -> hills(Geo2.lat(y + (i / 256 + .5) / 256, z), (x + (i % 256 + .5) / 256) / (1L shl z) * 360 - 180).toFloat() }

/** A made-up street, wide enough to turn in. */
fun street(wide: Boolean): ByteArray { val w = if (wide) 2048 else 1024; val h = if (wide) 1024 else 768; val i = java.awt.image.BufferedImage(w, h, 1); val g = i.createGraphics(); val y = if (wide) h / 2 else 340
    g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(0x7FA8C9), 0f, y.toFloat(), java.awt.Color(0xDCE6EA)); g.fillRect(0, 0, w, y); g.color = java.awt.Color(0x6A6C6E); g.fillRect(0, y, w, h - y)
    val r = java.util.Random(3); for (k in 0 until w step 90) { val t = 90 + r.nextInt(150); g.color = java.awt.Color(java.awt.Color.HSBtoRGB(.08f + r.nextFloat() * .06f, .3f, .6f + r.nextFloat() * .3f)); g.fillRect(k, y - t, 88, t + 20); g.color = java.awt.Color(0x55606A); for (a in 0..2) for (b in 0..(t / 45)) g.fillRect(k + 10 + a * 26, y - t + 12 + b * 40, 14, 20) }
    g.color = java.awt.Color.WHITE; if (!wide) { for (k in 0..5) g.fillPolygon(intArrayOf(505 - k * 5, 519 + k * 5, 519 + k * 7, 505 - k * 7), intArrayOf(y + 30 + k * 68, y + 30 + k * 68, y + 60 + k * 74, y + 60 + k * 74), 4) } else for (k in 0 until w step 160) g.fillRect(k, y + 90, 80, 8)
    return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(i, "png", it) }.toByteArray() }
