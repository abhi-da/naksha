package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** Treks from OpenStreetMap: marked and named trails, and the forts and peaks people walk to. */
object Trails {
    /** A trail in a list. [ids] are its pieces in OpenStreetMap, such as R123 or W5. */
    class Hit(val ids: List<String>, val name: String, val box: Box, val tags: Map<String, String>) {
        val at get() = LL((box.south + box.north) / 2, (box.west + box.east) / 2)
        /** From one corner to the other: the real way is longer. */
        val across get() = Geo.meters(LL(box.south, box.west), LL(box.north, box.east))
        fun meters(p: LL) = if (p in box) 0.0 else Geo.meters(p, LL(p.lat.coerceIn(box.south, box.north), p.lon.coerceIn(box.west, box.east)))
        fun json(): JSONObject = JSONObject().put("ids", JSONArray(ids)).put("name", name).put("box", JSONArray(listOf(box.south, box.west, box.north, box.east))).put("tags", JSONObject(tags))
        companion object { fun of(j: JSONObject): Hit { val b = j.getJSONArray("box"); val i = j.getJSONArray("ids"); return Hit((0 until i.length()).map { i.getString(it) }, j.str("name"), Box(b.getDouble(0), b.getDouble(1), b.getDouble(2), b.getDouble(3)), j.getJSONObject("tags").strings()) } }
    }
    class Found(val trails: List<Hit>, val tops: List<Place>) {
        fun json(): String = JSONObject().put("trails", JSONArray(trails.map { it.json() })).put("tops", JSONArray(tops.map { it.json() })).toString()
        companion object { fun of(s: String): Found { val j = JSONObject(s); return Found(j.getJSONArray("trails").objects().map(Hit::of), j.getJSONArray("tops").objects().map(Place::of)) } }
    }

    private fun b(x: Box) = "(%.4f,%.4f,%.4f,%.4f)".format(Locale.US, x.south, x.west, x.north, x.east)

    fun around(box: Box): Found = parse(Services.over(
        "[out:json][timeout:22];relation[type=route][route~\"^(hiking|foot|walking)$\"][name]${b(box)};out tags bb 120;" +
        "way[highway~\"^(path|track|steps|bridleway)$\"][name]${b(box)};out tags bb 250;" +
        "(nwr[historic~\"^(fort|castle)$\"][name]${b(box)};node[natural=peak][name]${b(box)};);out tags center 150;"))

    private val STREET = Regex("(?i)\\b(road|marg|lane|street|galli|gully|bridge|nagar|society|colony|highway|chowk)\\b")
    private fun name(t: Map<String, String>) = t["name:en"]?.ifEmpty { null } ?: t["name"] ?: ""

    fun parse(j: JSONObject): Found {
        val e = (j.optJSONArray("elements") ?: JSONArray()).objects()
        val hits = ArrayList<Hit>(); val ways = ArrayList<Hit>(); val tops = ArrayList<Place>()
        for (x in e) {
            val t = x.optJSONObject("tags")?.strings() ?: continue
            val n = name(t)
            if (n.isEmpty()) continue
            val o = x.optJSONObject("bounds")
            val id = x.str("type").take(1).uppercase() + x.optLong("id")
            if (o != null && (x.str("type") == "relation" || t.containsKey("highway"))) {
                val h = Hit(listOf(id), n, Box(o.getDouble("minlat"), o.getDouble("minlon"), o.getDouble("maxlat"), o.getDouble("maxlon")), t)
                if (x.str("type") == "relation") hits += h else if (t["bridge"] != "yes" && t["waterway"] == null && !STREET.containsMatchIn(n)) ways += h
            } else {
                val c = x.optJSONObject("center") ?: x
                if (!c.has("lat")) continue
                tops += Place(n, LL(c.getDouble("lat"), c.getDouble("lon")), if (t["natural"] == "peak" && t["historic"] == null) "peak" else "fort", t["ele"]?.toDoubleOrNull()?.let { "${it.toInt()} m high" } ?: "", osm = id)
            }
        }
        // A path is drawn in many pieces that share a name.
        for ((_, all) in ways.groupBy { it.name.lowercase() }) {
            val left = all.toMutableList()
            while (left.isNotEmpty()) {
                val g = mutableListOf(left.removeAt(0))
                while (true) { val k = left.firstOrNull { w -> g.any { near(it.box, w.box) } } ?: break; left.remove(k); g += k }
                val b = Box(g.minOf { it.box.south }, g.minOf { it.box.west }, g.maxOf { it.box.north }, g.maxOf { it.box.east })
                val h = Hit(g.flatMap { it.ids }, g[0].name, b, g[0].tags)
                // Short bits are garden paths and stairs, unless somebody called them a trek.
                if (h.across > 500 || Regex("(?i)trek|trail|वाट").containsMatchIn(h.name + (h.tags["name"] ?: ""))) hits += h
            }
        }
        // The same hill is often there twice: as a peak and as the fort on it.
        val seen = ArrayList<Place>()
        for (p in tops.sortedBy { if (it.kind == "fort") 0 else 1 }) {
            val twin = seen.indexOfFirst { Geo.meters(it.at, p.at) < 700 && alike(it.name, p.name) }
            if (twin < 0) seen += p else if (seen[twin].address.isEmpty() && p.address.isNotEmpty()) seen[twin] = seen[twin].copy(address = p.address)
        }
        return Found(hits, seen)
    }

    private fun near(a: Box, b: Box): Boolean { val m = .004; return a.south - m < b.north && b.south - m < a.north && a.west - m < b.east && b.west - m < a.east }
    private fun key(s: String) = s.lowercase().filter { it.isLetter() }.take(3)
    private fun alike(a: String, b: String) = key(a) == key(b)

    /** The whole trail with its way. A very long one has stages instead, which are trails of their own. */
    class Whole(val trail: Trail, val stages: List<Hit>)
    fun whole(ids: List<String>, name: String): Whole {
        val r = ids.filter { it[0] == 'R' }.map { it.drop(1) }; val w = ids.filter { it[0] == 'W' }.map { it.drop(1) }
        val q = "[out:json][timeout:25];" + (if (r.isNotEmpty()) "relation(id:${r.joinToString(",")});out geom;rel(r);out tags bb;" else "") + (if (w.isNotEmpty()) "way(id:${w.joinToString(",")});out geom;" else "")
        return parseWhole(Services.over(q), ids, name)
    }

    fun parseWhole(j: JSONObject, ids: List<String>, name: String): Whole {
        val e = (j.optJSONArray("elements") ?: JSONArray()).objects()
        fun line(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { i -> a!!.optJSONObject(i)?.let { p -> LL(p.getDouble("lat"), p.getDouble("lon")) } }
        val parts = ArrayList<List<LL>>()
        var tags = emptyMap<String, String>()
        val stages = ArrayList<Hit>(); val order = ArrayList<String>()
        for (x in e) {
            val id = x.str("type").take(1).uppercase() + x.optLong("id")
            val t = x.optJSONObject("tags")?.strings() ?: emptyMap()
            if (id !in ids) { x.optJSONObject("bounds")?.let { o -> stages += Hit(listOf(id), name(t).ifEmpty { "Stage" }, Box(o.getDouble("minlat"), o.getDouble("minlon"), o.getDouble("maxlat"), o.getDouble("maxlon")), t) }; continue }
            if (tags.isEmpty()) tags = t
            if (x.str("type") == "way") parts += line(x.optJSONArray("geometry"))
            else for (m in (x.optJSONArray("members") ?: JSONArray()).objects()) {
                if (m.str("type") == "relation") order += "R" + m.optLong("ref")
                // Side trips and other approaches are not the way itself.
                else if (m.str("type") == "way" && m.str("role") !in setOf("alternative", "alternate", "excursion", "approach", "connection")) parts += line(m.optJSONArray("geometry"))
            }
        }
        return Whole(Trail(ids.joinToString(","), name, Trail.join(parts), tags), stages.sortedBy { s -> order.indexOf(s.ids[0]) })
    }

    /** Villages and car parks from which one could walk to a place, the nearest first. */
    fun bases(p: LL): List<Place> {
        val c = "%.5f,%.5f".format(Locale.US, p.lat, p.lon)
        return parseBases(Services.over("[out:json][timeout:18];(node[place~\"^(village|hamlet|town|isolated_dwelling)$\"][name](around:7000,$c);nwr[amenity=parking](around:5000,$c););out tags center 60;"), p)
    }
    fun parseBases(j: JSONObject, p: LL): List<Place> = (j.optJSONArray("elements") ?: JSONArray()).objects().mapNotNull { x ->
        val t = x.optJSONObject("tags")?.strings() ?: return@mapNotNull null
        val c = x.optJSONObject("center") ?: x
        if (!c.has("lat")) return@mapNotNull null
        val park = t["amenity"] == "parking"
        Place(name(t).ifEmpty { if (park) "Car park" else return@mapNotNull null }, LL(c.getDouble("lat"), c.getDouble("lon")), if (park) "parking" else "village")
    }.sortedBy { Geo.meters(it.at, p) }.distinctBy { it.name }.take(8)

    /** What the map says about the way, in words. */
    fun facts(t: Map<String, String>): List<String> = listOfNotNull(
        when (t["sac_scale"]) { "hiking" -> "Easy walking path"; "mountain_hiking" -> "Mountain path, steep in places"; "demanding_mountain_hiking" -> "Demanding: exposed parts, good shoes needed"; "alpine_hiking", "demanding_alpine_hiking", "difficult_alpine_hiking" -> "Climbing with hands, danger of falling"; else -> null },
        when (t["trail_visibility"]) { "bad", "horrible", "no" -> "The path is hard to see"; "intermediate" -> "The path is not always clear"; else -> null },
        t["surface"]?.ifEmpty { null }?.let { "Surface: " + it.replace('_', ' ') },
        t["step_count"]?.ifEmpty { null }?.let { "$it steps" },
        t["operator"]?.ifEmpty { null }?.let { "Kept by $it" },
        t["description"]?.ifEmpty { null }?.take(300))
}
