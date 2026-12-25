import app.naksha.core.*
import app.naksha.net.*
import org.json.JSONObject

fun warns() {
    // What SACHET really sent on 25 December 2026, shortened
    val rss = """<rss><channel><title>All India</title><item><title>Light to Moderate Fog is possible to occur at a few places over Ajmer, Alwar in next 3 hours.</title><link>https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=1798160776087028</link><pubDate>Fri, 25 Dec 2026 01:11:40 GMT</pubDate></item>
      <item><title>अगले 3 घंटों में बीकानेर, चूरू में घना कोहरा छा सकता है।</title><link>https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=1798150119282028</link><pubDate>Thu, 24 Dec 2026 22:13:28 GMT</pubDate></item>
      <item><title>IMD Warning:Heavy to very heavy Rain/Snow is expected during 25 night-27 night.</title><link>https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=1798129831078011</link><pubDate>Thu, 24 Dec 2026 16:36:25 GMT</pubDate></item></channel></rss>"""
    val l = Warnings.items(rss)
    check("warnings in the feed", l.map { it.id.takeLast(3) }, listOf("028", "028", "011"))
    val morning = java.time.OffsetDateTime.parse("2026-12-25T11:40:00+05:30").toInstant().toEpochMilli()
    check("old ones are not asked for again", l.map { Warnings.maybe(it, morning) }, listOf(true, false, true))
    val cap = """<cap:alert xmlns:cap="urn:oasis:names:tc:emergency:cap:1.2"><cap:identifier>IN-1798160776087028_28</cap:identifier><cap:sender>Rajasthan-SDMA</cap:sender><cap:status>Actual</cap:status><cap:msgType>Update</cap:msgType><cap:info><cap:language>en-IN</cap:language><cap:category>Met</cap:category><cap:event>Dense Fog</cap:event><cap:severity>Moderate</cap:severity><cap:effective>2026-12-25T06:34:00+05:30</cap:effective><cap:onset>2026-12-25T06:41:38+05:30</cap:onset><cap:expires>2026-12-25T09:34:00+05:30</cap:expires><cap:headline>Light to Moderate Fog &amp; mist.</cap:headline><cap:description/><cap:instruction>Please follow SDMA guidelines.</cap:instruction><cap:area><cap:areaDesc>20 districts of Rajasthan</cap:areaDesc></cap:area></cap:info></cap:alert>"""
    val area = """<alert><identifier>IN-1</identifier><polygon>26.0,75.0 26.0001,75.0001 26.0,77.0 28.0,77.0 28.0,75.0 26.0,75.0</polygon><polygon>20.0,70.0 20.0,71.0 21.0,70.0</polygon></alert>"""
    val a = Warnings.parse("1", cap, area)!!
    check("a warning", listOf(a.event, a.level.name, a.text, a.advice, a.sender, a.area, a.rings.map { it.size }), listOf("Dense Fog", "SOME", "Light to Moderate Fog & mist.", "Please follow SDMA guidelines.", "Rajasthan SDMA", "20 districts of Rajasthan", listOf(5, 3)))
    check("who is inside", listOf(LL(26.9, 75.8), LL(20.2, 70.2), LL(20.9, 70.9), LL(19.07, 72.87)).map { a.covers(it) }, listOf(true, true, false, false))
    val at9 = java.time.OffsetDateTime.parse("2026-12-25T09:00:00+05:30").toInstant().toEpochMilli()
    check("it ends", listOf(a.live(at9), a.live(morning)), listOf(true, false))
    check("on the way", Warnings.along(listOf(a), listOf(LL(25.0, 76.0), LL(25.99, 76.0), LL(26.5, 76.0), LL(29.0, 76.0)), at9, at9 + 1000).size, 1)
    check("not on the way", Warnings.along(listOf(a), listOf(LL(25.0, 76.0), LL(25.5, 76.0)), at9, at9 + 1000).size, 0)
    check("kept as it was", Warnings.Alert.of(a.json()).let { b -> listOf(b.event, b.until, b.rings.map { it.size }, b.covers(LL(26.9, 75.8))) }, listOf("Dense Fog", a.until, listOf(5, 3), true))
    check("withdrawn or only a drill", listOf(Warnings.parse("1", cap.replace(">Update<", ">Cancel<"), area), Warnings.parse("1", cap.replace(">Actual<", ">Exercise<"), area)), listOf(null, null))

    // the whole round, with a server that has one bad moment
    val asked = ArrayList<String>(); var bad = true; var kept: String? = null
    Http.stand = { u, _ -> synchronized(asked) { asked += u.substringAfterLast("website/").substringBefore("?") }
        if (u.contains("rss")) rss else if (u.contains("Polygon")) area else if (u.contains("1798129831078011")) { if (bad) { bad = false; throw java.io.IOException("x") }; cap.replace("Moderate<", "Severe<").replace("T09:34", "T23:34").replace("Dense Fog", "Heavy Snow") } else cap }
    val one = Warnings.all(morning, { kept }) { kept = it }
    val two = Warnings.all(morning, { kept }) { kept = it }
    val n = asked.size
    Warnings.all(morning, { kept }) { kept = it }
    check("expired left out, a failure tried again", listOf(one.size, two.map { it.event }), listOf(0, listOf("Heavy Snow")))
    check("nothing fetched twice", asked.drop(n), listOf("rss/rss_india.xml"))
    Http.stand = null

    // The sea off Mumbai and a stream near Panvel, as Open-Meteo sent them that morning
    val level = "2.45,2.02,1.33,0.55,-0.17,-0.64,-0.72,-0.42,0.14,0.78,1.32,1.60,1.46,0.91,0.08,-0.82,-1.62,-2.12,-2.16,-1.69,-0.81,0.25,1.29,2.11,2.52,2.42,1.89,1.11,0.27,-0.46,-0.87,-0.87,-0.47,0.15,0.81,1.36,1.61,1.44,0.84,-0.02,-0.92,-1.67,-2.07,-2.00,-1.44,-0.54,0.49,1.46"
    val waves = "0.62,0.60,0.58,0.56,0.54,0.52,0.52,0.50,0.50,0.50,0.50,0.50,0.52,0.54,0.56,0.60,0.62,0.66,0.66,0.68,0.68,0.68,0.66,0.66" + ",0.6".repeat(24)
    val sea = Water.parseSea(JSONObject("""{"current":{"time":"2026-12-25T10:30","wave_height":0.50,"wave_period":6.55,"sea_surface_temperature":26.2},"hourly":{"wave_height":[$waves],"sea_level_height_msl":[$level]}}"""))!!
    check("waves", listOf(sea.waves, sea.most, Water.word(sea.waves)), listOf(0.5, 0.68, "Slight waves"))
    check("tides", sea.tides.map { "${if (it.high) "high" else "low"} ${it.time / 60}:${"%02d".format(it.time % 60)} ${it.tomorrow}" }, listOf("high 11:10 false", "low 17:35 false", "high 0:18 true"))
    check("no sea in the hills", Water.parseSea(JSONObject("""{"current":{"time":"2026-12-25T06:00","wave_height":null},"hourly":{}}""")), null)
    fun river(a: Double, b: String) = Water.parseRiver(JSONObject("""{"daily":{"time":[${(0 until 34).joinToString(",") { "\"2026-07-%02d\"".format(it % 31 + 1) }}],"river_discharge":[${List(30) { a }.joinToString(",")},$b]}}"""))
    check("a trickle is no flood", river(.12, "0.12,0.5,0.11,0.11"), null)
    check("a flood is", river(6.0, "7,40,60,30")!!.let { it.times.toInt() to it.day }, 10 to "2026-07-02")

    val shots = """{"id":"1","captured_at":1700000000000,"compass_angle":12.5,"is_pano":false,"sequence":"s","creator":{"username":"asha"},"thumb_1024_url":"https://x/1.jpg","computed_geometry":{"type":"Point","coordinates":[72.85,19.16]}}"""
    check("a street photo", Street.parse(JSONObject(shots))!!.let { listOf(it.at, it.by, it.url) }, listOf(LL(19.16, 72.85), "asha", "https://x/1.jpg"))
    fun s(id: String, m: Double, years: Int) = Street.Shot(id, LL(19.16 + m / 110574, 72.85), 1_790_000_000_000L - years * 31_536_000_000L, 0.0, false, "", "", "u")
    check("near, but not from long ago", Street.best(listOf(s("old", 5.0, 9), s("new", 30.0, 0), s("far", 70.0, 0)), LL(19.16, 72.85))!!.id, "new")
}
