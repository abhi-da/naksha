package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Official warnings of India's disaster agencies, from the public feed of SACHET (NDMA). The feed holds only
 * headlines; each warning and its exact area are fetched once and kept.
 */
object Warnings {
    private const val SITE = "https://sachet.ndma.gov.in/cap_public_website"
    const val FEED = "$SITE/rss/rss_india.xml"
    const val PAGE = "https://sachet.ndma.gov.in/"

    enum class Level { LOW, SOME, HIGH }
    class Alert(val id: String, val event: String, val level: Level, val text: String, val advice: String, val sender: String, val area: String, val from: Long, val until: Long, val rings: List<List<LL>>) {
        private val box = if (rings.isEmpty()) null else Box.of(rings.flatten())
        fun covers(p: LL) = box != null && p in box && rings.any { inside(p, it) }
        fun live(now: Long) = until > now
        fun json(): JSONObject = JSONObject().put("id", id).put("e", event).put("l", level.name).put("t", text).put("i", advice).put("s", sender).put("a", area).put("f", from).put("u", until).put("r", JSONArray(rings.map { Geo.encode(it, 5) }))
        companion object { fun of(j: JSONObject): Alert { val r = j.getJSONArray("r"); return Alert(j.str("id"), j.str("e"), Level.valueOf(j.str("l")), j.str("t"), j.str("i"), j.str("s"), j.str("a"), j.getLong("f"), j.getLong("u"), (0 until r.length()).map { Geo.decode(r.getString(it), 5) }) } }
    }

    class Item(val id: String, val title: String, val time: Long)

    fun inside(p: LL, r: List<LL>): Boolean {
        var c = false
        var j = r.size - 1
        for (i in r.indices) { val a = r[i]; val b = r[j]; if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) c = !c; j = i }
        return c
    }

    private fun plain(s: String) = s.trim().removePrefix("<![CDATA[").removeSuffix("]]>").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
    private fun one(x: String, k: String) = Regex("<(?:\\w+:)?$k(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?$k>", RegexOption.DOT_MATCHES_ALL).find(x)?.groupValues?.get(1)?.let(::plain) ?: ""
    private fun time(s: String): Long = try { OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (e: java.time.format.DateTimeParseException) { 0L }

    fun items(xml: String): List<Item> = xml.split(Regex("<item[\\s>]")).drop(1).mapNotNull { x ->
        val id = Regex("identifier=(\\d+)").find(x)?.groupValues?.get(1) ?: return@mapNotNull null
        val t = try { java.text.SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss zzz", java.util.Locale.US).parse(one(x, "pubDate"))?.time } catch (e: java.text.ParseException) { null }
        Item(id, one(x, "title"), t ?: return@mapNotNull null)
    }

    private val HOURS = Regex("next\\s*0?(\\d+)\\s*(hours|hrs|hr)|अगले\\s*0?(\\d+)\\s*घं", RegexOption.IGNORE_CASE)
    /** Most say how long they hold, so old ones need no second request. */
    fun maybe(i: Item, now: Long): Boolean {
        val m = HOURS.find(i.title)
        val h = m?.let { (it.groupValues[1].ifEmpty { it.groupValues[3] }).toIntOrNull() } ?: 72
        return i.time + (h + 2) * 3_600_000L > now && i.time > now - 8 * 86_400_000L
    }

    fun parse(id: String, xml: String, area: String): Alert? {
        if (one(xml, "status").let { it.isNotEmpty() && it != "Actual" } || one(xml, "msgType") == "Cancel") return null
        val infos = xml.split(Regex("<(?:\\w+:)?info>")).drop(1)
        val x = infos.firstOrNull { one(it, "language").startsWith("en", true) } ?: infos.firstOrNull() ?: return null
        val until = time(one(x, "expires"))
        if (until == 0L) return null
        val level = when (one(x, "severity")) { "Extreme", "Severe" -> Level.HIGH; "Moderate" -> Level.SOME; else -> Level.LOW }
        val rings = Regex("<(?:\\w+:)?polygon>(.*?)</", RegexOption.DOT_MATCHES_ALL).findAll(area).map { ring(it.groupValues[1]) }.filter { it.size > 2 }.toList()
        return Alert(id, one(x, "event").ifEmpty { "Warning" }, level, one(x, "headline").ifEmpty { one(x, "description") }, one(x, "instruction"), one(xml, "sender").replace('-', ' '), one(x, "areaDesc"), time(one(x, "onset")).takeIf { it > 0 } ?: time(one(x, "effective")), until, rings)
    }

    /** "lat,lon lat,lon"; borders are far more detailed than needed, so points closer than 250 m are left out. */
    fun ring(s: String): List<LL> {
        val out = ArrayList<LL>()
        for (t in s.trim().split(Regex("\\s+"))) {
            val k = t.indexOf(',')
            if (k < 1) continue
            val p = LL(t.substring(0, k).toDoubleOrNull() ?: continue, t.substring(k + 1).toDoubleOrNull() ?: continue)
            if (out.isEmpty() || Geo.meters(out.last(), p) > 250) out += p
        }
        return out
    }

    private val known = ConcurrentHashMap<String, Alert>()
    private val dead = ConcurrentHashMap<String, Long>()
    private val fetched = ConcurrentHashMap<String, Long>()     // a warning can be changed under the same number
    /** Everything in force in the country. [keep] and [kept] store what was fetched between starts. */
    fun all(now: Long, kept: () -> String?, keep: (String) -> Unit): List<Alert> {
        if (known.isEmpty()) try { kept()?.let { s -> JSONArray(s).objects().map(Alert::of).forEach { known[it.id] = it } } } catch (e: org.json.JSONException) { }
        val list = items(Http.text(FEED))
        val new = list.filter { maybe(it, now) && fetched[it.id] != it.time && dead[it.id] != it.time }.take(60)
        val pool = Executors.newFixedThreadPool(4)
        for (i in new) pool.execute {
            try {
                val x = Http.text("$SITE/FetchXMLFile?identifier=${i.id}")
                val a = parse(i.id, x, "")
                if (a == null || !a.live(now)) { dead[i.id] = i.time; known.remove(i.id) }
                else { val whole = parse(i.id, x, Http.text("$SITE/FetchPolygonXMLFile?identifier=${i.id}")); if (whole != null && whole.rings.isNotEmpty()) { known[i.id] = whole; fetched[i.id] = i.time } }
            } catch (e: IOException) { /* next time */ }
        }
        pool.shutdown()
        pool.awaitTermination(60, TimeUnit.SECONDS)
        // A warning that was withdrawn leaves the feed; one that is merely old is known by its end.
        val oldest = list.minOfOrNull { it.time } ?: 0L
        val ids = list.mapTo(HashSet()) { it.id }
        for (a in known.values) if (!a.live(now) || a.id !in ids && list.isNotEmpty() && a.from > oldest + 3_600_000) known.remove(a.id)
        keep(JSONArray(known.values.map { it.json() }).toString())
        return order(known.values)
    }

    fun order(l: Collection<Alert>) = l.sortedWith(compareByDescending<Alert> { it.level }.thenBy { it.until })
    fun at(l: List<Alert>, p: LL, now: Long) = l.filter { it.live(now) && it.covers(p) }
    /** Those on a way, looked for about every kilometre. */
    fun along(l: List<Alert>, line: List<LL>, now: Long, end: Long): List<Alert> {
        val pts = ArrayList<LL>()
        for (p in line) if (pts.isEmpty() || Geo.meters(pts.last(), p) > 1000) pts += p
        line.lastOrNull()?.let { pts += it }
        return l.filter { a -> a.live(now) && a.from < end && pts.any(a::covers) }
    }
}

/** Waves, tide and rivers, from the models behind Open-Meteo. */
object Water {
    class Tide(val high: Boolean, val time: Int, val tomorrow: Boolean)
    class Sea(val waves: Double, val period: Double, val degrees: Double, val most: Double, val tides: List<Tide>)

    fun sea(p: LL): Sea? = parseSea(JSONObject(Http.text("https://marine-api.open-meteo.com/v1/marine?latitude=%.3f&longitude=%.3f&current=wave_height,wave_period,sea_surface_temperature&hourly=wave_height,sea_level_height_msl&forecast_days=2&timezone=auto".format(java.util.Locale.US, p.lat, p.lon))))

    fun parseSea(j: JSONObject): Sea? {
        val c = j.optJSONObject("current") ?: return null
        if (c.isNull("wave_height")) return null                       // not at the sea
        val h = j.getJSONObject("hourly")
        val w = h.getJSONArray("wave_height"); val l = h.optJSONArray("sea_level_height_msl")
        val t = c.str("time").substringAfter('T').split(":").let { it[0].toInt() * 60 + it[1].toInt() }
        val tides = ArrayList<Tide>()
        if (l != null) for (i in 1 until l.length() - 1) {
            if (l.isNull(i - 1) || l.isNull(i) || l.isNull(i + 1)) continue
            val a = l.getDouble(i - 1); val b = l.getDouble(i); val d = l.getDouble(i + 1)
            val top = b > a && b >= d; val low = b < a && b <= d
            if (!top && !low) continue
            val k = a - 2 * b + d
            val m = Math.round((i + (if (k == 0.0) 0.0 else .5 * (a - d) / k)) * 60).toInt()     // the turn lies between the hours
            if (m >= t) tides += Tide(top, m % 1440, m >= 1440)
        }
        val now = t / 60
        return Sea(c.getDouble("wave_height"), c.optDouble("wave_period", 0.0), c.optDouble("sea_surface_temperature", Double.NaN), (now until minOf(now + 12, w.length())).maxOfOrNull { w.optDouble(it, 0.0) } ?: 0.0, tides.take(3))
    }

    /** The names sailors use for the sea by the height of its waves. */
    fun word(m: Double) = when { m < .5 -> "Calm"; m < 1.25 -> "Slight waves"; m < 2.5 -> "Moderate waves"; m < 4 -> "Rough"; else -> "Very rough" }

    class Rise(val times: Double, val day: String)
    fun river(p: LL): Rise? = parseRiver(JSONObject(Http.text("https://flood-api.open-meteo.com/v1/flood?latitude=%.3f&longitude=%.3f&daily=river_discharge&past_days=30&forecast_days=4".format(java.util.Locale.US, p.lat, p.lon))))

    /** Only told when much more water is coming than in the last month. A trickle that doubles is no news. */
    fun parseRiver(j: JSONObject): Rise? {
        val d = j.optJSONObject("daily") ?: return null
        val q = d.optJSONArray("river_discharge") ?: return null
        val t = d.getJSONArray("time")
        val v = (0 until q.length()).map { q.optDouble(it, 0.0).let { x -> if (x.isNaN()) 0.0 else x } }
        if (v.size < 20) return null
        val past = v.dropLast(4).sorted(); val usual = past[past.size / 2]
        val i = (v.size - 4 until v.size).maxByOrNull { v[it] }!!
        if (v[i] < 5 || v[i] < usual * 3) return null
        return Rise(if (usual > .1) v[i] / usual else 99.0, t.getString(i))
    }
}

/** Street photos that people gave to Mapillary (CC BY-SA). Needs a free token of your own. */
object Street {
    private const val API = "https://graph.mapillary.com"
    private const val FIELDS = "id,captured_at,compass_angle,is_pano,sequence,creator,thumb_1024_url,thumb_2048_url,computed_geometry,geometry"
    fun tiles(token: String) = "https://tiles.mapillary.com/maps/vtp/mly1_computed_public/2/{z}/{x}/{y}?access_token=" + Http.q(token)

    class Shot(val id: String, val at: LL, val time: Long, val angle: Double, val round: Boolean, val sequence: String, val by: String, val url: String)

    fun parse(j: JSONObject): Shot? {
        val g = (j.optJSONObject("computed_geometry") ?: j.optJSONObject("geometry"))?.optJSONArray("coordinates") ?: return null
        val round = j.optBoolean("is_pano")
        val url = (if (round) j.str("thumb_2048_url").ifEmpty { j.str("thumb_1024_url") } else j.str("thumb_1024_url")).ifEmpty { return null }
        return Shot(j.str("id"), LL(g.getDouble(1), g.getDouble(0)), j.optLong("captured_at"), j.optDouble("compass_angle", 0.0), round, j.str("sequence"), j.optJSONObject("creator")?.str("username") ?: "", url)
    }

    /** The best photo within [m] metres: near, and not too old. */
    fun near(p: LL, token: String, m: Double = 80.0): Shot? {
        val a = m / 110_574; val o = m / (111_320 * Math.cos(Math.toRadians(p.lat)))
        val j = JSONObject(Http.text("$API/images?access_token=${Http.q(token)}&fields=$FIELDS&limit=60&bbox=" + "%.6f,%.6f,%.6f,%.6f".format(java.util.Locale.US, p.lon - o, p.lat - a, p.lon + o, p.lat + a)))
        return best((j.optJSONArray("data") ?: JSONArray()).objects().mapNotNull(::parse), p)
    }
    fun best(l: List<Shot>, p: LL): Shot? { val new = l.maxOfOrNull { it.time } ?: return null; return l.minByOrNull { Geo.meters(it.at, p) + (new - it.time) / 86_400_000.0 / 365 * 12 } }

    fun shot(id: String, token: String): Shot? = parse(JSONObject(Http.text("$API/$id?access_token=${Http.q(token)}&fields=$FIELDS")))
    /** The photos of one drive or walk, in order. */
    fun ids(sequence: String, token: String): List<String> = (JSONObject(Http.text("$API/image_ids?access_token=${Http.q(token)}&sequence_id=${Http.q(sequence)}")).optJSONArray("data") ?: JSONArray()).objects().map { it.str("id") }
}
