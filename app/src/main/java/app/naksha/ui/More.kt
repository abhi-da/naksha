package app.naksha.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.InputType
import android.text.format.DateUtils
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.Saver
import app.naksha.net.Services
import app.naksha.store.Area
import app.naksha.store.Cover

fun megabytes(b: Long) = if (b < 950_000) "${b / 1000}\u00a0KB" else "%.1f\u00a0MB".format(b / 1e6).replace(".0\u00a0", "\u00a0")

/** Areas kept on the phone. */
class AreasPage(s: Shell) : Page(s) {
    var open = false
    override fun whole(): View {
        val areas = s.tiles.areas()
        val run = Running.saver
        val list = c.col {
            put(c.text("A saved area opens without a connection, and you can search the names in it. Trains and metro always work offline.", 16, l.ink2), MATCH, l = 16, r = 16, t = 4, b = 14)
            put(c.button("Save an area", "plus") { s.swap(FramePage(s)) }, MATCH, l = 16, r = 16, b = 14)
            if (run != null) put(c.item("down", Running.name, if (run.finished) run.error else "${run.done.get() * 100 / run.total} %, ${megabytes(run.bytes.get())}", c.link(if (run.finished) "OK" else "Stop") { if (run.finished) Running.saver = null else run.cancel(); s.refresh(this@AreasPage) }), MATCH)
            for (a in areas) put(c.item("map", a.name, megabytes(a.bytes) + ", saved " + DateUtils.getRelativeTimeSpanString(a.time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString().let { if (it.contains(',')) "on $it" else it.lowercase() },
                c.round("trash", "Delete ${a.name}", 20, 0, l.ink2) { ask(a) }.apply { minimumWidth = dp(44); minimumHeight = dp(44) }) { s.home(); s.map.fit(listOf(LL(a.box.south, a.box.west), LL(a.box.north, a.box.east))) }, MATCH)
        }
        return scrolling(bar("Offline maps"), c.col { put(list, MATCH); put(roadData(this@AreasPage) { s.refresh(this@AreasPage) }, MATCH) })
    }

    private fun ask(a: Area) {
        AlertDialog.Builder(c, dialogTheme()).setTitle("Delete ${a.name}?").setMessage("This frees ${megabytes(a.bytes)}. You can save the area again at any time.").setNegativeButton("Keep", null)
            .setPositiveButton("Delete") { _, _ -> Bg.run({ s.tiles.remove(a) }) { s.refresh(this) } }.show()
    }

    /** While a file is coming in, look every second. */
    private val watch = object : Runnable { override fun run() { if (s.page !== this@AreasPage) return; if (s.hands.roads.look().isNotEmpty()) { s.refresh(this@AreasPage); s.postDelayed(this, 1500) } else s.refresh(this@AreasPage) } }
    override fun shown() { Running.changed = { s.refresh(this) }; s.removeCallbacks(watch); if (s.hands.roads.look().isNotEmpty()) s.postDelayed(watch, 1500) }
    override fun gone() { Running.changed = null; s.removeCallbacks(watch) }
    fun again() { s.removeCallbacks(watch); s.postDelayed(watch, 600) }
}

fun dialogTheme() = if (Kit.look.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

/** The download that is going on. It carries on while you use the rest of the app. */
object Running { var saver: Saver? = null; var name = ""; var changed: (() -> Unit)? = null }

/** Frame the part of the map to keep. */
@SuppressLint("SetTextI18n")
class FramePage(s: Shell) : Page(s) {
    private var frame: View? = null
    private lateinit var size: android.widget.TextView
    private lateinit var save: LinearLayout
    private var fits = true
    override val quiet = true

    private fun box(): Box {
        val b = s.map.box
        val w = s.width.coerceAtLeast(1).toDouble()
        val h = s.height.coerceAtLeast(1).toDouble()
        val r = rect()
        return Box(b.north - (b.north - b.south) * r.bottom / h, b.west + (b.east - b.west) * r.left / w, b.north - (b.north - b.south) * r.top / h, b.west + (b.east - b.west) * r.right / w)
    }

    private fun rect() = RectF(dp(24).toFloat(), (s.over + dp(76)).toFloat(), (s.width - dp(24)).toFloat(), (s.height - s.sheet.resting - dp(36)).toFloat())

    override fun head() = c.col {
        put(c.text("Save this area", 22, l.ink, Kit.strong, 1), MATCH, l = 20, r = 20)
        size = c.text("", 16, l.ink2, lines = 2)
        put(size, MATCH, l = 20, r = 20, t = 6)
        save = c.button("Save", "down") { start() }
        put(save, MATCH, l = 16, r = 16, t = 16)
        tell()
    }

    private fun tell() {
        val n = Cover.count(box())
        fits = n <= Cover.MAX_TILES
        size.text = if (fits) "Move and zoom the map to fit the frame. About ${megabytes(n * 22_000L)}." else "Too large for one download. Zoom in a little."
        save.alpha = if (fits) 1f else .35f
        save.isEnabled = fits
    }

    private fun start() {
        val b = box()
        if (Running.saver?.finished == false) { s.say("Another area is still being saved"); return }
        s.say("Saving. You can keep using the map")
        val mid = b.center
        Bg.run({ Services.reverse(mid) }) { r ->
            val p = r.getOrNull()
            val name = p?.address?.split(", ")?.let { a -> a.getOrNull(a.size - 3) ?: a.firstOrNull() }?.takeIf { it.isNotEmpty() } ?: p?.name ?: "Saved area"
            Running.name = name
            Running.saver = Saver(s.tiles, name, b) { x ->
                if (x.finished) { if (x.error.isEmpty()) { Running.saver = null; s.say("$name is saved, ${megabytes(x.bytes.get())}") } else s.say(x.error) }
                Running.changed?.invoke()
            }.also { it.start() }
        }
        s.home()
    }

    override fun shown() {
        val v = object : View(c) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(k: Canvas) {
                val r = rect()
                val q = dp(18).toFloat()
                p.style = Paint.Style.FILL; p.color = if (l.dark) 0x99000000.toInt() else 0x59161B19
                k.drawPath(Path().apply { fillType = Path.FillType.EVEN_ODD; addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW); addRoundRect(r, q, q, Path.Direction.CW) }, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = dp(3).toFloat(); p.color = if (l.dark) l.ink else l.surface
                k.drawRoundRect(r, q, q, p)
            }
        }
        frame = v
        s.addView(v, 1, FrameLayout.LayoutParams(MATCH, MATCH))
        s.map.north()
        tell()
        s.post { v.invalidate(); tell() }
    }
    override fun gone() { frame?.let { s.removeView(it) }; frame = null }
    override fun moved() { frame?.invalidate(); tell() }
    override fun tapped(at: LL, place: Place?, route: Int) {}
    override fun held(at: LL) {}
}

/** Settings in groups. [part] is the group shown, or none for the overview. */
class SettingsPage(s: Shell, private val part: String = "") : Page(s) {
    override fun whole(): View {
        val p = s.prefs
        fun LinearLayout.choice(title: String, key: String, values: List<String>, names: List<String>, first: String = values[0], then: () -> Unit) {
            put(c.text(title, 17, l.ink, Kit.medium), MATCH, l = 16, r = 16, t = 16)
            put(c.pick(names, values.indexOf(p.text(key, first)).coerceAtLeast(0)) { i -> p.put(key, values[i]); then() }, MATCH, l = 16, r = 16, t = 10)
        }
        fun LinearLayout.group(id: String, icon: String, title: String, sub: String) = put(c.item(icon, title, sub, c.icon("right", 18, l.ink3)) { s.go(SettingsPage(s, id)) }, MATCH)
        val list = c.col {
            when (part) {
                "" -> {
                    group("look", "sun", "Look and units", "Theme, kilometres, names, 3D buildings")
                    group("move", "go", "Getting around", "Voice, speed breakers, lit roads, fares")
                    group("map", "layers", "Map and places", "Offline maps, more places, weather, warnings")
                    group("live", "traffic", "Live data", "Traffic, trains and street photos")
                    group("mine", "key", "Privacy and history", "Recent places, timeline, what the app learns")
                    put(c.item("folder", "Backup and import", "One file, or your lists from Google Maps", c.icon("right", 18, l.ink3)) { s.go(BackupPage(s)) }, MATCH)
                    put(c.item("user", "OpenStreetMap", p.key("osm_user").ifEmpty { "Your account, and helping the map" }, c.icon("right", 18, l.ink3)) { s.go(SettingsPage(s, "osm")) }, MATCH)
                    put(c.gapLine(16), t = 8, b = 8)
                    put(c.item("info", "Credits and privacy", "Version " + app.naksha.BuildInfo.VERSION) { s.go(CreditPage(s)) }, MATCH)
                    s.hands.crash()?.let { t -> put(c.item("crash", "Share the last crash report") { s.hands.open(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, t), "Crash report")) }, MATCH); put(c.item("trash", "Delete the crash report") { s.hands.uncrash(); s.refresh(this@SettingsPage) }, MATCH) }
                }
                "look" -> {
                    choice("Appearance", "theme", listOf("system", "light", "dark"), listOf("System", "Light", "Dark")) { s.hands.redraw() }
                    choice("Distances", "units", listOf("km", "mi"), listOf("Kilometres", "Miles")) { Fmt.miles = p.text("units") == "mi"; s.refresh(this@SettingsPage) }
                    choice("Names on the map", "names", listOf("en", "local"), listOf("English", "Local language")) { p.flag("english", true, p.text("names") == "en"); s.applyLook(); s.refresh(this@SettingsPage) }
                    put(c.gapLine(16), t = 20, b = 6)
                    put(c.toggle("cube", "3D buildings", "When the map is tilted", p.flag("buildings", true)) { p.flag("buildings", true, it); s.applyLook() }, MATCH)
                }
                "move" -> {
                    put(c.toggle("sound", "Spoken directions", null, !p.flag("muted")) { p.flag("muted", false, !it) }, MATCH)
                    put(c.toggle("warn", "Speed breaker warnings", "Where they are on the map", p.flag("breakers", true)) { p.flag("breakers", true, it) }, MATCH)
                    choice("Prefer lit roads on foot", "lit", listOf("auto", "on", "off"), listOf("After dark", "Always", "Never")) { s.refresh(this@SettingsPage) }
                    put(c.text("Only streets that somebody has marked as lit on OpenStreetMap count. It needs a connection.", 14, l.ink3), MATCH, l = 16, r = 16, t = 8, b = 8)
                    put(c.item("rupee", "Auto and taxi fares", "The official rates, city by city") { s.go(FarePage(s, null)) }, MATCH)
                }
                "map" -> {
                    put(c.item("down", "Offline maps", "Map, search and directions without a connection") { s.go(AreasPage(s)) }, MATCH)
                    put(c.toggle("shop", "More places", "Shops and food from Overture Maps too. About 1 MB for a new neighbourhood", !p.flag("nooverture")) { p.flag("nooverture", false, !it); app.naksha.net.Around.wide = it }, MATCH)
                    put(c.item("city", "Villages of India", if (s.hands.villages.here) "On this phone. Found in every search" else "For places missing on the map. Download of 15 MB, once") { s.go(VillagePage(s)) }, MATCH)
                    put(c.toggle("cloudsun", "Weather and air quality", "On the first screen", p.flag("sky", true)) { p.flag("sky", true, it) }, MATCH)
                    put(c.toggle("warn", "Official warnings", "Storm, flood, heat and more, in India", p.flag("warnings", true)) { p.flag("warnings", true, it) }, MATCH)
                    put(c.item("list", "Warnings in force", "Everywhere in India") { s.go(WarnListPage(s)) }, MATCH)
                    put(c.item("planet", "Servers", "Change where searches and routes are sent") { s.go(ServersPage(s)) }, MATCH)
                }
                "live" -> {
                    put(c.item("traffic", "Live traffic", if (p.key("tomtom").isEmpty()) "Off. Needs a free TomTom key" else "From TomTom") { s.go(TrafficPage(s)) }, MATCH)
                    put(c.item("train", "Live trains", if (p.key("railradar").isEmpty()) "GPS on board. Elsewhere it needs a free key" else "From RailRadar") { s.go(LiveTrainPage(s)) }, MATCH)
                    put(c.item("camera", "Street photos", if (p.key("mapillary").isEmpty()) "Off. Needs a free Mapillary token" else "From Mapillary") { s.go(StreetKeyPage(s)) }, MATCH)
                    put(c.text("Live buses and planes need no key.", 14, l.ink3), MATCH, l = 16, r = 16, t = 10)
                }
                "mine" -> {
                    put(c.item("recent", "Timeline", if (p.flag("diary")) "On. Only on this phone" else "Off") { s.go(TimelinePage(s)) }, MATCH)
                    put(c.toggle("search", "Remember recent places", "Only on this phone", !p.flag("nohistory")) { p.flag("nohistory", false, !it) }, MATCH)
                    put(c.item("trash", "Clear recent places") { p.forget(); s.say("Cleared") }, MATCH)
                    put(c.toggle("clock", "Learn how long my trips take", "From your own driving. It stays on this phone", !p.flag("nolearn")) { p.flag("nolearn", false, !it) }, MATCH)
                    put(c.item("info", "What leaves this phone") { s.go(CreditPage(s)) }, MATCH)
                }
                "osm" -> {
                    put(c.item("user", "Your account", p.key("osm_user").ifEmpty { "Not signed in. Without one, corrections go as notes" }) { s.go(OsmPage(s)) }, MATCH)
                    put(c.item("plus", "Contribute", "Add a place, correct one, see what you gave") { s.home(); s.go(ContributePage(s)) }, MATCH)
                    put(c.item("edit", "Help the map", "Missing names and hours around you") { s.home(); s.go(HelpPage(s)) }, MATCH)
                    put(c.item("record", "Give your treks", "Open a recorded trek and share it") { s.home(); s.go(TreksPage(s, "mine")) }, MATCH)
                }
            }
        }
        return scrolling(bar(when (part) { "look" -> "Look and units"; "move" -> "Getting around"; "map" -> "Map and places"; "live" -> "Live data"; "mine" -> "Privacy and history"; "osm" -> "OpenStreetMap"; else -> "Settings" }), list)
    }
}

class ServersPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val list = c.col {
            put(c.text("The app uses free public servers, meant for light personal use. If you run your own, put its address here.", 16, l.ink2), MATCH, l = 16, r = 16, t = 4, b = 8)
            for ((k, name, now) in listOf(Triple("photon", "Search (Photon)", Services.photon), Triple("nominatim", "Place details (Nominatim)", Services.nominatim), Triple("overpass", "Nearby places (Overpass)", Services.overpass), Triple("valhalla", "Routes (Valhalla)", Services.valhalla)))
                put(c.item(null, name, now, c.icon("edit", 20, l.ink2)) { edit(k, name, now) }, MATCH)
        }
        return scrolling(bar("Servers"), list)
    }

    private fun edit(k: String, name: String, now: String) {
        val f = EditText(c).apply { setText(now); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSelection(text.length) }
        AlertDialog.Builder(c, dialogTheme()).setTitle(name).setView(FrameLayout(c).apply { pad(20, 8); addView(f) }).setNegativeButton("Cancel", null)
            .setNeutralButton("Use the default") { _, _ -> s.prefs.put("server_$k", ""); s.hands.redraw() }
            .setPositiveButton("Save") { _, _ ->
                val u = f.text.toString().trim().trimEnd('/')
                if (u.startsWith("https://")) { s.prefs.put("server_$k", u); s.hands.redraw() } else s.say("The address has to start with https://")
            }.show()
    }
}

class CreditPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val list = c.col {
            fun part(t: String, x: String, u: String? = null) = put(c.col { pad(16, 11); put(c.text(t, 17, l.ink, Kit.medium)); put(c.text(x, 15.5, l.ink2), t = 4); if (u != null) { background = touch(null); tap(null) { s.web(u) } } }, MATCH)
            put(c.heading("Privacy"), MATCH, t = 6)
            part("What leaves this phone", "Searches, the part of the map you look at, and the ends of a route go to the servers below, which see your internet address as any website does. There is no advertising and no tracking. Saved and recent places, and what the app learns from your trips, stay here, and so does the timeline if you switch it on. Corrections you send to OpenStreetMap are public.")
            part("This app", "Free software. See the source, report a fault or help to build it.", app.naksha.net.Latest.REPO)
            put(c.heading("Map data"), MATCH, t = 14)
            part("OpenStreetMap contributors", "Streets, places, opening hours. Open Database Licence.", "https://www.openstreetmap.org/copyright")
            part("OpenFreeMap and OpenMapTiles", "Map tiles.", "https://openfreemap.org")
            part("Photon by komoot, Nominatim, Overpass", "Search, place details and places nearby.", "https://photon.komoot.io")
            part("Overture Maps Foundation, overturemaps.org", "More places nearby: © Overture Maps Foundation, with data from Meta, Microsoft, Foursquare and others. Community Data License Agreement Permissive 2.0; Foursquare's part under the Apache License 2.0; AllThePlaces CC0. The app leaves out entries marked closed or doubtful.", "https://docs.overturemaps.org/attribution/")
            part("GeoNames", "Villages of India, if you have downloaded the list. CC BY 4.0.", "https://www.geonames.org")
            part("Wikivoyage and Wikipedia", "Things to do, written by travellers. CC BY-SA 4.0. Pictures from Wikimedia Commons.", "https://en.wikivoyage.org")
            part("Valhalla, hosted by FOSSGIS", "Routes and spoken directions.", "https://valhalla.openstreetmap.de")
            part("EOxCloudless by EOX", "Satellite view. Contains modified Copernicus Sentinel data 2024. CC BY-NC-SA 4.0.", "https://cloudless.eox.at")
            part("Terrain Tiles", "Heights for the hills, contour lines and climbs, from Mapzen's collection of open elevation data on AWS (SRTM and others).", "https://registry.opendata.aws/terrain-tiles/")
            part("Metro of Indian cities", "Lines, stations, times and fares by India Metro, in the India GTFS collection. Open Database Licence.", "https://github.com/reclaimchennai/India_GTFS")
            part("Mumbai local trains", "Public timetables and fares of Western and Central Railway, compiled by TracksideTransport. Unofficial. Open Database Licence; names from Wikipedia, CC BY-SA 4.0.", "https://github.com/TracksideTransport/Mumbai-Suburban-Rail-GTFS")
            part("Long-distance trains", "Trains at a Glance 2026 of the Railway Board, read by the railways-mcp project (Apache licence 2.0). Not linked to Indian Railways.", "https://github.com/shubhamyadav8901/railways-mcp")
            part("SACHET", "Official warnings, National Disaster Management Authority of India. Public domain.", "https://sachet.ndma.gov.in")
            part("Mapillary", "Street photos by its contributors, CC BY-SA. Only with your own token.", "https://www.mapillary.com")
            part("Live buses", "Positions and timetables of the bus operators, via reclaim.city.", "https://reclaim.city")
            part("Planes", "adsb.lol, open data of volunteers with receivers. Open Database Licence. Airports: OurAirports, public domain.", "https://www.adsb.lol")
            part("Open-Meteo", "Weather, air quality, waves, tides and rivers. CC BY 4.0. Rivers from the Global Flood Awareness System. Air quality from the Copernicus Atmosphere Monitoring Service.", "https://open-meteo.com")
            part("Wikipedia, Wikidata, Wikimedia Commons", "Texts and pictures of places. Tap a picture for its author and licence.", "https://commons.wikimedia.org")
            put(c.heading("Software"), MATCH, t = 14)
            part("MapLibre Native", "Draws the map. BSD 2-Clause licence.", "https://maplibre.org")
            part("BRouter", "Finds the way on the phone. MIT licence. Its road data is made from OpenStreetMap.", "https://brouter.de")
            part("Barlow, Noto Sans Devanagari, Phosphor Icons", "Typefaces under the SIL Open Font Licence, icons under the MIT licence.")
        }
        return scrolling(bar("Credits and privacy"), list)
    }
}

/** Files for directions without a connection. */
fun roadData(page: AreasPage, changed: () -> Unit): View = with(page) {
    val box = s.hands.roads
    val coming = box.look()
    val have = box.have()
    c.col {
        put(c.gapLine(16), t = 18, b = 14)
        put(c.text("Offline directions", 20, l.ink, Kit.strong), l = 16)
        put(c.text("With the road data of your region, Naksha finds the way without a connection. It also keeps two-wheelers off roads where they are banned.", 16, l.ink2), MATCH, l = 16, r = 16, t = 8, b = 8)
        for (x in coming) put(c.item("down", app.naksha.net.Local.name(x.name), x.failed.ifEmpty { if (x.total > 0) "${x.done * 100 / x.total} % of ${megabytes(x.total)}" else "Waiting for the network" }, c.link("Stop") { box.stop(x.name); changed() }), MATCH)
        for (x in have) put(c.item("road", app.naksha.net.Local.name(x), megabytes(box.size(x)), c.round("trash", "Delete ${app.naksha.net.Local.name(x)}", 20, 0, l.ink2) { box.delete(x); changed() }.apply { minimumWidth = dp(44); minimumHeight = dp(44) }), MATCH)
        val taken = have + coming.map { it.name }
        val here = app.naksha.net.Local.square(s.me ?: s.map.center)
        val near = (listOf(here, app.naksha.net.Local.square(s.map.center)).distinct() + app.naksha.net.Local.INDIA.keys).distinct().filter { it !in taken }
        fun get(n: String) {
            s.say("Asking for the size…")
            Bg.run({ box.ask(n) }) { r ->
                val size = r.getOrDefault(-1)
                if (size <= 0) { s.say(if (r.isFailure) s.problem(r.exceptionOrNull()!!) else "There is no road data for this square"); return@run }
                AlertDialog.Builder(c, dialogTheme()).setTitle(app.naksha.net.Local.name(n)).setMessage("The road data is ${megabytes(size)}.").setNegativeButton("Cancel", null).setNeutralButton("On Wi-Fi only") { _, _ -> box.fetch(n, false); changed(); again() }.setPositiveButton("Download") { _, _ -> box.fetch(n, true); changed(); again() }.show()
            }
        }
        if (near.isNotEmpty()) put(c.heading("Get road data"), MATCH, t = 12, b = 4)
        for (n in near.take(if (open) 40 else 4)) put(c.item(null, app.naksha.net.Local.name(n), if (n == here) "Where you are" else null, c.icon("down", 20, l.ink2)) { get(n) }, MATCH)
        if (!open && near.size > 4) put(c.link("All regions of India") { open = true; changed() }, l = 6)
    }
}
