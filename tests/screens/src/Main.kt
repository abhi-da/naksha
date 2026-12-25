import android.view.View
import java.io.File
import app.naksha.core.*
import app.naksha.net.*
import app.naksha.ui.*

val dom = Place("Domtoren", LL(52.09065, 5.12144), "attraction", "Domplein, Binnenstad, Utrecht", "W123")

fun Play.sample() {
    prefs.saved = listOf(Place("Lange Nieuwstraat 12", LL(52.0866, 5.1232), "house", "Utrecht", "W1", role = "home"), Place("Universiteitsbibliotheek", LL(52.0935, 5.1187), "library", "Wittevrouwenstraat 9, Utrecht", "W2", role = "work"),
        Place("De Winkel van Sinkel", LL(52.0917, 5.1192), "restaurant", "Oudegracht 158, Utrecht", "W3", role = "star"), Place("Griftpark", LL(52.0983, 5.1310), "park", "Utrecht", "W4", role = "star"))
    prefs.recent = listOf(dom, Place("Utrecht Centraal", LL(52.0893, 5.1102), "station", "Stationsplein, Utrecht", "N5"), Place("TivoliVredenburg", LL(52.0923, 5.1135), "theatre", "Vredenburgkade 11, Utrecht", "W6"), Place("Albert Heijn", LL(52.0931, 5.1187), "supermarket", "Voorstraat 38, Utrecht", "W7"))
}

fun main(a: Array<String>) {
    only = a.firstOrNull()
    Http.stand = Net::answer
    val kept = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    Around.shelf = object : Around.Shelf { override fun get(k: String) = kept[k]; override fun put(k: String, v: ByteArray) { kept[k] = v }; override fun tile(x: Int, y: Int): ByteArray? = if (Net.broken) null else (File("/home/claude/naksha/tests/data/poi-$x-$y.pbf").takeIf { it.exists() } ?: File("$W/tiles/14/$x/$y.pbf")).takeIf { it.exists() }?.readBytes() ?: ByteArray(0) }
    Http.standPart = { _, from, size -> if (Net.broken) throw java.net.UnknownHostException("x"); java.io.RandomAccessFile("/home/claude/naksha/tests/data/places.pmtiles", "r").use { f -> f.seek(from); ByteArray(minOf(size.toLong(), f.length() - from).toInt()).also(f::readFully) } }
    val h = Harness(); h.begin()
    h.shot("home") { sample(); start(); has("Where to?"); has("Home") }
    h.shot("home_dark", dark = true) { sample(); start() }
    h.shot("home_up") { sample(); start(); drag(200, 760, 200); has("Petrol"); wait("AQI 158"); has("More") }
    h.shot("home_new") { start(); has("Set home") }
    h.shot("search_empty") { sample(); start(); tap("Search for a place"); has("Domtoren") }
    h.shot("search") { sample(); start(); tap("Search for a place"); val f = all().filterIsInstance<android.widget.EditText>().first(); f.setText("dom"); wait("Domplein"); has("Domtoren"); has("Domplein") }
    h.shot("search_offline") { start(); Net.broken = true; tap("Search for a place"); all().filterIsInstance<android.widget.EditText>().first().setText("museum"); wait("No connection"); Net.broken = false }
    h.shot("place") { sample(); start(); shell.openPlace(dom); wait(" min"); wait("Open"); has("Directions".let { "min" }); has("Open until"); has("Domtoren") }
    h.shot("place_dark", dark = true) { sample(); start(); shell.openPlace(dom); wait(" min"); wait("Open"); drag(200, 760, 300) }
    h.shot("place_up") { sample(); start(); shell.openPlace(dom); wait(" min"); wait("Open"); drag(200, 760, 60); has("Dom Tower") }
    h.shot("nearby") { sample(); start(); drag(200, 760, 200); tap("Food nearby"); wait(" m"); pump(500) }
    h.shot("route") { sample(); start(); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("···", true); has("Start"); has("there by") }
    h.shot("route_dark", dark = true) { sample(); start(); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by") }
    h.shot("route_walk") { sample(); start(); shell.mode = Mode.WALK; shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by"); drag(200, 600, 150); has("climbing") }
    h.shot("route_steps") { sample(); start(); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by"); tap("Show the steps"); has("Step by step") }
    h.shot("route_none") { sample(); start(); Net.broken = true; shell.go(RoutePage(shell, dom)); wait("Try again"); has("No connection"); has("Try again"); Net.broken = false }
    fun Play.nav(n: Int) { sample(); start(); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by"); tap("Practise this trip without moving"); repeat(n) { hands.trip!!.tick() }; pump(300) }
    h.shot("nav") { nav(22); has("End") }
    h.shot("nav_dark", dark = true) { nav(40) }
    h.shot("nav_done") { nav(900); has("Arrived"); has("Done"); tap("Done"); has("Where to?") }
    h.shot("areas") { sample(); start(); shell.go(AreasPage(shell)); pump(400); has("Amersfoort") }
    h.shot("frame") { sample(); start(); shell.go(FramePage(shell)); pump(600); has("Save this area") }
    h.shot("settings") { sample(); start(); shell.go(SettingsPage(shell)); pump(400); has("Getting around"); tap("Look and units"); has("Kilometres"); shell.back() }
    h.shot("saved") { sample(); start(); shell.go(SavedPage(shell)); pump(400); has("Griftpark") }
    h.shot("credits") { sample(); start(); shell.go(CreditPage(shell)); pump(400) }
    h.shot("layers") { sample(); start(); tap("Map type"); has("Satellite") }
    h.shot("big_home", font = 1.35f) { sample(); start() }
    h.shot("big_route", font = 1.35f) { sample(); start(); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by") }
    h.shot("big_nav", font = 1.35f) { nav(22) }
    h.shot("small_place", w = 720, h = 1280, dpi = com.android.resources.Density(320)) { sample(); start(); shell.openPlace(dom); wait(" min"); wait("Open") }
    h.shot("more") { sample(); start(); drag(200, 760, 200); tap("More kinds"); has("EV charging"); has("Less") }
    h.shot("sky") { sample(); start(); wait("AQI"); tap("Weather, 24 degrees, Partly cloudy, air quality 158"); has("Unhealthy"); has("Rain likely") }
    h.shot("save") { sample(); start(); shell.openPlace(dom); wait(" min"); tap("Save"); has("Want to go"); tap("Want to go"); if (prefs.mine(dom)?.list != "Want to go") { println("FAIL save: list is ${prefs.mine(dom)?.list}"); h.problems++ }; tap("Change the list"); has("Add a note") }
    h.shot("measure") { sample(); start(); shell.go(MeasurePage(shell, LL(52.0905, 5.1150))); map.ear!!.tapped(LL(52.0930, 5.1190), null, -1); map.ear!!.tapped(LL(52.0900, 5.1230), null, -1); pump(500); has("3 points") }
    h.shot("lanes") { nav(3); val r = hands.trip!!.guide.route; val i = 1; val st = r.steps[i]; val g = r.steps.toMutableList(); g[i] = Step(st.type, st.text, st.alert, st.pre, st.post, st.street, st.meters, st.seconds, st.begin, st.end, st.exit, st.toll, listOf(Lane(8, 0), Lane(2, 0), Lane(34, 32), Lane(32, 32))); val v = all().filterIsInstance<LaneView>().first(); v.set(g[i].lanes); pump(200) }
    fun Play.mumbai() { loc.at = LL(19.1745, 72.8790); map.go(LL(19.1650, 72.8495), 13.0, false) }
    h.shot("limit") { nav(3); Thread.sleep(6500); pump(400); repeat(6) { hands.trip!!.tick() }; pump(300); has("30") }
    h.shot("sky_dark", dark = true) { sample(); start(); wait("AQI"); tap("Weather, 24 degrees, Partly cloudy, air quality 158") }
    h.shot("big_train", font = 1.35f) { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("Go to"); pump(400); drag(200, 700, 100) }
    h.shot("big_sky", font = 1.35f) { sample(); start(); wait("AQI"); tap("Weather, 24 degrees, Partly cloudy, air quality 158") }
    h.shot("save_dark", dark = true) { sample(); start(); shell.openPlace(dom); wait(" min"); tap("Save") }
    h.shot("along") { nav(12); tap("Add a stop"); has("Along the way"); tap("Food"); wait("  ·  ".trim()); pump(900) }
    h.shot("mini", w = 520, h = 520) { nav(12); shell.page.small(true); pump(300) }
    h.shot("train_board") { mumbai(); start(); shell.openPlace(Place("Goregaon", LL(19.1649, 72.8495), "station", "Goregaon West, Mumbai", "N77")); wait("Next local trains"); has("Churchgate"); drag(200, 760, 60) }
    h.shot("train_trip") { mumbai(); start(); shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("11 min"); pump(300); val b = all().first { it.contentDescription?.startsWith("Train, ") == true }; b.performClick(); wait("Go to"); pump(400) }
    h.shot("train_offline") { mumbai(); start(); Net.broken = true; shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("Go to"); drag(200, 600, 100); has("towards"); Net.broken = false }
    fun Play.press(d: String) { val b = all().firstOrNull { it.contentDescription?.startsWith(d) == true && it.isShown || (it as? android.widget.TextView)?.text?.startsWith(d) == true && it.isShown }; if (b == null) { println("FAIL: nothing to press for $d"); h.problems++; return }; var v: android.view.View? = b; while (v != null && !v.isClickable) v = v.parent as? android.view.View; v?.performClick(); pump(400) }
    val csmt = Place("CSMT", LL(18.9398, 72.8354), "station"); val ghatkopar = Place("R City Mall", LL(19.0996, 72.9165), "mall")
    h.shot("metro_map") { mumbai(); map.go(LL(19.10, 72.885), 11.4, false); start(); shell.metro(); wait("Where to?"); Thread.sleep(500); pump(500) }
    h.shot("metro_dark", dark = true) { loc.at = LL(28.6315, 77.2167); map.go(LL(28.6315, 77.2167), 11.2, false); start(); shell.metro(); Thread.sleep(700); pump(500) }
    h.shot("rail") { mumbai(); start(); shell.go(RailPage(shell)); wait("Near you"); has("Delhi NCR"); all().filterIsInstance<android.widget.EditText>().first().setText("12951"); wait("Rajdhani") }
    h.shot("city") { mumbai(); start(); shell.go(CityPage(shell, shell.cities.first { it.name == "Bengaluru" })); wait("Purple Line") }
    h.shot("line") { mumbai(); start(); shell.withCity(shell.cities[0]) { t -> shell.go(LinePage(shell, t, t.lines.first { it.name.startsWith("Line 1") })) }; wait("Versova"); has("Change to") }
    h.shot("train") { mumbai(); start(); shell.withIndia { shell.go(TrainPage(shell, it.find("12951").first(), 0, 7)) }; wait("Kota"); has("day 2"); press("Wake me before Vadodara"); has("Set the alarm"); press("Set the alarm"); if (hands.alarm != "Vadodara") { println("FAIL alarm is " + hands.alarm); h.problems++ } }
    h.shot("train_stops") { mumbai(); start(); shell.withIndia { shell.go(TrainPage(shell, it.find("12951").first(), 0, 7)) }; wait("Kota") }
    h.shot("metro_trip") { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, ghatkopar)); wait("Go to"); wait("Rain likely"); drag(200, 600, 100); has("₹") }
    h.shot("by") { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, csmt)); wait("Go to"); press("Leave now"); has("Last train tonight"); press("Last train tonight"); wait("Last train"); wait("Go to"); drag(200, 600, 100); press("Remind me"); if (hands.reminders.size != 1) { println("FAIL no reminder"); h.problems++ } else println("   reminder: " + java.util.Date(hands.reminders[0].first) + " " + hands.reminders[0].third) }
    h.shot("when") { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, csmt)); wait("Go to"); press("Leave now") }
    h.shot("far") { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, Place("Pune", LL(18.5286, 73.8743), "city"))); wait("direct trains"); drag(200, 600, 100); press("All "); has("Deccan") }
    h.shot("station_long") { mumbai(); start(); shell.openPlace(csmt); wait("Long-distance"); drag(200, 760, 60); has("All ") }
    h.shot("usual") { sample(); start(); hands.usual = Pace.Guess(1140.0, .8); shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("For you usually"); wait("Rain likely"); drag(200, 600, 150) }
    h.shot("offline_way") { sample(); start(); Net.broken = true; Ways.local = Local(java.io.File("/home/claude/ext/gtfs/mt/tmp/segments"), java.io.File("/home/claude/naksha/app/src/main/assets/router"), app.naksha.store.Streets { z, x, y -> java.io.File("$W/tiles/$z/$x/$y.pbf").takeIf { it.exists() }?.let { Http.gunzip(it.readBytes()) } }::name); shell.mode = Mode.BIKE; shell.go(RoutePage(shell, Place("Rijnsweerd", LL(52.0705, 5.1450)))); wait("there by"); wait("phone"); drag(200, 600, 200); has("Worked out on the phone"); Net.broken = false }
    h.shot("bump") { sample(); start(); shell.mode = Mode.BIKE; shell.go(RoutePage(shell, Place("Rijnsweerd", LL(52.0705, 5.1450)))); wait("there by"); tap("Practise this trip without moving"); var n = 0; while (texts().none { it.startsWith("Speed breaker") } && n++ < 900) { hands.trip!!.tick(); pump(20) }; has("Speed breaker"); pump(300); Ways.local = null }
    h.shot("day") { sample(); start(); shell.go(DayPage(shell)); press("All of"); wait("Show the way"); has("Travelling") }
    h.shot("day_more") { sample(); prefs.saved = prefs.saved + listOf(dom.copy(role = "star"), Place("TivoliVredenburg", LL(52.0923, 5.1135), "theatre", "", "W6", role = "star")); start(); shell.go(DayPage(shell)); press("All of"); wait("Show the way") }
    h.shot("fix_new") { sample(); start(); shell.go(FixPage(shell, Place("Dropped pin", LL(52.09, 5.12), "pin"))); press("Chemist"); has("Send the note") }
    h.shot("fix_sent") { sample(); start(); shell.go(FixPage(shell, dom.copy(tags = mapOf("opening_hours" to "Mo-Su 10:00-17:00")))); val f = all().filterIsInstance<android.widget.EditText>()[1]; f.setText("whenever"); press("Send the note"); hasNot("Thank you"); f.setText("Mo-Su 09:00-18:00"); all().filterIsInstance<android.widget.EditText>()[1].setText("Mo-Su 09:00-18:00"); press("Send the note"); wait("Thank you") }
    h.shot("osm") { sample(); start(); shell.go(OsmPage(shell)); has("Make a free account"); has("Sign in"); hasNot("Client ID") }
    h.shot("traffic") { sample(); start(); prefs.key("tomtom", "abcdef123456"); shell.go(TrafficPage(shell)); has("3456"); hasNot("abcdef") }
    h.shot("big_city", font = 1.35f) { mumbai(); start(); shell.go(CityPage(shell, shell.cities[0])); wait("Western line") }
    h.shot("big_far", font = 1.35f) { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, Place("Pune", LL(18.5286, 73.8743), "city"))); wait("direct trains"); drag(200, 600, 100) }
    h.shot("trip_dark", dark = true) { mumbai(); start(); shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, ghatkopar)); wait("Go to"); drag(200, 600, 100) }
    h.shot("areas_low") { sample(); start(); shell.go(AreasPage(shell)); pump(400); has("Offline directions"); has("Mumbai, Pune") }
    h.shot("hub_train") { mumbai(); start(); drag(200, 760, 200); tap("Stations nearby"); wait("Railway stations"); has("Metro stations"); has("Goregaon"); has("km") }
    h.shot("hub_bus") { mumbai(); start(); shell.go(HubPage(shell, "bus")); wait("Hospital Vedant"); has("State buses"); has("327") }
    h.shot("hub_air") { mumbai(); start(); shell.go(HubPage(shell, "air")); wait("Chhatrapati"); has("Navi Mumbai") }
    h.shot("hub_town") { loc.at = LL(23.2, 80.1); map.go(LL(23.2, 80.1), 13.0, false); start(); Net.town = true; shell.go(HubPage(shell, "bus")); wait("From the map"); Net.town = false }
    h.shot("hub_far") { loc.at = LL(23.2, 80.1); map.go(LL(23.2, 80.1), 13.0, false); start(); shell.go(HubPage(shell, "train")); wait("Long-distance trains"); has("km") }
    h.shot("hub_offline") { mumbai(); start(); Net.broken = true; shell.go(HubPage(shell, "bus")); wait("No connection"); press("Trains"); wait("Goregaon"); Net.broken = false }
    h.shot("bus_stop") { mumbai(); start(); shell.openPlace(Place("Goregaon Station (E)", LL(19.1653, 72.8504), "bus_station")); wait("live"); drag(200, 760, 80); has("State buses"); has("2 min late"); has("Swargate"); has("ends here"); has("All routes from here") }
    h.shot("bus_route") { mumbai(); start(); shell.go(BusPage(shell, "mumbai", "327", "Shivshahi Prakalp; Mantri Park")); wait("Oberoi Mall"); wait("2 buses") }
    h.shot("bus_trip") { mumbai(); start(); shell.mode = Mode.BUS; shell.go(RoutePage(shell, Place("Kurla", LL(19.0656, 72.8793), "suburb"))); wait("Walk to Oberoi Mall"); drag(200, 600, 100); has("Bus 341 AS"); has("about"); has("16 km/h") }
    h.shot("airport") { mumbai(); start(); shell.openPlace(Place("Mumbai Airport", LL(19.0887, 72.8679), "aerodrome")); wait("From Bengaluru"); drag(200, 760, 80); has("To Delhi"); hasNot("VTHNB") }
    fun Play.raj(at: Int): Run { var r: Run? = null; val n = India(java.io.File("/home/claude/naksha/app/src/main/assets/transit/india.bin").inputStream()); val t = n.find("12951").first(); val c = java.util.Calendar.getInstance(); r = Run.of(n, t, c)!!; val d = System.currentTimeMillis() - at * 60_000L; return Run(r.number, r.title, r.stops, d) }
    h.shot("track_clock") { mumbai(); start(); shell.go(TrackPage(shell, raj(1230), true)); has("Between Surat and Vadodara"); has("not live"); has("free RailRadar key") }
    h.shot("track_gps") { loc.at = LL(22.0, 73.09); map.go(LL(22.0, 73.09), 9.0, false); start(); shell.go(TrackPage(shell, raj(1262), true)); press("I am on this train"); has("late"); has("GPS"); has("Vadodara"); has("now about") }
    h.shot("track_live") { mumbai(); start(); prefs.key("railradar", "rr_test"); shell.go(TrackPage(shell, raj(1240), true)); press("Live"); wait("18 min late"); has("RailRadar"); has("platform 1") }
    h.shot("track_wrong") { mumbai(); start(); loc.at = LL(12.97, 77.59); shell.go(TrackPage(shell, raj(1230), true)); press("I am on this train"); has("You are not near") }
    h.shot("track_local") { loc.at = LL(19.142, 72.846); map.go(LL(19.142, 72.846), 13.0, false); start(); shell.openPlace(Place("Goregaon", LL(19.1649, 72.8495), "station")); wait("Next local trains"); press("Churchgate"); val row = all().filterIsInstance<android.widget.TextView>().first { it.text == "Slow" && it.isShown }; var v: android.view.View? = row; while (v != null && !v.isClickable) v = v.parent as? android.view.View; v!!.performClick(); pump(400); has("I am on this train"); has("Goregaon") }
    h.shot("track_dark", dark = true) { loc.at = LL(22.0, 73.09); map.go(LL(22.0, 73.09), 9.0, false); start(); shell.go(TrackPage(shell, raj(1262), true)); press("I am on this train") }
    h.shot("big_bus", font = 1.35f) { mumbai(); start(); shell.mode = Mode.BUS; shell.go(RoutePage(shell, Place("Kurla", LL(19.0656, 72.8793), "suburb"))); wait("Walk to Oberoi Mall"); drag(200, 600, 100) }
    fun Play.matheran() { loc.at = LL(19.045, 73.235); map.go(LL(19.045, 73.235), 12.0, false); start() }
    h.shot("terrain") { matheran(); map.go(LL(19.07, 73.25), 12.4, false); prefs.put("layer", "terrain"); shell.applyLook(); tap("Map type") }
    h.shot("treks") { matheran(); drag(200, 760, 60); tap("Treks"); wait("Rajmachi Trail"); has("Chanderi Fort"); drag(200, 760, 60); has("Lohagad Fort"); has("1032 m high"); hasNot("Lohgad") }
    h.shot("trek_trail") { matheran(); shell.go(TreksPage(shell)); wait("Chanderi Fort"); press("Chanderi Fort"); wait("m up"); wait("m down"); has("Walk it the other way") }
    h.shot("trek_top") { matheran(); shell.go(TopPage(shell, Place("Chanderi", LL(19.0638, 73.2464), "peak", "701 m high"))); wait("From Tamsai"); wait("Get there"); has("before the top") }
    h.shot("trek_record") { matheran(); shell.go(TreksPage(shell)); wait("Chanderi Fort"); press("Chanderi Fort"); wait("m up"); press("Start"); val t = hands.track!!; val line = Trail.even(t.follow!!.line, 500); var ms = System.currentTimeMillis() - 3600_000; for (p in line.take(210)) { ms += 15_000; t.heard(p, hills(p.lat, p.lon), 6f, ms) }; loc.at = line[210]; map.me(line[210], null, 6f, 0f); map.go(line[210], 14.4, false); shell.refresh(shell.page); pump(3000); has("left"); has("walked"); has("At this pace"); hasNot("off the trail") }
    h.shot("trek_off", dark = true) { matheran(); val f = Trail("x", "Chanderi Fort", listOf(Trail.even(listOf(LL(19.05, 73.23), LL(19.07, 73.25)), 50))); shell.record("Chanderi Fort", f); val t = hands.track!!; var ms = System.currentTimeMillis() - 3600_000; for (i in 0..60) { ms += 15_000; t.heard(LL(19.05 + i * .0002, 73.23 + i * .0001), 200.0, 6f, ms) }; loc.at = LL(19.062, 73.236); map.me(loc.at!!, null, 6f, 0f); map.go(loc.at!!, 13.8, false); pump(3000); has("off the trail") }
    h.shot("trek_saved") { matheran(); shell.record("Chanderi Fort", null); val t = hands.track!!; var ms = System.currentTimeMillis() - 7200_000; for (p in Trail.even(listOf(LL(19.0528, 73.2261), LL(19.0584, 73.2350), LL(19.0665, 73.2415), LL(19.0638, 73.2464)), 300)) { ms += 20_000; t.heard(p, 100.0, 6f, ms) }; pump(500); typed = "Chanderi from Tamsai"; press("Finish"); typed = null; wait("Saved. You were on the move"); has("Share with OpenStreetMap"); if (hands.track != null) throw IllegalStateException("still recording"); if (hands.treks.all().size != 1) throw IllegalStateException("not kept") }
    h.shot("trek_give") { matheran(); shell.record("Chanderi Fort", null); val t = hands.track!!; var ms = System.currentTimeMillis() - 7200_000; for (p in Trail.even(listOf(LL(19.0528, 73.2261), LL(19.0665, 73.2415)), 300)) { ms += 20_000; t.heard(p, 100.0, 6f, ms) }; pump(500); typed = "Chanderi from Tamsai"; press("Finish"); typed = null; wait("Saved. You were"); prefs.key("osm_token", "x"); press("Share with OpenStreetMap"); has("Share for everyone"); has("first and last 200 m") }
    h.shot("trek_given") { matheran(); hands.treks.all().forEach { hands.treks.delete(it) }; shell.record("Rajmachi", null); val t = hands.track!!; var ms = System.currentTimeMillis() - 7200_000; for (p in Trail.even(listOf(LL(19.0528, 73.2261), LL(19.0665, 73.2415)), 300)) { ms += 20_000; t.heard(p, 100.0, 6f, ms) }; typed = "Chanderi from Tamsai"; press("Finish"); typed = null; wait("Saved. You were"); prefs.key("osm_token", "x"); press("Share with OpenStreetMap"); press("Share for everyone"); wait("Thank you"); shell.back(); shell.go(TreksPage(shell, "mine")); wait("shared with OpenStreetMap") }
    h.shot("trek_gpx") { matheran(); shell.go(TreksPage(shell, "mine")); press("Open a GPX file"); wait("Fort by GPX"); has("360 m up") }
    h.shot("trek_none") { matheran(); Net.broken = true; shell.go(TreksPage(shell)); wait("No connection"); Net.broken = false; press("Try again"); wait("Rajmachi Trail") }
    h.shot("trek_big", font = 1.35f) { matheran(); shell.go(TreksPage(shell)); wait("Chanderi Fort"); press("Chanderi Fort"); wait("m up") }
    app.naksha.net.Http.standBytes = { u -> street(u.endsWith("3")) }
    fun Play.stormy(f: Play.() -> Unit) { Net.storm = true; try { mumbai(); start(); wait("Heavy Rain here"); f() } finally { Net.storm = false } }
    h.shot("warn_home") { stormy { has("IMD Mumbai") } }
    h.shot("warn_one") { stormy { press("Heavy Rain here"); has("You are inside this area"); has("Emergency: 112") } }
    h.shot("warn_list") { stormy { shell.go(WarnListPage(shell)); has("Elsewhere in India"); has("Dense Fog") } }
    h.shot("warn_route") { stormy { shell.mode = Mode.TRAIN; shell.go(RoutePage(shell, Place("Kurla", LL(19.0656, 72.8793), "suburb"))); wait("Heavy Rain on the way") } }
    h.shot("warn_trek") { stormy { shell.go(TrailPage(shell, Trail("x", "Chanderi Fort", listOf(listOf(LL(19.0528, 73.2261), LL(19.0665, 73.2415), LL(19.0989, 73.2529)))))); wait("Rivers here may rise"); has("Heavy Rain on this trail"); has("10 times the usual flow") } }
    // All OpenStreetMap servers hang, as on the morning of 25 December 2026. The list has to be there all the same.
    fun Play.home2() { loc.at = LL(19.1733, 72.8772); map.go(LL(19.1733, 72.8772), 15.5, false); start(); map.me(LL(19.1733, 72.8772), null, 12f, 0f) }
    fun Play.quick(what: String) { val t = System.currentTimeMillis(); wait(what); val d = System.currentTimeMillis() - t; println("   $name: first answer after $d ms"); if (d > 4000) { println("FAIL $name: slow"); hs.problems++ } }
    h.shot("near_busy") { Net.busy = true; home2(); drag(200, 760, 200); press("Food nearby"); quick("Sai Shraddha"); drag(200, 700, 80); has("Sagar Ratna"); has("Overture Maps. Nobody has checked"); has("Search in Google Maps"); hasNot("Looking around"); Net.busy = false }
    h.shot("near_atm", dark = true) { Net.busy = true; home2(); drag(200, 760, 200); press("ATM nearby"); quick("Bank of Baroda"); has("State Bank of India ATM"); Net.busy = false }
    h.shot("near_coffee") { home2(); drag(200, 760, 200); press("Coffee nearby"); quick("Filter Kaapi House"); has("Café Coffee Day"); hasNot("Net Point") }
    h.shot("near_none") { Net.broken = true; home2(); shell.go(NearbyPage(shell, Services.categories.first { it.id == "police" })); wait("No connection"); has("Try again"); has("Search in Google Maps"); Net.broken = false; press("Try again"); wait("Nothing of this kind") }
    h.shot("near_place") { home2(); shell.go(NearbyPage(shell, Services.categories.first { it.id == "food" })); wait("Sai Shraddha"); press("Sai Shraddha"); wait("+91222840"); drag(200, 760, 60); has("Been here? Put it on OpenStreetMap"); has("Look in Google Maps"); press("Been here?"); has("do not copy from Google Maps"); shell.back() }
    h.shot("near_search") { home2(); press("Search for a place"); all().filterIsInstance<android.widget.EditText>().first().setText("wellness"); wait("Wellness Forever") }
    fun Play.ready() { hands.prefs = prefs }
    h.shot("mix") { mumbai(); start(); shell.mode = Mode.MIX; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("₹"); pump(400); has("towards"); drag(200, 600, 100); has("Other ways to go") }
    h.shot("mix_dark", dark = true) { mumbai(); start(); shell.mode = Mode.MIX; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("₹"); pump(400) }
    h.shot("mix_big", font = 1.35f) { mumbai(); start(); shell.mode = Mode.MIX; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("₹"); pump(400); drag(200, 600, 100) }
    h.shot("mix_offline") { mumbai(); start(); Net.broken = true; shell.mode = Mode.MIX; shell.go(RoutePage(shell, Place("CSMT", LL(18.9398, 72.8354), "station"))); wait("₹"); Net.broken = false }
    h.shot("fares") { home2(); shell.go(FarePage(shell, Fares.areas[0], 5000.0)); has("₹27"); has("+25%"); has("₹91"); typed = "30, 1.5, 20"; press("Change"); typed = null; has("₹100"); press("Back to the official rate"); has("₹91") }
    h.shot("fares_all") { home2(); shell.go(FarePage(shell, null)); has("Chandigarh"); has("Kolkata") }
    h.shot("lit") { sample(); start(); prefs.put("lit", "on"); shell.mode = Mode.WALK; shell.go(RoutePage(shell, dom.copy(name = "Wilhelminapark", at = LL(52.0919737, 5.1307595)))); wait("there by"); drag(200, 600, 100); wait("marked as lit".let { "lit" }); has("Lit roads") }
    h.shot("things") { home2(); press("Things to do"); wait("Film City"); has("Wagheshwari Temple"); drag(200, 700, 80); has("Wikivoyage and Wikipedia"); hasNot("constituency") }
    h.shot("things_dark", dark = true) { home2(); press("Things to do"); wait("Film City"); press("Outdoors"); has("Manori Beach"); hasNot("Oberoi Mall") }
    h.shot("thing") { home2(); press("Things to do"); wait("Film City"); press("Manori Beach"); wait("dangerous for swimming"); has("₹2.50"); has("Read on Wikivoyage") }
    h.shot("things_off") { home2(); Net.broken = true; press("Things to do"); wait("No connection"); Net.broken = false; press("Try again"); wait("Film City") }
    h.shot("help") { home2(); shell.go(HelpPage(shell)); wait("Patel Stores"); has("No name on the map"); press("Maybe missing"); wait("Sai Shraddha"); hasNot("Hotel Vaishali"); press("Questions"); wait("footpath behind"); press("Missing details"); press("Patel Stores"); has("Correct Patel Stores") }
    h.shot("help_list") { home2(); shell.go(HelpPage(shell)); wait("Patel Stores") }
    h.shot("timeline_off") { home2(); ready(); shell.go(TimelinePage(shell)); has("never sent anywhere"); press("Switch it on"); has("Keep days for"); if (!prefs.flag("diary")) throw IllegalStateException("not on") }
    fun Play.walked() { ready(); prefs.flag("diary", false, true); prefs.saved = listOf(Place("Nagari Niwara", LL(19.1733, 72.8772), "house", role = "home")); val c = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 1) }.timeInMillis
        val span = (System.currentTimeMillis() - c) / 100
        fun at(p: Int, a: LL) { hands.days.add(Days.Fix(c + p * span, a, 20f)) }
        at(0, LL(19.1733, 72.8772)); at(30, LL(19.1734, 72.8773)); at(60, LL(19.1700, 72.8700)); at(61, LL(19.1662, 72.8600)); at(62, LL(19.1650, 72.8498)); at(80, LL(19.1650, 72.8497)); at(95, LL(19.1651, 72.8497)) }
    h.shot("timeline") { home2(); walked(); shell.go(TimelinePage(shell)); wait("Home"); has("Somewhere"); has("By vehicle"); has("Today"); press("Look up"); pump(900) }
    h.shot("timeline_dark", dark = true) { home2(); walked(); shell.go(TimelinePage(shell)); wait("Home") }
    h.shot("backup") { home2(); ready(); prefs.saved = listOf(Place("Gateway", LL(18.922, 72.8347), role = "star", list = "Trips", note = "sunrise")); prefs.key("osm_token", "SECRET"); prefs.flag("muted", false, true); hands.treks.save(Trail("x", "Rajmachi", listOf(listOf(LL(18.8, 73.4), LL(18.81, 73.41)))), true); shell.go(BackupPage(shell)); press("Save a backup"); pump(900)
        val f = hands.filed ?: throw IllegalStateException("no file"); val t = String(f.second); if ("SECRET" in t) throw IllegalStateException("a key is in the backup"); if (!f.first.endsWith(".json")) throw IllegalStateException(f.first)
        prefs.saved = listOf(Place("Mine", LL(19.0, 72.9), role = "star")); prefs.m.remove("muted"); hands.treks.all().forEach { hands.treks.delete(it) }
        val b = app.naksha.store.Backup.look(t)!!; val r = app.naksha.store.Backup.restore(b, prefs, hands.treks, hands.days); if (r != (1 to 1) || prefs.saved.size != 2 || prefs.saved.last().let { it.list != "Trips" || it.note != "sunrise" } || !prefs.flag("muted") || hands.treks.all().single().name != "Rajmachi") throw IllegalStateException("restored $r ${prefs.saved}")
        if (app.naksha.store.Backup.restore(b, prefs, hands.treks, hands.days) != (0 to 0)) throw IllegalStateException("twice"); if (app.naksha.store.Backup.look("{}") != null) throw IllegalStateException("anything goes") }
    h.shot("takeout") { sample(); start(); prefs.saved = emptyList(); Bring.pace = 10; hands.given = "Want to go.csv" to "Title,Note,URL,Comment\nDomtoren,,https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x47c66f5d5a5a5a5a:0x1,\nNowhere Cafe,,https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x47c66f5d5a5a5a5a:0x2,\nExact,,\"https://www.google.com/maps/search/52.09,5.12\",".toByteArray(); shell.go(TakeoutPage(shell)); has("takeout.google.com"); press("Choose the file"); wait("Done"); has("1 was not found"); has("Nowhere Cafe"); println("   brought: " + prefs.saved.map { it.name + "/" + it.list }); if (prefs.saved.none { it.name == "Exact" && it.list == "Want to go" }) throw IllegalStateException("no exact") }
    for (g in listOf("look", "move", "map", "live", "mine", "osm")) h.shot("settings_$g", dark = g == "map") { home2(); shell.go(SettingsPage(shell, g)); pump(300) }
    h.shot("sea") { mumbai(); start(); shell.openPlace(Place("Juhu Beach", LL(19.0989, 72.8265), "beach")); wait("The sea now"); drag(200, 760, 200); has("Slight waves, 0.9 m"); has("tide about"); has("Up to 1.6 m") }
    fun Play.edit(i: Int, t: String) { all().filterIsInstance<android.widget.EditText>()[i].setText(t); pump(300) }
    h.shot("tabs_recent") { home2(); prefs.recent = listOf(Place("Chhatrapati Shivaji Maharaj International Airport", LL(19.09, 72.86), "aerodrome", "Chhatrapati Shivaji Maharaj International Airport, V K Krishna Marg, Sutar Pakhadi, Mumbai", "W1"), Place("Goregaon station", LL(19.165, 72.849), "station")); prefs.put("latest", """{"version":"9.0"}"""); shell.refresh(shell.page); pump(400); has("Version 9.0 is out"); drag(200, 760, 60); has("V K Krishna Marg"); for (t in listOf("Nearby", "Things to do", "Contribute")) { val v = all().filterIsInstance<android.widget.TextView>().first { it.text.toString() == t }; val p = v.parent as View; val off = v.left + v.width / 2 - p.width / 2; if (kotlin.math.abs(off) > 2 || p.width <= v.width) throw IllegalStateException("$t is off by $off") } }
    h.shot("give") { home2(); press("Contribute"); has("Your first one"); has("Sign in to OpenStreetMap"); has("Add village"); drag(200, 700, 80); has("Missing names and hours") }
    h.shot("give_signed", dark = true) { home2(); prefs.key("osm_token", "x"); prefs.key("osm_user", "asha"); press("Contribute"); wait("7 changes to the map, 2 traces"); has("Next: 10"); has("All your changes") }
    h.shot("give_tabs") { home2(); press("Things to do"); wait("Film City"); press("Contribute"); has("Easy ones"); press("Nearby"); has("Where to?") }
    h.shot("add_village") { home2(); prefs.key("osm_token", "x"); prefs.key("osm_user", "asha"); press("Contribute"); press("Add village"); map.go(LL(24.51234, 86.61234), 15.0, false); pump(900); press("Use this point"); has("km from you"); has("Name in Hindi"); hasNot("Opening hours"); hasNot("Phone") }
    h.shot("village_sent") { home2(); prefs.key("osm_token", "x"); prefs.key("osm_user", "asha"); shell.go(FixPage(shell, Place("Dropped pin", LL(24.51234, 86.61234), "pin"), "Village")); press("Put it on the map"); hasNot("Thank you"); edit(0, "Sonajore"); edit(1, "सोनाजोर"); press("Put it on the map"); wait("Thank you"); if ("place" !in Net.sent || "Sonajore" !in Net.sent || "name:hi" !in Net.sent || "24.512" !in Net.sent) throw IllegalStateException(Net.sent); shell.home(); press("Contribute"); wait("Added Sonajore") }
    h.shot("kinds") { home2(); shell.go(FixPage(shell, Place("Dropped pin", shell.me!!, "pin"))); has("where you are now"); press("All kinds"); has("Hamlet or tola"); has("Tea stall"); edit(0, "chakki"); has("Flour mill"); hasNot("Tea stall"); press("Flour mill"); has("What is here?"); has("Flour mill") }
    h.shot("kinds_all") { home2(); shell.go(FixPage(shell, Place("Dropped pin", shell.me!!, "pin"))); press("All kinds") }
    h.shot("kind_own") { home2(); prefs.key("osm_token", "x"); shell.go(FixPage(shell, Place("Dropped pin", shell.me!!, "pin"))); press("All kinds"); edit(0, "wrestling pit"); press("Goes as a note"); has("wrestling pit"); has("Send the note"); press("Send the note"); wait("Thank you"); has("Local mappers") }
    h.shot("report") { home2(); shell.go(ReportPage(shell, shell.me!!)); press("Send the note"); hasNot("Thank you"); press("Road is closed"); press("Send the note"); wait("Thank you") }
    h.shot("report_form") { home2(); shell.go(ReportPage(shell, shell.me!!)); press("Path is blocked") }
    h.shot("village_search") { home2(); hands.list(); tap("Search for a place"); edit(0, "Sonajore"); wait("Villages, from GeoNames"); has("Jhajha, Banka, Bihar") }
    h.shot("village_place") { home2(); hands.list(); tap("Search for a place"); edit(0, "Sonajore"); wait("Villages, from GeoNames"); press("Jhajha, Banka, Bihar"); wait("Do you know it?"); has("a kilometre or more off"); press("Do you know it?"); has("Show where it is"); edit(0, "Sonajore"); press("Send the note"); hasNot("Thank you") }
    h.shot("village_hint") { home2(); tap("Search for a place"); edit(0, "Sonajore"); wait("Is it a village?"); press("Is it a village?"); has("Get the list, about 15 MB") }
    h.shot("give_big", font = 1.3f) { home2(); press("Contribute") }
    h.shot("crash_clear") { home2(); hands.report = "Naksha 1.8.2, x"; shell.go(SettingsPage(shell)); press("Delete the crash report"); hasNot("crash report") }
    h.shot("street_key") { mumbai(); start(); shell.go(StreetKeyPage(shell)); typed = "abc"; press("Client token"); has("begins with MLY"); typed = "MLY|1|2"; press("Client token"); typed = null; has("Show photo streets") }
    h.shot("street_flat") { mumbai(); start(); prefs.key("mapillary", "MLY|1|2"); shell.look(LL(19.1649, 72.8495)); wait("By asha"); pump(800); has("CC BY-SA") }
    h.shot("street_round") { mumbai(); start(); prefs.key("mapillary", "MLY|1|2"); shell.look(LL(19.1649, 72.8495)); wait("By asha"); pump(600); press("Next"); pump(1200); has("By asha") }
    println(if (h.problems == 0) "ALL GOOD" else "${h.problems} PROBLEMS")
    System.exit(0)
}
