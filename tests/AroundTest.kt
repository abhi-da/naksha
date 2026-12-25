import app.naksha.core.*
import app.naksha.net.*
import java.io.File
import java.io.RandomAccessFile

fun around(check: (String, Boolean) -> Unit) {
    // The first list of the real file, as the PMTiles viewer shows it.
    for ((x, y, n) in listOf(Triple(27, 3497, 94968953L), Triple(4364, 5581, 124274166L), Triple(4129, 5812, 124401392L), Triple(8104, 4975, 128960404L), Triple(7830, 6251, 132787400L))) check("tile number $x/$y", Around.number(14, x, y) == n)
    check("newest edition", Around.newest("<Prefix>tiles/2026-11-18.0/</Prefix><Prefix>tiles/2026-12-16.0/</Prefix>") == "2026-12-16.0" && Around.newest("<Error/>") == null)

    val file = File("tests/data/places.pmtiles")
    val kept = HashMap<String, ByteArray>()
    val parts = ArrayList<String>()
    var gone = false
    var down = false
    Around.shelf = object : Around.Shelf { override fun get(k: String) = synchronized(kept) { kept[k] }; override fun put(k: String, v: ByteArray) { synchronized(kept) { kept[k] = v } }; override fun tile(x: Int, y: Int) = File("tests/data/poi-$x-$y.pbf").takeIf { it.exists() }?.readBytes() ?: ByteArray(0) }
    Http.stand = { u, _ -> if (down) throw java.net.UnknownHostException("x"); if ("list-type" in u) "<Prefix>tiles/${if (gone) "2027-01-20.0" else "2026-12-16.0"}/</Prefix>" else error(u) }
    Http.standPart = { u, from, size ->
        if (down) throw java.net.UnknownHostException("x")
        synchronized(parts) { parts += "$u $from $size" }
        if (gone && "2026-12" in u) throw HttpError(404, "")
        RandomAccessFile(file, "r").use { f -> f.seek(from); ByteArray(minOf(size.toLong(), f.length() - from).toInt()).also(f::readFully) }
    }
    val me = LL(19.1733, 72.8772)
    val box = Box(me.lat - .009, me.lon - .009, me.lat + .009, me.lon + .009)
    val food = Around.more("food", box)
    check("food from Overture", food.map { it.name }.toSet() == setOf("Sai Shraddha Veg Treat", "Hotel Vaishali", "Dosa Corner", "Shri Ganesh Bhojnalay"))
    val sai = food.first { it.name.startsWith("Sai") }
    check("its place", Geo.meters(sai.at, LL(19.1745, 72.8770)) < 2)
    check("its details", sai.tags["phone"] == "+912228400000" && sai.tags["website"] == "https://saishraddha.example" && sai.address == "Gen. A.K. Vaidya Marg, Mumbai" && Around.foreign(sai) && sai.osm.isEmpty())
    check("only small pieces are read", parts.all { it.split(' ')[2].toInt() <= 16384 || it.split(' ')[2].toInt() < 400_000 } && parts.size < 14)
    check("a list below the first list was needed", parts.count { !it.contains(" 0 16384") } >= 2)
    val asked = parts.size
    check("machines, also at banks that name one", Around.more("atm", box).map { it.name }.toSet() == setOf("State Bank of India ATM", "Bank of Baroda"))
    check("coffee, not internet cafés", Around.more("cafe", box).map { it.name } == listOf("Filter Kaapi House"))
    check("sweets", Around.more("bakery", box).map { it.name } == listOf("Sri Krishna Sweets"))
    check("chemist", Around.more("pharmacy", box).map { it.name } == listOf("Wellness Forever"))
    check("asked once", parts.size == asked)
    Around.clear(); down = true
    check("kept on the phone", Around.more("food", box).size == 4)
    check("unknown elsewhere", runCatching { Around.more("food", Box(28.60, 77.20, 28.61, 77.21)) }.exceptionOrNull() is java.io.IOException)
    down = false; Around.clear(); synchronized(kept) { kept.keys.removeAll { it.startsWith("ov/1") } }; gone = true
    check("the old edition is gone", Around.more("food", box).size == 4 && String(kept["ov/edition"]!!).startsWith("2027-01-20.0"))
    check("by name", Around.named("ganesh bhoj", me).map { it.name } == listOf("Shri Ganesh Bhojnalay") && Around.named("wellness", me).size == 1 && Around.named("a", me).isEmpty())
    Around.wide = false; check("can be turned off", Around.more("food", box).isEmpty() && Around.named("wellness", me).isEmpty()); Around.wide = true

    // A real record, read from the edition of December 2026. A housing society is not a sight, whatever the list says.
    val real = Around.place(Mvt.Spot(1, mapOf("@name" to "Wagheshwari Darshan Society", "names" to """{"primary":"Wagheshwari Darshan Society"}""", "confidence" to "0.6682347655296326", "basic_category" to "historic_site",
        "addresses" to """[{"country":"IN","freeform":"17, General Arun Kumar Vaidya Marg, opposite Wageshwari Temple","locality":"Mumbai","postcode":"400097","region":"IN-MH"}]""", "taxonomy" to """{"primary":"historic_site","hierarchy":["cultural_and_historic","historic_site"]}""", "version" to "4"), me))!!
    check("a real record", real.name == "Wagheshwari Darshan Society" && real.address.endsWith("Temple, Mumbai") && !real.tags.containsKey("is"))

    // The map tiles.
    val own = Around.mapped("food", box)
    check("food on the map", own.map { it.name to it.osm }.toSet() == setOf("Hotel Vaishali" to "N501", "Sagar Ratna" to "W502"))
    check("a machine without a name", Around.mapped("atm", box).map { it.name to it.osm } == listOf("ATM" to "N503"))
    check("temples", Around.mapped("temple", box).map { it.name } == listOf("Ganesh Mandir"))
    check("bus stops", Around.mapped("bus", box).map { it.name } == listOf("Hospital Vedant"))
    val all = Around.join(own, food)
    check("the same place once", all.size == 5 && all.first { it.name == "Hotel Vaishali" }.osm == "N501")
    check("one machine, not two", Around.join(Around.mapped("atm", box), Around.more("atm", box)).map { it.name to it.osm }.toSet() == setOf("State Bank of India ATM" to "N503", "Bank of Baroda" to ""))
    fun p(n: String, m: Double, kind: String = "restaurant") = Place(n, LL(19.17 + m / 110574, 72.87), kind)
    check("same: longer name", Around.same(p("Sagar Ratna", .0), p("Sagar Ratna Restaurant Goregaon", 40.0)))
    check("not the same: far", !Around.same(p("Sagar Ratna", .0), p("Sagar Ratna", 300.0)))
    check("not the same: only dull words", !Around.same(p("Hotel Mumbai", .0), p("Hotel Apna", 10.0)))
    check("not the same: two banks", !Around.same(p("HDFC Bank ATM", .0, "atm"), p("Axis Bank ATM", 60.0, "atm")))
    check("nearest tiles first", Around.tiles(box, 9)[0] == (Geo.tileX(me.lon, 14) to Geo.tileY(me.lat, 14)))

    // Several servers: a dead one must not hold up the answer.
    Services.overpass = Services.OVERPASS
    Services.patience = 150
    val good = """{"elements":[{"type":"node","id":1,"lat":19.17,"lon":72.87,"tags":{"amenity":"cafe","name":"A"}}]}"""
    fun clock(f: () -> Unit): Long { val t = System.nanoTime(); f(); return (System.nanoTime() - t) / 1_000_000 }
    Http.stand = { u, _ -> if ("mail.ru" in u) good else { Thread.sleep(3000); throw java.net.SocketTimeoutException("slow") } }
    check("slow servers are passed by", clock { check("the third answers", Services.over("x", 2500).getJSONArray("elements").length() == 1) } < 1500)
    check("and remembered", clock { Services.over("x", 2500) } < 140)
    Http.stand = { u, _ -> if ("private" in u) good else throw HttpError(504, "") }
    check("refused at once", clock { Services.over("x", 2500) } < 140)
    Http.stand = { _, _ -> Thread.sleep(4000); good }
    val t = clock { check("an end to waiting", runCatching { Services.over("x", 700) }.exceptionOrNull() is java.net.SocketTimeoutException) }
    check("in time", t < 1200)
    Http.stand = { _, _ -> """{"elements":[],"remark":"runtime error: Query timed out"}""" }
    check("an excuse is no answer", runCatching { Services.over("x", 1500) }.exceptionOrNull() is HttpError)
    val way = (0..40).map { LL(19.1660 + it * .0004, 72.8772) }
    check("along the road from the tiles", Services.along(Services.categories.first { it.id == "food" }, way).map { it.first.name }.toSet() == setOf("Hotel Vaishali", "Sagar Ratna"))
    Http.stand = null; Http.standPart = null; Services.patience = 3500; Around.shelf = null; Around.clear()
}
