package app.naksha.net

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.math.cos

/**
 * Places close by, without waiting for a busy server. OpenStreetMap's own are read out of the map tiles. More come from
 * Overture Maps, an open list of places from Meta, Microsoft, Foursquare and others.
 */
object Around {
    /** Where things are kept on the phone. */
    interface Shelf { fun get(k: String): ByteArray?; fun put(k: String, v: ByteArray); fun tile(x: Int, y: Int): ByteArray? }

    @Volatile var shelf: Shelf? = null
    /** Whether Overture may be asked. */
    @Volatile var wide = true
    const val Z = 14

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "around").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }

    /** Does the same for several tiles at once. What fails is left out, unless everything fails. */
    private fun <T> each(tiles: List<Pair<Int, Int>>, work: (Int, Int) -> List<T>): List<T> {
        val f: List<Future<List<T>>> = tiles.map { (x, y) -> pool.submit(Callable { work(x, y) }) }
        val out = ArrayList<T>()
        var bad: IOException? = null
        var good = 0
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(25)
        for (x in f) try { out += x.get(maxOf(1, end - System.nanoTime()), TimeUnit.NANOSECONDS); good++ }
        catch (e: java.util.concurrent.ExecutionException) { bad = e.cause as? IOException ?: IOException(e.cause?.message ?: "unreadable", e.cause) }
        catch (e: java.util.concurrent.TimeoutException) { x.cancel(true); if (bad == null) bad = java.net.SocketTimeoutException("slow") }
        if (good == 0) bad?.let { throw it }
        return out
    }

    /** The tiles an area touches, those closest to its middle first. */
    fun tiles(b: Box, most: Int): List<Pair<Int, Int>> {
        val m = b.center
        val n = 1 shl Z
        val fx = (m.lon + 180) / 360 * n
        val r = Math.toRadians(m.lat)
        val fy = (1 - Math.log(Math.tan(r) + 1 / cos(r)) / Math.PI) / 2 * n
        val all = (Geo.tileX(b.west, Z)..Geo.tileX(b.east, Z)).flatMap { x -> (Geo.tileY(b.north, Z)..Geo.tileY(b.south, Z)).map { y -> x to y } }
        return all.sortedBy { (x, y) -> maxOf(0.0, x - fx, fx - x - 1).let { it * it } + maxOf(0.0, y - fy, fy - y - 1).let { it * it } }.take(most)
    }

    private class Few<V>(private val most: Int) : LinkedHashMap<String, V>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, V>) = size > most }

    // OpenStreetMap, from the map tiles ------------------------------------------------------------------------------------

    private val mapped = Few<List<Mvt.Spot>>(24)
    fun clear() { synchronized(mapped) { mapped.clear() }; synchronized(open) { open.clear() }; book = null; synchronized(leaves) { leaves.clear() } }

    /** The map has just fetched this tile itself, so it need not be fetched twice. */
    fun saw(x: Int, y: Int, data: ByteArray) { try { val v = spots(data, x, y); synchronized(mapped) { mapped["$x/$y"] = v } } catch (e: RuntimeException) { /* the map will say what is wrong with it */ } }
    private fun spots(data: ByteArray, x: Int, y: Int) = Mvt.spots(Http.gunzip(data), Z, x, y, "poi").filter { k -> KINDS.any { (k.tags["class"] ?: "") in it.value || (k.tags["subclass"] ?: "") in it.value } }

    private fun poi(x: Int, y: Int): List<Mvt.Spot> {
        val k = "$x/$y"
        synchronized(mapped) { mapped[k] }?.let { return it }
        val raw = shelf?.tile(x, y) ?: run {
            fun ask(meta: ByteArray): ByteArray? {
                val u = JSONObject(String(meta)).getJSONArray("tiles").getString(0).replace("{z}", "$Z").replace("{x}", "$x").replace("{y}", "$y")
                return Http.bytes(u)
            }
            val old = shelf?.get(PLANET)
            fun fresh() = Http.bytes(PLANET).also { shelf?.put(PLANET, it) }
            try { ask(old ?: fresh()) } catch (e: HttpError) { if (old == null) throw e; ask(fresh()) }
        } ?: return emptyList()
        val v = if (raw.isEmpty()) emptyList() else try { spots(raw, x, y) } catch (e: RuntimeException) { throw IOException("unreadable tile", e) }
        synchronized(mapped) { mapped[k] = v }
        return v
    }

    /** What the kinds of the search buttons are called in the tiles. */
    private val KINDS = mapOf(
        "food" to setOf("restaurant", "fast_food", "food_court"), "cafe" to setOf("cafe", "coffee"), "fuel" to setOf("fuel"), "atm" to setOf("atm"), "pharmacy" to setOf("pharmacy", "chemist"),
        "shop" to setOf("supermarket", "convenience", "greengrocer", "grocery"), "station" to setOf("station", "halt", "subway"), "bus" to setOf("bus_stop"), "hospital" to setOf("hospital", "clinic", "doctors"),
        "parking" to setOf("parking"), "toilet" to setOf("toilets"), "hotel" to setOf("hotel", "guest_house", "hostel"), "sight" to setOf("attraction", "museum", "gallery", "viewpoint", "zoo", "monument", "fort", "castle", "ruins"),
        "charge" to setOf("charging_station"), "mall" to setOf("mall", "department_store"), "temple" to setOf("place_of_worship"), "park" to setOf("park", "garden", "nature_reserve"), "cinema" to setOf("cinema", "theatre"),
        "gym" to setOf("fitness_centre", "sports_centre"), "salon" to setOf("hairdresser", "beauty"), "bakery" to setOf("bakery", "confectionery", "pastry", "sweets", "ice_cream"), "bar" to setOf("bar", "pub"), "post" to setOf("post_office"), "police" to setOf("police"),
    )
    private val BARE = setOf("atm", "toilets", "parking", "fuel", "charging_station")

    fun mapped(id: String, area: Box, most: Int = 6): List<Place> = mapped(id, tiles(area, most)).filter { it.at in area }

    fun mapped(id: String, tiles: List<Pair<Int, Int>>): List<Place> {
        val want = KINDS[id] ?: return emptyList()
        return each(tiles) { x, y -> poi(x, y) }.mapNotNull { s ->
            val sub = s.tags["subclass"] ?: ""
            val kind = if (sub in want) sub else (s.tags["class"] ?: "").takeIf { it in want && (it == "place_of_worship" || sub.isEmpty()) } ?: return@mapNotNull null
            val name = sequenceOf("name:en", "name_en", "name:latin", "name").mapNotNull { s.tags[it] }.firstOrNull { it.isNotBlank() } ?: if (kind in BARE) Kinds.name(kind) else return@mapNotNull null
            Place(name, s.at, kind, osm = Mvt.osm(s.id))
        }.distinctBy { it.key }
    }

    // Overture Maps --------------------------------------------------------------------------------------------------------
    //
    // One file of about 20 GB holds the places of the world. Only the few hundred kilobytes that belong to a tile are
    // read out of it. What a tile holds is then kept on the phone in a short form.

    const val PLANET = "https://tiles.openfreemap.org/planet"
    const val HOUSE = "https://overturemaps-extras-us-west-2.s3.us-west-2.amazonaws.com/"
    private const val MONTH = 30L * 86400_000

    class Entry(val id: Long, val run: Long, val length: Int, val offset: Long)
    class Book(val url: String, val root: List<Entry>, val leaf: Long, val data: Long)

    @Volatile private var book: Book? = null
    private val leaves = Few<List<Entry>>(8)
    private val open = Few<List<Place>>(16)

    /** The number of a tile along the curve that runs through all tiles. */
    fun number(z: Int, x: Int, y: Int): Long {
        var a = 0L
        for (i in 0 until z) a += 1L shl (2 * i)
        var u = x
        var v = y
        var s = 1 shl (z - 1)
        while (s > 0) {
            val rx = if (u and s > 0) 1 else 0
            val ry = if (v and s > 0) 1 else 0
            a += s.toLong() * s * ((3 * rx) xor ry)
            if (ry == 0) { if (rx == 1) { u = s - 1 - (u and (s - 1)); v = s - 1 - (v and (s - 1)) } else { u = u and (s - 1); v = v and (s - 1) }; val t = u; u = v; v = t }
            else { u = u and (s - 1); v = v and (s - 1) }
            s = s shr 1
        }
        return a
    }

    fun directory(b: ByteArray): List<Entry> {
        var p = 0
        fun v(): Long { var r = 0L; var s = 0; while (true) { val x = b[p++].toInt(); r = r or ((x and 127).toLong() shl s); if (x >= 0) return r; s += 7 } }
        val n = v().toInt()
        if (n < 0 || n > b.size) throw IOException("damaged list")
        val id = LongArray(n); var last = 0L
        for (i in 0 until n) { last += v(); id[i] = last }
        val run = LongArray(n) { v() }
        val len = LongArray(n) { v() }
        val off = LongArray(n)
        for (i in 0 until n) { val o = v(); off[i] = if (o == 0L && i > 0) off[i - 1] + len[i - 1] else o - 1 }
        return List(n) { Entry(id[it], run[it], len[it].toInt(), off[it]) }
    }

    /** The entry that holds a tile, or the list in which to look on. */
    fun find(l: List<Entry>, id: Long): Entry? {
        var a = 0
        var b = l.size - 1
        while (a <= b) { val m = (a + b) ushr 1; if (l[m].id <= id) a = m + 1 else b = m - 1 }
        val e = l.getOrNull(b) ?: return null
        return e.takeIf { it.run == 0L || id - it.id < it.run }
    }

    fun newest(xml: String): String? = Regex("tiles/(\\d{4}-\\d\\d-\\d\\d\\.\\d+)/").findAll(xml).map { it.groupValues[1] }.maxOrNull()

    /** Opens the newest edition. Old ones are taken away after two months, so its name is asked again each week. */
    @Synchronized private fun book(again: Boolean = false): Book {
        book?.let { if (!again) return it }
        val now = System.currentTimeMillis()
        val note = shelf?.get("ov/edition")?.let { String(it).split(' ') }
        var name = note?.getOrNull(0)?.takeIf { !again && now - (note.getOrNull(1)?.toLongOrNull() ?: 0) in 0 until 7 * 86400_000L }
        if (name == null) {
            name = try { newest(Http.text("$HOUSE?list-type=2&prefix=tiles/&delimiter=/")) } catch (e: IOException) { note?.getOrNull(0) ?: throw e } ?: throw IOException("no edition")
            shelf?.put("ov/edition", "$name $now".toByteArray())
        }
        val url = "${HOUSE}tiles/$name/places.pmtiles"
        val h = Http.part(url, 0, 16384)
        if (h.size < 127 || String(h, 0, 7, Charsets.US_ASCII) != "PMTiles" || h[7].toInt() != 3 || h[97].toInt() != 2) throw IOException("not a tile file")
        fun n(at: Int): Long { var r = 0L; for (i in 7 downTo 0) r = (r shl 8) or (h[at + i].toLong() and 255); return r }
        val from = n(8).toInt()
        val b = Book(url, directory(Http.gunzip(h.copyOfRange(from, from + n(16).toInt()))), n(40), n(56))
        book = b
        return b
    }

    private fun fetch(x: Int, y: Int): ByteArray? {
        fun get(b: Book): ByteArray? {
            val id = number(Z, x, y)
            var e = find(b.root, id) ?: return null
            var deep = 0
            while (e.run == 0L) {
                if (deep++ > 3) throw IOException("damaged list")
                val k = "${b.url}#${e.offset}"
                val l = synchronized(leaves) { leaves[k] } ?: directory(Http.gunzip(Http.part(b.url, b.leaf + e.offset, e.length))).also { v -> synchronized(leaves) { leaves[k] = v } }
                e = find(l, id) ?: return null
            }
            if (e.length > 12_000_000) throw IOException("too large")
            return Http.gunzip(Http.part(b.url, b.data + e.offset, e.length))
        }
        return try { get(book()) } catch (e: HttpError) { if (e.code != 403 && e.code != 404) throw e; synchronized(leaves) { leaves.clear() }; get(book(true)) }
    }

    /** All places Overture has in one tile. */
    private fun tile(x: Int, y: Int): List<Place> {
        val k = "ov/$x/$y"
        synchronized(open) { open[k] }?.let { return it }
        val kept = shelf?.get(k)?.let { try { read(Http.gunzip(it)) } catch (e: Exception) { null } }
        val v = if (kept != null && System.currentTimeMillis() - kept.first in 0 until MONTH) kept.second else try {
            (fetch(x, y)?.let { d -> try { Mvt.spots(d, Z, x, y, "place").mapNotNull(::place) } catch (e: RuntimeException) { throw IOException("unreadable tile", e) } } ?: emptyList()).also { l -> shelf?.put(k, write(System.currentTimeMillis(), l)) }
        } catch (e: IOException) { kept?.second ?: throw e }
        synchronized(open) { open[k] = v }
        return v
    }

    fun write(time: Long, l: List<Place>): ByteArray {
        val a = JSONArray().put(time)
        for (p in l) a.put(JSONArray(listOf(p.name, Math.round(p.at.lat * 1e6), Math.round(p.at.lon * 1e6), p.kind, p.address, p.tags["phone"] ?: "", p.tags["website"] ?: "", p.tags["is"] ?: "")))
        return ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(a.toString().toByteArray()) } }.toByteArray()
    }

    fun read(b: ByteArray): Pair<Long, List<Place>> {
        val a = JSONArray(String(b))
        return a.getLong(0) to (1 until a.length()).map { val p = a.getJSONArray(it); make(p.getString(0), LL(p.getLong(1) / 1e6, p.getLong(2) / 1e6), p.getString(3), p.getString(4), p.getString(5), p.getString(6), p.getString(7)) }
    }

    const val FROM = "overture"
    private fun make(name: String, at: LL, kind: String, address: String, phone: String, web: String, all: String) = Place(name, at, kind, address, tags = listOf("phone" to phone, "website" to web, "is" to all, "from" to FROM).filter { it.second.isNotEmpty() }.toMap())
    fun foreign(p: Place) = p.tags["from"] == FROM

    /** One Overture place. Those that are closed, or that may well not exist, are left out. */
    fun place(s: Mvt.Spot): Place? {
        val t = s.tags
        fun obj(k: String) = try { t[k]?.let { JSONObject(it) } } catch (e: org.json.JSONException) { null }
        fun arr(k: String) = try { t[k]?.let { JSONArray(it) } } catch (e: org.json.JSONException) { null }
        if ((t["confidence"]?.toDoubleOrNull() ?: .6) < .5 || t["operating_status"].orEmpty().contains("closed")) return null
        val name = obj("names").let { n -> n?.optJSONObject("common")?.str("en")?.ifEmpty { null } ?: t["@name"] ?: n?.str("primary") }?.replace(Regex("\\s+"), " ")?.trim()?.take(90) ?: return null
        if (name.length < 2 || name.none(Char::isLetterOrDigit)) return null
        val x = obj("taxonomy")
        fun words(k: String) = x?.optJSONArray(k)?.let { a -> (0 until a.length()).map(a::optString) } ?: emptyList()
        val all = LinkedHashSet(words("hierarchy") + listOfNotNull(x?.str("primary")?.ifEmpty { null }, t["basic_category"]?.ifEmpty { null }))
        // What it also is counts only where that is as good: a petrol pump with a cash machine.
        for (w in words("alternates")) if (w in ALSO) all += w
        val a = arr("addresses")?.optJSONObject(0)
        val where = listOf(a?.str("freeform") ?: "", a?.str("locality") ?: "").filter { it.isNotEmpty() }.let { l -> if (l.size == 2 && l[0].contains(l[1], true)) l.take(1) else l }.joinToString(", ").replace(Regex("\\s+"), " ").take(140)
        val web = arr("websites")?.optString(0).orEmpty().let { if (it.startsWith("http://") || it.startsWith("https://")) it.take(200) else "" }
        val ids = SAME.filter { (_, y, n) -> all.any { it in y } && all.none { it in n } }
        return make(name, s.at, ids.firstOrNull()?.let { KIND[it.first] } ?: x?.str("primary") ?: "", where, arr("phones")?.optString(0).orEmpty().take(24), web, ids.joinToString(" ") { it.first })
    }

    private val ALSO = setOf("atm", "ev_charging_station", "gas_station", "pharmacy", "public_restroom")
    /** Our kinds in Overture's words: any of the first set, none of the second. */
    private val SAME = listOf(
        Triple("atm", setOf("atm"), emptySet()), Triple("fuel", setOf("gas_station"), emptySet()), Triple("charge", setOf("ev_charging_station"), emptySet()),
        Triple("cafe", setOf("cafe", "coffee_shop", "tea_room"), setOf("internet_cafe")), Triple("bakery", setOf("bakery", "candy_store", "dessert_shop", "patisserie_cake_shop"), emptySet()),
        Triple("bar", setOf("bar", "lounge", "brewery", "gastropub"), emptySet()),
        Triple("food", setOf("restaurant", "casual_eatery", "food_court"), setOf("cafe", "bakery", "candy_store", "dessert_shop", "gastropub")),
        Triple("pharmacy", setOf("pharmacy_and_drug_store", "pharmacy", "drugstore"), emptySet()), Triple("shop", setOf("grocery_store", "convenience_store", "superstore", "supermarket", "produce_store"), emptySet()),
        Triple("hospital", setOf("hospital", "primary_care_or_general_clinic", "urgent_care_clinic", "walk_in_clinic", "emergency_or_urgent_care_facility", "pediatric_clinic"), setOf("animal_hospital")),
        Triple("parking", setOf("parking"), emptySet()), Triple("toilet", setOf("public_restroom"), emptySet()), Triple("hotel", setOf("hotel", "inn", "hostel", "guest_house", "bed_and_breakfast", "resort", "lodge", "service_apartment"), emptySet()),
        Triple("sight", setOf("museum", "art_gallery", "castle", "fort", "palace", "ruin", "lighthouse", "monument", "memorial_site", "scenic_viewpoint", "zoo", "aquarium", "amusement_park"), emptySet()),
        Triple("mall", setOf("shopping_mall", "department_store"), emptySet()), Triple("temple", setOf("place_of_worship"), emptySet()), Triple("park", setOf("park", "garden", "botanical_garden", "nature_reserve"), setOf("amusement_park")),
        Triple("cinema", setOf("movie_theater", "theatre_venue"), emptySet()), Triple("gym", setOf("gym", "fitness_studio", "sports_complex", "boxing_gym"), emptySet()), Triple("salon", setOf("hair_salon", "beauty_salon", "barber", "nail_salon"), emptySet()),
        Triple("post", setOf("post_office"), emptySet()), Triple("police", setOf("police_station"), emptySet()),
    )
    private val KIND = mapOf("food" to "restaurant", "cafe" to "cafe", "fuel" to "fuel", "atm" to "atm", "pharmacy" to "pharmacy", "shop" to "grocery", "hospital" to "hospital", "parking" to "parking", "toilet" to "toilets", "hotel" to "hotel", "sight" to "attraction",
        "charge" to "charging_station", "mall" to "mall", "temple" to "place_of_worship", "park" to "park", "cinema" to "cinema", "gym" to "fitness_centre", "salon" to "hairdresser", "bakery" to "bakery", "bar" to "bar", "post" to "post_office", "police" to "police")

    fun more(id: String, area: Box, most: Int = 4): List<Place> =
        if (!wide || SAME.none { it.first == id }) emptyList() else each(tiles(area, most), ::tile).filter { it.at in area && id in it.tags["is"].orEmpty().split(' ') }

    /** Places whose name has all the words of [q], close to [near]. */
    fun named(q: String, near: LL): List<Place> {
        val w = words(q)
        if (!wide || w.isEmpty() || w.all { it.length < 3 }) return emptyList()
        val c = .011
        val b = Box(near.lat - c, near.lon - c, near.lat + c, near.lon + c)
        return each(tiles(b, 4), ::tile).filter { p -> val n = words(p.name); w.all { a -> n.any { it.startsWith(a) } } }.sortedBy { Geo.meters(near, it.at) }.take(8)
    }

    // Putting them together ------------------------------------------------------------------------------------------------

    private fun words(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    private val DULL = setOf("the", "restaurant", "hotel", "cafe", "coffee", "atm", "bank", "store", "stores", "shop", "medical", "medicals", "mumbai", "east", "west", "and", "of", "pvt", "ltd", "bar", "temple", "mandir", "hospital", "clinic", "general", "limited", "private", "family")

    /** Two entries for one and the same place? */
    fun same(a: Place, b: Place): Boolean {
        val m = Geo.meters(a.at, b.at)
        if (m > 160) return false
        if (a.osm.isNotEmpty() && b.osm.isNotEmpty()) return a.osm == b.osm
        val x = words(a.name); val y = words(b.name)
        if (x.joinToString("") == y.joinToString("")) return true
        if (a.kind == b.kind && a.kind in BARE && m < 25) return true
        val u = x.filter { it !in DULL }.toSet(); val v = y.filter { it !in DULL }.toSet()
        if (u.isEmpty() || v.isEmpty()) return false
        val (s, l) = if (u.size <= v.size) u to v else v to u
        return l.containsAll(s) && (s.size > 1 || s.first().length > 3)
    }

    /** The first lists win. OpenStreetMap comes first: it is checked by people who have been there. */
    fun join(vararg lists: List<Place>): List<Place> {
        val out = ArrayList<Place>()
        val grid = HashMap<Long, ArrayList<Place>>()
        fun cell(p: Place, dx: Int = 0, dy: Int = 0) = (Math.floor(p.at.lat / .002).toLong() + dy) * 1_000_000 + Math.floor(p.at.lon / .002).toLong() + dx
        for (l in lists) for (p in l) {
            val twin = (-1..1).firstNotNullOfOrNull { dy -> (-1..1).firstNotNullOfOrNull { dx -> grid[cell(p, dx, dy)]?.firstOrNull { same(it, p) } } }
            if (twin != null) {
                // The map has a cash machine, the other list knows whose it is.
                if (twin.kind in BARE && twin.name == Kinds.name(twin.kind) && p.name != twin.name) { val n = twin.copy(name = p.name); out[out.indexOf(twin)] = n; grid[cell(twin)]!!.let { it[it.indexOf(twin)] = n } }
                continue
            }
            out += p
            grid.getOrPut(cell(p)) { ArrayList() } += p
        }
        return out
    }
}
