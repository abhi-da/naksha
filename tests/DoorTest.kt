import app.naksha.core.*
import app.naksha.net.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun door(check: (String, Boolean) -> Unit) {
    // Fares
    val goregaon = LL(19.1733, 72.8772)
    fun q(p: LL, m: Double, t: Int = 720) = Fares.quotes(p, m, t).associate { it.vehicle to it.rupees }
    check("Mumbai 5 km", q(goregaon, 5000.0) == mapOf("Auto" to 91, "Taxi" to 110))
    check("Mumbai short", q(goregaon, 900.0) == mapOf("Auto" to 27, "Taxi" to 33))
    check("Mumbai at night", q(goregaon, 1000.0, 60)["Auto"] == 34 && Fares.quotes(goregaon, 1.0, 60)[0].night && !Fares.quotes(goregaon, 1.0, 300)[0].night)
    check("no autos in the old town", q(LL(18.9398, 72.8354), 3000.0).keys == setOf("Taxi"))
    check("Delhi", q(LL(28.6139, 77.2090), 5000.0)["Auto"] == 69 && q(LL(28.6139, 77.2090), 1000.0, 23 * 60 + 5)["Auto"] == 38)
    check("Gurugram and Noida have none", Fares.area(LL(28.4595, 77.0266)) == null && Fares.area(LL(28.57, 77.33)) == null)
    check("Bengaluru, Chennai, Hyderabad, Pune, Ahmedabad", q(LL(12.9716, 77.5946), 5000.0)["Auto"] == 90 && q(LL(13.0827, 80.2707), 5000.0)["Auto"] == 130 && q(LL(17.385, 78.4867), 5000.0)["Auto"] == 78 && q(LL(18.5204, 73.8567), 5000.0)["Auto"] == 100 && q(LL(23.0225, 72.5714), 5000.0)["Auto"] == 101)
    check("Goa in steps", q(LL(15.49, 73.83), 2000.0).values.first() == 300 && q(LL(15.49, 73.83), 6000.0).values.first() == 430 && q(LL(15.49, 73.83), 10_000.0).values.first() == 482)
    check("unknown city", Fares.quotes(LL(26.9124, 75.7873), 5000.0, 0).isEmpty())
    Fares.own = Fares.read(Fares.text(mapOf("Mumbai region|Auto" to Triple(30.0, 1.5, 20.0)))); check("your own rate", q(goregaon, 5000.0)["Auto"] == 100); Fares.own = emptyMap()
    check("BEST", Fares.best(4900.0) == 12 && Fares.best(5100.0) == 20 && Fares.best(99_000.0) == 65)

    // One trip for all
    val t = Trains(File("app/src/main/assets/transit/mumbai.bin").takeIf { it.exists() }?.inputStream() ?: File("app/src/main/assets/transit").listFiles()!!.first { "umbai" in it.name }.inputStream())
    val home = LL(19.1733, 72.8772)
    val csmt = LL(18.9440, 72.8360)
    fun ride(from: LL, to: LL, leave: Int, long: Int, no: String): Pair<String, Route> {
        val legs = listOf(BusTrip.Leg("", "", "", "", leave, leave + 3, 0, 0, 200.0, 3, "", ""), BusTrip.Leg(no, "Town", "Stop A", "Stop B", leave + 5, leave + 5 + long, 9, 8, 0.0, 0, "a", "b"), BusTrip.Leg("", "", "", "", leave + 5 + long, leave + 7 + long, 0, 0, 120.0, 2, "", ""))
        val l = listOf(from, LL(from.lat + .001, from.lon), LL(to.lat, to.lon - .001), to)
        return "mumbai" to Route(Mode.BUS, 1.0, 60.0 * (7 + long), l, emptyList(), false, false, false, emptyList(), emptyList(), listOf(3), bus = BusTrip(leave, leave + 7 + long, 0, legs), parts = listOf(l.subList(1, 3)))
    }
    var asked = 0
    val buses = Door.Buses { a, b, now, by -> asked++; val km = Geo.meters(a, b) / 1000; val long = (km * 4 + 4).toInt(); if (km > 15) emptyList() else listOf(ride(a, b, if (by != null) by - long - 8 else now + 2, long, "327")) }
    val v = Door.plan(t, home, csmt, 2, 600, null, buses)
    check("several ways", v.size in 2..6 && asked in 1..12)
    check("a bus to the train", v.any { x -> x.legs.any { it.kind == Door.Kind.BUS } && x.legs.any { it.kind == Door.Kind.RAIL } })
    check("an auto to the train", v.any { x -> x.legs.any { it.kind == Door.Kind.RIDE && (it.rupees ?: 0) >= 27 } })
    for (x in v) {
        check("in order " + x.words(), x.legs.zipWithNext().all { (a, b) -> a.end <= b.begin + 1 } && x.legs.all { it.end >= it.begin } && x.leave >= 600)
        check("whole line", Geo.meters(x.line.first(), home) < 5 && Geo.meters(x.line.last(), csmt) < 5)
        check("fare", x.known && x.rupees in 10..260)
    }
    check("tags", v.any { "Quickest" in it.tags } && v.any { "Cheapest" in it.tags })
    val cheap = v.first { "Cheapest" in it.tags }; val quick = v.first { "Quickest" in it.tags }
    check("the cheapest costs least", v.all { it.rupees >= cheap.rupees } && v.all { it.arrive >= quick.arrive })
    val by = Door.plan(t, home, csmt, 2, 600, 720, buses)
    check("be there by noon", by.isNotEmpty() && by.all { it.arrive <= 720 && it.leave >= 600 })
    check("without a connection", Door.plan(t, home, csmt, 2, 600, null, Door.Buses { _, _, _, _ -> throw java.net.UnknownHostException("x") }).let { l -> l.isNotEmpty() && l.all { x -> x.legs.none { it.kind == Door.Kind.BUS } } })
    check("no railway: buses alone", Door.plan(null, home, LL(19.20, 72.90), 2, 600, null, buses).let { l -> l.size == 1 && l[0].legs.count { it.kind == Door.Kind.BUS } == 1 })
    check("nothing at all", Door.plan(null, home, LL(28.0, 77.0), 2, 600, null, buses).isEmpty())
    println("   door to door: " + v.map { x -> "${x.words()} ${x.leave}-${x.arrive} ₹${x.rupees} ${x.tags}" })
    val r = Door.route(v[0], Place("CSMT", csmt)); check("as a route", r.door === v[0] && r.seconds == v[0].minutes * 60.0 && r.copy().door === v[0])

    // Google Takeout
    val csv = "Title,Note,URL,Tags,Comment\n\n\"Leopold Cafe, Colaba\",\"Try the \"\"beer\"\"\nand sit upstairs\",https://www.google.com/maps/place/Leopold+Cafe/data=!4m2!3m1!1s0x3be7d1c73a0d5cad:0x3,,\nPinned,,\"https://www.google.com/maps/search/19.1733,72.8772\",,\n,,https://www.google.com/maps/place/Taj+Mahal/data=!4m2!3m1!1s0x39747121d702ff6d:0xdd2ae4803f767dde,,wonder\n"
    val c = Takeout.read("Want to go.csv", ("\uFEFF$csv").toByteArray())
    check("a list", c.size == 3 && c.all { it.list == "Want to go" } && c[0].name == "Leopold Cafe, Colaba" && c[0].note == "Try the \"beer\"\nand sit upstairs")
    check("exact and rough", c[1].at == LL(19.1733, 72.8772) && c[0].at == null && c[0].near!!.let { Geo.meters(it, LL(18.9227, 72.8317)) < 8000 } && c[2].name == "Taj Mahal" && c[2].note == "wonder" && Geo.meters(c[2].near!!, LL(27.1751, 78.0421)) < 1000)
    val star = """{"type":"FeatureCollection","features":[{"geometry":{"coordinates":[72.8347,18.9220],"type":"Point"},"properties":{"date":"2020-01-01T00:00:00Z","google_maps_url":"http://maps.google.com/?cid=1","location":{"address":"Apollo Bandar, Mumbai","country_code":"IN","name":"Gateway of India"}},"type":"Feature"},{"geometry":{"coordinates":[0,0],"type":"Point"},"properties":{"google_maps_url":"http://maps.google.com/?q=28.6129,77.2295","Title":"India Gate"},"type":"Feature"}]}"""
    val zip = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, x) in listOf("Takeout/Saved/Favorite places.csv" to csv, "Takeout/Maps (your places)/Saved Places.json" to star, "Takeout/archive_browser.html" to "<html>", "Takeout/Maps (your places)/Reviews.json" to "{}")) { z.putNextEntry(ZipEntry(n)); z.write(x.toByteArray()); z.closeEntry() } } }.toByteArray()
    val all = Takeout.read("takeout.zip", zip)
    check("the whole zip", all.size == 5 && all.count { it.list == "Favourites" } == 3 && all.first { it.name == "Gateway of India" }.let { it.at == LL(18.9220, 72.8347) && it.address.startsWith("Apollo") && it.list == "Starred" } && all.first { it.name == "India Gate" }.at == LL(28.6129, 77.2295))
    check("another file", runCatching { Takeout.read("x.csv", "a,b\n1,2".toByteArray()) }.exceptionOrNull() is IllegalArgumentException && runCatching { Takeout.read("x.json", "{\"a\":1}".toByteArray()) }.exceptionOrNull() is IllegalArgumentException)

    // The timeline: home, walk to the station, train, work, and the phone silent in between.
    val dir = File("/tmp/days").apply { deleteRecursively() }
    val days = Days(dir)
    val t0 = Calendar.getInstance().apply { set(2026, 11, 24, 7, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    fun at(min: Double, p: LL, e: Float = 30f) = days.add(Days.Fix(t0 + (min * 60_000).toLong(), p, e))
    val work = LL(19.0650, 72.8680)
    at(0.0, home); at(4.0, LL(home.lat + .0004, home.lon)); at(90.0, LL(home.lat - .003, home.lon - .003)); at(94.0, LL(home.lat - .005, home.lon - .006))
    for (i in 1..5) at(98.0 + i * 4, LL(19.1650 - i * .018, 72.8500 + i * .0025))
    at(125.0, work); at(127.0, LL(20.5, 74.0)); at(131.0, work); at(400.0, LL(work.lat + .0003, work.lon)); at(410.0, home, 3000f)
    val f = days.read("2026-12-24")
    check("a day is written", days.days() == listOf("2026-12-24") && f.size == 13)
    val p = Days.parts(f, t0 + 460 * 60_000L)
    println("   the day: " + p.map { (if (it.stay) "stay" else if (it.walked) "walk" else "ride") + " ${(it.begin - t0) / 60000}-${(it.end - t0) / 60000} ${it.meters.toInt()} m" })
    check("home, then work", p.filter { it.stay }.let { s -> s.size == 2 && Geo.meters(s[0].at, home) < 60 && Geo.meters(s[1].at, work) < 60 && s[0].minutes in 80..90 && s[1].minutes > 300 })
    check("a way between them", p.size == 3 && !p[1].stay && p[1].meters in 11_000.0..19_000.0 && !p[1].walked)
    days.call(home, "Nagari Niwara"); check("a name for a stay", days.called(LL(home.lat + .0001, home.lon)) == "Nagari Niwara" && days.called(work).isEmpty())
    days.put("2026-12-01", "1,19,72,5\n"); days.put("../evil", "x"); check("only days are put back", days.days().size == 2 && !File("/tmp/evil.csv").exists())
    days.keep(7, t0); check("old days go", days.days() == listOf("2026-12-24")); days.clear(); check("all gone", days.days().isEmpty() && days.called(home).isEmpty())

    // Things to do. The first is how the guide to North Mumbai writes it.
    val guide = """==See==
* {{see
| name=Mandapeshwar Caves | alt= | url= | email=
| address=Laxman Mhatre Rd, Dahisar W | lat=19.245111 | long=72.853225 | directions=suburban: {{station|Dahisar|western}} 0.8 km; metro: {{station|Mandapeshwar|2}}
| phone= | tollfree=
| hours= | price=
| wikidata=Q12444660
| content=
}}
* {{see| name=Film City | lat=19.1613 | long=72.8867 | wikidata=Q3072027| content=The film studio complex for [[Bollywood tourism|Bollywood]] shootings. <!-- old -->'''Tours''' are given.}}
* {{see| name=Church of St. Bonaventure | lat= | long= | content=On the beach }}
==Do==
* {{do| name=Manori Beach | lat=19.21 | long=72.79 | price=₹2.50 for the ferry| content=Dangerous for swimming. }}
* {{buy | name=Oberoi Mall | url=http://www.oberoimall.com/ | lat=19.1738 | long=72.8604| hours=daily 11AM-9:30PM| content=Over 500 brands. }}
* {{sleep| name=Hotel | lat=19.1 | long=72.8 }} {{see| name=Broken | lat=1 """
    val g = Things.listings(guide, "Mumbai/North").associateBy { it.name }
    check("entries of the guide", g.keys == setOf("Mandapeshwar Caves", "Film City", "Manori Beach", "Oberoi Mall"))
    check("words without marks", g["Film City"]!!.text == "The film studio complex for Bollywood shootings. Tours are given." && g["Mandapeshwar Caves"]!!.how == "suburban: Dahisar 0.8 km; metro: Mandapeshwar")
    check("kinds", g["Manori Beach"]!!.kind == Things.Kind.OUT && g["Oberoi Mall"]!!.kind == Things.Kind.FUN && g["Mandapeshwar Caves"]!!.kind == Things.Kind.CULTURE && g["Oberoi Mall"]!!.inside)
    check("its page", g["Film City"]!!.page == "https://en.wikivoyage.org/wiki/Mumbai/North")
    val wiki = Things.parseWiki(JSONObject("""{"query":{"pages":{"1":{"title":"Wagheshwari Temple","description":"Hindu temple in Maharashtra, India","thumbnail":{"source":"https://thumb.wikimedia.org/a/250px-W.jpg?x=1"},"coordinates":[{"lat":19.17536111,"lon":72.87319444}],"pageprops":{"wikibase_item":"Q24906686"},"extract":"A temple."},
        "2":{"title":"Dindoshi Assembly constituency","description":"Constituency of the Maharashtra legislative assembly in India","coordinates":[{"lat":19.177,"lon":72.863}]},"3":{"title":"Aarey metro station","description":"Mumbai Metro's Red Line 7 metro station","coordinates":[{"lat":19.16942,"lon":72.85873}]},
        "4":{"title":"Film City, Mumbai","description":"Film studio complex in Mumbai, India","thumbnail":{"source":"https://thumb.wikimedia.org/a/250px-Film_City.jpg"},"coordinates":[{"lat":19.1611,"lon":72.887351}],"pageprops":{"wikibase_item":"Q3072027"},"extract":"Long."},"5":{"title":"1991 Lokhandwala Complex shootout","description":"1991 shootout between police and gangsters in Mumbai, India","coordinates":[{"lat":19.19,"lon":72.87}]},"6":{"title":"Goregaon","description":"Suburb of Mumbai, Maharashtra, India","coordinates":[{"lat":19.155,"lon":72.85}]}}}}"""))
    check("only what can be visited", wiki.map { it.name }.toSet() == setOf("Wagheshwari Temple", "Film City"))
    val j = Things.join(g.values.toList(), wiki, listOf(Things.Thing("Oberoi Mall", LL(19.1739, 72.8606), Things.Kind.FUN, "", "OpenStreetMap", "", hours = "x", osm = Place("Oberoi Mall", LL(19.1739, 72.8606), "mall", osm = "W5"))))
    check("each once", j.size == 5 && j.first { it.name == "Film City" }.let { it.pic.endsWith("Film_City.jpg") && it.source == "Wikivoyage" } && j.first { it.name == "Oberoi Mall" }.let { it.osm?.osm == "W5" && it.hours.startsWith("daily") })
    check("kept and read", j.map { Things.Thing.of(JSONObject(it.json().toString())) }.zip(j).all { (a, b) -> a.name == b.name && a.at == b.at && a.kind == b.kind && a.osm?.key == b.osm?.key && a.text == b.text })
    check("rain: under a roof", Things.rank(j, goregaon, true, 300)[0].name == "Oberoi Mall")
    fun rank(rain: Boolean, sun: Int) = Things.rank(j, goregaon, rain, sun).indexOfFirst { it.name == "Manori Beach" }
    check("before sunset: the beach", rank(false, 90) < rank(true, 90) || rank(true, 90) == 4)
    val (set, rise) = Things.sun(goregaon, Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply { set(2026, 11, 25, 12, 0) })
    check("sun of 25 December in Mumbai", Math.abs(set - (18 * 60 + 8)) < 5 && Math.abs(rise - (7 * 60 + 9)) < 5)

    // Lit roads
    val way = (0..20).map { LL(19.17 + it * .0002, 72.87) }
    fun road(a: Double, b: Double, lit: String) = """{"type":"way","id":1,"tags":{"highway":"residential"$lit},"geometry":[{"lat":$a,"lon":72.87001},{"lat":$b,"lon":72.87001}]}"""
    val (yes, no) = Services.parseLit(JSONObject("""{"elements":[${road(19.1699, 19.172, ",\"lit\":\"yes\"")},${road(19.172, 19.173, ",\"lit\":\"no\"")},${road(19.173, 19.1742, "")}]}"""), way)!!
    check("half is lit", yes in .42..0.58 && no in .15..0.33)
    var body = ""
    Http.stand = { _, b -> body = b ?: ""; throw java.net.SocketTimeoutException() }
    runCatching { Services.routes(listOf(Place("a", home), Place("b", work)), Mode.WALK, Services.Options(lit = true)) }; check("the router is asked for light", JSONObject(body).getJSONObject("costing_options").getJSONObject("pedestrian").getDouble("use_lit") == 1.0)
    runCatching { Services.routes(listOf(Place("a", home), Place("b", work)), Mode.WALK, Services.Options()) }; check("but not by day", !body.contains("use_lit"))
    Http.stand = null
    check("notes", Services.parseNotes(JSONObject("""{"features":[{"geometry":{"coordinates":[72.87,19.17]},"properties":{"id":9,"date_created":"2026-10-01 10:00:00 UTC","comments":[{"text":"Is this shop open?"}]}},{"geometry":{"coordinates":[72.87,19.17]},"properties":{"id":8,"comments":[{"text":""}]}}]}""")).let { it.size == 1 && it[0].id == "9" && it[0].time == "2026-10-01" })
}
