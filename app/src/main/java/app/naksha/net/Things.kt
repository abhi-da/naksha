package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** What there is to do around here: the free travel guide Wikivoyage, places with an article in Wikipedia, and the map. */
object Things {
    enum class Kind(val label: String) { SIGHT("Sights"), OUT("Outdoors"), CULTURE("Culture"), FUN("Fun and shops"), FOOD("Food and drink") }
    class Thing(val name: String, val at: LL, val kind: Kind, val text: String, val source: String, val page: String, val hours: String = "", val price: String = "", val how: String = "", val address: String = "", val web: String = "", val phone: String = "", val pic: String = "", val data: String = "", val osm: Place? = null) {
        val inside get() = INSIDE.containsMatchIn(name + " " + text.take(160))
        fun json(): JSONObject = JSONObject().put("n", name).put("y", at.lat).put("x", at.lon).put("k", kind.name).put("t", text).put("s", source).put("p", page).put("h", hours).put("c", price).put("w", how).put("a", address).put("u", web).put("f", phone).put("i", pic).put("d", data).also { j -> osm?.let { j.put("o", it.json()) } }
        companion object { fun of(j: JSONObject) = Thing(j.str("n"), LL(j.getDouble("y"), j.getDouble("x")), Kind.valueOf(j.str("k")), j.str("t"), j.str("s"), j.str("p"), j.str("h"), j.str("c"), j.str("w"), j.str("a"), j.str("u"), j.str("f"), j.str("i"), j.str("d"), j.optJSONObject("o")?.let(Place::of)) }
    }
    private val INSIDE = Regex("(?i)\\b(museum|gallery|mall|cinema|theatre|theater|auditorium|aquarium|planetarium|multiplex|bowling|library|shopping cent)")
    private val OUT = Regex("(?i)\\b(beach|park|garden|udyan|lake|hill|viewpoint|forest|island|waterfall|falls|sanctuary|zoo|trek|valley|river|dam|ghat|promenade|peak|nature|creek|hot spring|mangrove)")
    private val CULTURE = Regex("(?i)\\b(museum|temple|mandir|church|mosque|masjid|dargah|cave|gallery|palace|theatre|theater|auditorium|cathedral|basilica|synagogue|gurdwara|monastery|pagoda|stupa|shrine|tomb|mausoleum|heritage|opera|cultural)")
    private val FUN = Regex("(?i)\\b(amusement|water park|theme park|mall|cinema|multiplex|bowling|arcade|market|bazaar|stadium|go-?kart|club|film city)")
    fun sort(s: String, d: Kind) = if (FUN.containsMatchIn(s)) Kind.FUN else if (CULTURE.containsMatchIn(s)) Kind.CULTURE else if (OUT.containsMatchIn(s)) Kind.OUT else d

    // Wikivoyage ----------------------------------------------------------------------------------------------------------

    private const val GUIDE = "https://en.wikivoyage.org/w/api.php?format=json&action=query"
    private const val WIKI = "https://en.wikipedia.org/w/api.php?format=json&action=query"
    private fun c(p: LL) = "%.4f%%7C%.4f".format(Locale.US, p.lat, p.lon)

    fun guide(p: LL): List<Thing> {
        val near = (JSONObject(Http.text("$GUIDE&list=geosearch&gscoord=${c(p)}&gsradius=10000&gslimit=12")).optJSONObject("query")?.optJSONArray("geosearch") ?: JSONArray()).objects().map { it.str("title") }.filter { !it.contains("Airport") }.take(4)
        // The page of the city itself is often further off than its parts.
        val titles = (near + near.filter { '/' in it }.map { it.substringBefore('/') }).distinct().take(5)
        if (titles.isEmpty()) return emptyList()
        val j = JSONObject(Http.text("$GUIDE&prop=revisions&rvprop=content&rvslots=main&titles=" + titles.joinToString("%7C") { Http.q(it) }))
        val pages = j.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        return pages.keys().asSequence().map { pages.getJSONObject(it) }.toList().flatMap { g -> val text = g.optJSONArray("revisions")?.optJSONObject(0)?.optJSONObject("slots")?.optJSONObject("main")?.str("*") ?: ""; listings(text, g.str("title")) }
    }

    /** The entries of a guide that have a place on the map. */
    fun listings(w: String, title: String): List<Thing> {
        val out = ArrayList<Thing>()
        for (m in Regex("\\{\\{\\s*(see|do|buy|eat|drink)\\s*\\|", RegexOption.IGNORE_CASE).findAll(w)) {
            val end = close(w, m.range.first) ?: continue
            val f = fields(w.substring(m.range.last + 1, end - 2))
            val at = LL(f["lat"]?.trim()?.toDoubleOrNull() ?: continue, f["long"]?.trim()?.toDoubleOrNull() ?: continue)
            val name = plain(f["name"] ?: "")
            if (name.isEmpty() || !at.ok()) continue
            val text = plain(f["content"] ?: "")
            val k = when (m.groupValues[1].lowercase()) { "eat", "drink" -> Kind.FOOD; "buy" -> Kind.FUN; "do" -> sort(name, Kind.OUT); else -> sort(name, Kind.SIGHT) }
            out += Thing(name, at, k, text, "Wikivoyage", "https://en.wikivoyage.org/wiki/" + Http.q(title.replace(' ', '_')).replace("%2F", "/"), plain(f["hours"] ?: ""), plain(f["price"] ?: ""), plain(f["directions"] ?: ""), plain(f["address"] ?: ""), (f["url"] ?: "").trim().takeIf { it.startsWith("http") } ?: "", plain(f["phone"] ?: "").substringBefore(','), data = (f["wikidata"] ?: "").trim())
        }
        return out
    }

    /** Where the brackets that open at [from] close. */
    private fun close(s: String, from: Int): Int? {
        var deep = 0
        var i = from
        while (i < s.length - 1) { if (s[i] == '{' && s[i + 1] == '{') { deep++; i += 2 } else if (s[i] == '}' && s[i + 1] == '}') { deep--; i += 2; if (deep == 0) return i } else i++; if (i - from > 12_000) return null }
        return null
    }

    private fun fields(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        var a = 0
        var deep = 0
        fun add(b: Int) { val x = s.substring(a, b); val e = x.indexOf('='); if (e > 0) out[x.substring(0, e).trim().lowercase()] = x.substring(e + 1).trim() }
        for (i in s.indices) when (s[i]) { '{', '[' -> deep++; '}', ']' -> deep--; '|' -> if (deep <= 0) { add(i); a = i + 1 } }
        add(s.length)
        return out
    }

    fun plain(s: String): String {
        var t = s.replace(Regex("(?s)<!--.*?-->"), "").replace(Regex("(?s)<ref.*?(/>|</ref>)"), "")
        t = t.replace(Regex("\\{\\{(?:station|rint|marker|lang)\\|([^|{}]*)(?:\\|[^{}]*)?\\}\\}", RegexOption.IGNORE_CASE), "$1").replace(Regex("\\{\\{[^{}]*\\}\\}"), "")
        t = t.replace(Regex("\\[\\[(?:File|Image):[^\\]]*\\]\\]", RegexOption.IGNORE_CASE), "").replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)\\]\\]"), "$1").replace(Regex("\\[https?://\\S+\\s+([^\\]]*)\\]"), "$1").replace(Regex("\\[https?://\\S+\\]"), "")
        return t.replace(Regex("<[^>]+>"), " ").replace("'''", "").replace("''", "").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
    }

    // Wikipedia -----------------------------------------------------------------------------------------------------------

    /** An article is about something to visit if its short description says so. */
    private val VISIT = Regex("(?i)\\b(temple|fort|fortress|museum|park|garden|lake|beach|caves?|monument|memorial|church|mosque|cathedral|basilica|shrine|dargah|gurdwara|synagogue|pagoda|theatre|theater|zoo|aquarium|palace|viewpoint|hill|waterfall|sanctuary|reserve|forest|promenade|landmark|lighthouse|stadium|market|heritage|tomb|mausoleum|gallery|planetarium|film studio complex|amusement|stepwell|bridge|pier|gateway|dam)\\b")
    private val NOT = Regex("(?i)\\b(constituency|station|school|college|company|neighbou?rhood|suburb|village|shootout|attack|crash|line|road|highway|hospital|platform|institute|university|hotel|proposed|demolished|former cinema)\\b")

    fun wiki(p: LL): List<Thing> = parseWiki(JSONObject(Http.text("$WIKI&generator=geosearch&ggscoord=${c(p)}&ggsradius=10000&ggslimit=50&prop=description%7Cpageimages%7Ccoordinates%7Cpageprops%7Cextracts&ppprop=wikibase_item&colimit=50&pithumbsize=480&pilimit=50&exintro=1&explaintext=1&exsentences=2&exlimit=20")))
    fun parseWiki(j: JSONObject): List<Thing> {
        val pages = j.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        return pages.keys().asSequence().map { pages.getJSONObject(it) }.mapNotNull { x ->
            val d = x.str("description")
            val n = x.str("title")
            val at = x.optJSONArray("coordinates")?.optJSONObject(0)?.let { LL(it.getDouble("lat"), it.getDouble("lon")) } ?: return@mapNotNull null
            if (!VISIT.containsMatchIn("$d $n") || NOT.containsMatchIn(d) || Regex("(?i)\\bstation\\b").containsMatchIn(n)) return@mapNotNull null
            val pic = x.optJSONObject("thumbnail")?.str("source")?.takeIf { it.startsWith("https://") && !Regex("(?i)(logo|map|\\.svg)").containsMatchIn(it.substringBefore('?')) } ?: ""
            Thing(n.replace(Regex(", [A-Z][a-z]+$"), ""), at, sort("$n $d", Kind.SIGHT), x.str("extract").replace(Regex("\\s+"), " ").trim().ifEmpty { d }, "Wikipedia", "https://en.wikipedia.org/wiki/" + Http.q(n.replace(' ', '_')), pic = pic, data = x.optJSONObject("pageprops")?.str("wikibase_item") ?: "")
        }.toList()
    }

    // All together --------------------------------------------------------------------------------------------------------

    /** Sights of the map: from the tiles at once, and from the big server if it answers soon. */
    fun map(p: LL): List<Thing> {
        val d = .045
        val b = Box(p.lat - d, p.lon - d, p.lat + d, p.lon + d)
        val full = try {
            val a = "(%.4f,%.4f,%.4f,%.4f)".format(Locale.US, b.south, b.west, b.north, b.east)
            Services.overpassPlaces(Services.over("[out:json][timeout:12];(nwr[tourism~\"^(attraction|museum|gallery|viewpoint|zoo|theme_park|aquarium)$\"][name]$a;nwr[historic~\"^(monument|fort|castle|ruins|memorial)$\"][name][wikidata]$a;nwr[natural=beach][name]$a;nwr[leisure~\"^(park|garden|nature_reserve|water_park)$\"][name][wikidata]$a;nwr[amenity~\"^(theatre|arts_centre|planetarium)$\"][name]$a;);out center tags 80;", 12000))
        } catch (e: IOException) { Around.mapped("sight", b, 9) }
        return full.map { x -> Thing(x.name, x.at, when (x.kind) { "museum", "gallery", "theatre", "arts_centre", "planetarium" -> Kind.CULTURE; "viewpoint", "zoo", "beach", "park", "garden", "nature_reserve" -> Kind.OUT; "theme_park", "water_park" -> Kind.FUN; else -> sort(x.name, Kind.SIGHT) }, "", "OpenStreetMap", "", x.tags["opening_hours"] ?: "", if (x.tags["fee"] == "no") "Free" else "", address = x.address, web = x.tags["website"] ?: "", phone = x.tags["phone"] ?: "", data = x.tags["wikidata"] ?: "", osm = x) }
    }

    /** One entry for each place. The guide has the best words, Wikipedia the picture, the map the hours. */
    fun join(guide: List<Thing>, wiki: List<Thing>, map: List<Thing>): List<Thing> {
        val out = ArrayList<Thing>()
        fun place(t: Thing) = Place(t.name, t.at)
        for (t in guide + wiki + map) {
            val i = out.indexOfFirst { o -> o.data.isNotEmpty() && o.data == t.data && Geo.meters(o.at, t.at) < 5000 || Geo.meters(o.at, t.at) < 700 && Around.same(place(o), Place(t.name, LL(o.at.lat, o.at.lon))) }
            if (i < 0) { out += t; continue }
            val o = out[i]
            out[i] = Thing(o.name, o.at, o.kind, o.text.ifEmpty { t.text }, if (o.text.isEmpty() && t.text.isNotEmpty()) t.source else o.source, if (o.text.isEmpty() && t.text.isNotEmpty()) t.page else o.page.ifEmpty { t.page }, o.hours.ifEmpty { t.hours }, o.price.ifEmpty { t.price }, o.how, o.address.ifEmpty { t.address }, o.web.ifEmpty { t.web }, o.phone.ifEmpty { t.phone }, o.pic.ifEmpty { t.pic }, o.data.ifEmpty { t.data }, o.osm ?: t.osm)
        }
        return out
    }

    /** What suits the moment. [rain]: likely within three hours. [sun]: minutes until sunset, negative after it. */
    fun rank(l: List<Thing>, me: LL, rain: Boolean, sun: Int): List<Thing> {
        fun score(t: Thing): Double {
            var s = Math.sqrt(Geo.meters(me, t.at) / 1000) * 2.2
            s -= if (t.source == "Wikivoyage") 3.0 else if (t.source == "Wikipedia") 1.6 else 0.0
            if (t.text.length > 120) s -= 1.0
            if (t.pic.isNotEmpty()) s -= .8
            if (rain) s += if (t.inside) -3.0 else if (t.kind == Kind.OUT) 4.0 else 0.0
            else if (sun in 0..150 && Regex("(?i)beach|viewpoint|promenade|fort|lake|hill").containsMatchIn(t.name)) s -= 2.5
            else if (sun < -20) s += if (t.kind == Kind.OUT) 4.0 else if (t.kind == Kind.FUN || t.kind == Kind.FOOD) -1.5 else 0.0
            return s
        }
        return l.sortedBy(::score)
    }

    /** Minutes of the day when the sun sets, and rises, by the clock of the phone. */
    fun sun(p: LL, day: java.util.Calendar): Pair<Int, Int> {
        val n = day.get(java.util.Calendar.DAY_OF_YEAR)
        val b = 2 * Math.PI * (n - 81) / 364.0
        val eq = 9.87 * Math.sin(2 * b) - 7.53 * Math.cos(b) - 1.5 * Math.sin(b)
        val dec = Math.toRadians(23.45 * Math.sin(2 * Math.PI * (284 + n) / 365.0))
        val x = (Math.sin(Math.toRadians(-.833)) - Math.sin(Math.toRadians(p.lat)) * Math.sin(dec)) / (Math.cos(Math.toRadians(p.lat)) * Math.cos(dec))
        val h = if (x <= -1) 720.0 else if (x >= 1) 0.0 else Math.toDegrees(Math.acos(x)) * 4
        val zone = (day.get(java.util.Calendar.ZONE_OFFSET) + day.get(java.util.Calendar.DST_OFFSET)) / 60_000
        val noon = 720 - 4 * p.lon - eq + zone
        return Math.floorMod((noon + h).toInt(), 1440) to Math.floorMod((noon - h).toInt(), 1440)
    }
}
