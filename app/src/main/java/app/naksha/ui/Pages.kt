package app.naksha.ui

import android.annotation.SuppressLint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.Around
import app.naksha.net.Bg
import app.naksha.net.Buses
import app.naksha.net.Flights
import app.naksha.net.Latest
import app.naksha.net.Services
import app.naksha.net.Villages

/** The first screen: a search field within reach of the thumb, and the places you go to. */
class HomePage(s: Shell) : Page(s) {
    private var more = false

    private fun quick(role: String, label: String, icon: String, on: String) = s.prefs.role(role).let { p ->
        c.chip(if (p == null) "Set $label" else label.replaceFirstChar { it.uppercase() }, if (p == null) icon else on) {
            if (p != null) s.go(RoutePage(s, p)) else s.go(SearchPage(s, "", "Where is $label?") { x -> s.prefs.save(x, role); s.back(); s.refresh(this); s.say("Saved as $label") })
        }
    }

    override fun head() = c.col {
        put(c.row {
            background = touch(shape(l.fill, 27), 27)
            minimumHeight = dp(54)
            put(c.icon("search", 22), 22, 22, l = 18, r = 12)
            put(c.text("Where to?", 18, l.ink2, Kit.medium, 1), weight = 1f)
            put(c.round("mic", "Search by voice", 22, 0, l.ink2) { s.hands.listenToSpeech { q -> s.go(SearchPage(s, q) { s.openPlace(it) }) } }, 50, 50, r = 2)
            tap("Search for a place") { s.go(SearchPage(s) { s.openPlace(it) }) }
        }, MATCH, l = 16, r = 16)
        put(c.chips {
            s.prefs.role("park")?.let { p -> put(c.chip("Parked car", "parking_on") { s.openPlace(p) }, r = 8) }
            put(quick("home", "home", "house", "home_on"), r = 8)
            put(quick("work", "work", "work", "work_on"), r = 8)
            for (p in s.prefs.saved.filter { it.role == "star" }.takeLast(8).reversed()) put(c.chip(p.name, "star_on") { s.openPlace(p) }, r = 8)
        }, MATCH, t = 12)
    }

    override fun body() = c.col {
        put(tabs(0) { if (it == 1) s.go(ThingsPage(s, s.me ?: s.map.center)) else if (it == 2) s.go(ContributePage(s)) }, MATCH, l = 16, r = 16, t = 4, b = 8)
        val shownNow = if (more) Services.categories else Services.categories.take(11)
        for (r in (shownNow.map<Services.Category, Services.Category?> { it } + null).chunked(4)) put(c.row {
            for (k in r) if (k == null) put(c.col {
                gravity = Gravity.CENTER_HORIZONTAL
                pad(2, 8)
                put(c.icon(if (more) "back" else "more", 25).apply { background = shape(l.fill, 18); if (more) rotation = 90f }, 60, 52)
                put(c.text(if (more) "Less" else "More", 14, l.ink, Kit.medium, 1), t = 7)
                background = touch(null, 16)
                tap(if (more) "Fewer kinds" else "More kinds") { more = !more; s.refresh(this@HomePage) }
            }, 0, WRAP, 1f) else put(c.col {
                gravity = Gravity.CENTER_HORIZONTAL
                pad(2, 8)
                put(c.icon(k.icon, 25).apply { background = shape(l.fill, 18) }, 60, 52)
                put(c.text(k.label, 14, l.ink, Kit.medium, 1), t = 7)
                background = touch(null, 16)
                tap(k.label + " nearby") { s.go(nearby(k)) }
            }, 0, WRAP, 1f)
            repeat(4 - r.size) { put(View(c), 0, 1, 1f) }
        }, MATCH, l = 8, r = 8, t = 2)
        val bad = s.alertsAt(s.me ?: s.map.center)
        if (bad.isNotEmpty()) warnings(s, bad, " here")
        val on = s.hands.waking()
        if (on.isNotEmpty()) put(c.item("bell", "Alarm for $on", "Rings before the station", c.link("Cancel") { s.hands.unwake(); s.refresh(this@HomePage) }), MATCH, t = 8)
        s.hands.track?.let { t -> put(c.item("record", if (t.paused) "Your trek is paused" else "Recording your trek", "${Fmt.distance(t.meters)} so far. Tap to open", tint = l.red) { s.go(RecordPage(s)) }, MATCH, t = 8) }
        Latest.read(s.prefs.text("latest")).let { v -> if (v.newer(app.naksha.BuildInfo.VERSION)) put(c.item("down", "Version ${v.version} is out", "Tap to get it") { s.web(v.page) }, MATCH, t = 8) }
        val recent = s.prefs.recent.take(6)
        if (recent.isNotEmpty()) {
            put(c.heading("Recent", c.link("Clear") { s.prefs.forget(); s.refresh(this@HomePage) }), MATCH, t = 14)
            for (p in recent) put(c.item("recent", p.name, p.whereabouts, c.text(s.distance(p.at), 14.5, l.ink2), subs = 1) { s.openPlace(p) }, MATCH)
        }
        put(c.gapLine(16), t = 10, b = 6)
        put(c.item("climb", "Treks", "Trails, forts and peaks. Record your own") { s.go(TreksPage(s)) }, MATCH)
        put(c.item("train", "Trains and metro", "Metro maps, local and long-distance trains") { s.go(RailPage(s)) }, MATCH)
        put(c.item("calendar", "Plan a day", "Several places in the best order") { s.go(DayPage(s)) }, MATCH)
        put(c.item("star", "Saved places", s.prefs.saved.count { it.role == "star" }.let { if (it == 0) "Tap the star on any place to keep it here" else if (it == 1) "1 place" else "$it places" }) { s.go(SavedPage(s)) }, MATCH)
        put(c.item("recent", "Timeline", if (s.prefs.flag("diary")) "Where you were, only on this phone" else "Off. Where you were, only on this phone") { s.go(TimelinePage(s)) }, MATCH)
        put(c.item("down", "Offline maps", "Map, search and directions without a connection") { s.go(AreasPage(s)) }, MATCH)
        put(c.item("gear", "Settings") { s.go(SettingsPage(s)) }, MATCH)
    }

    override fun shown() { s.map.pins(s.prefs.saved, null); s.map.routes(emptyList(), 0, null, null); s.refresh(this) }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place != null) super.tapped(at, place, route) else s.sheet.rise(0) }
}

/** Search as you type. It falls back to the saved areas when there is no connection. */
class SearchPage(s: Shell, private var query: String = "", private val hint: String = "Search here", private val origin: Boolean = false, private val chosen: (Place) -> Unit) : Page(s) {
    private var job: Bg.Job? = null
    private var results: List<Place> = emptyList()
    private var note = ""
    private var asked = ""
    private lateinit var field: EditText
    private lateinit var list: LinearLayout
    private lateinit var busy: View
    private lateinit var clear: ImageView
    private val go = Runnable { ask() }

    override fun whole(): View {
        list = c.col()
        busy = Busy(c).apply { visibility = View.INVISIBLE }
        field = EditText(c).apply {
            background = null
            setText(query)
            setSelection(text.length)
            hint = this@SearchPage.hint
            textSize = 19f
            typeface = Kit.medium
            setTextColor(l.ink)
            setHintTextColor(l.ink3)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            if (android.os.Build.VERSION.SDK_INT >= 29) textCursorDrawable = shape(l.red).apply { setSize(dp(2), dp(22)) }
            setPadding(0, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable) { typed(e.toString()) }
                override fun beforeTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
            })
            setOnEditorActionListener { _, _, _ -> removeCallbacks(go); ask(); s.hands.keyboard(this, false); true }
        }
        clear = c.round(if (query.isEmpty()) "mic" else "close", "Clear", 22, 0, l.ink2) {
            if (field.text.isEmpty()) s.hands.listenToSpeech { field.setText(it); field.setSelection(field.text.length) } else field.setText("")
        }
        fill()
        return c.col {
            put(c.row {
                setPadding(dp(6), s.over + dp(6), dp(6), dp(6))
                put(c.round("back", "Back", 24, 0) { s.back() }, 48, 48)
                put(field, 0, 50, 1f, l = 6)
                put(clear, 48, 48)
            }, MATCH)
            put(busy, MATCH, 2)
            put(android.widget.ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(0, dp(6), 0, s.under + dp(24)); addView(list)
                setOnScrollChangeListener { _, _, y, _, _ -> if (y > dp(40)) s.hands.keyboard(field, false) } }, MATCH, 0, 1f)
        }
    }

    override fun shown() { field.requestFocus(); s.hands.keyboard(field, true); if (query.isNotBlank()) ask() }
    override fun gone() { job?.cancel(); field.removeCallbacks(go); s.hands.keyboard(field, false) }

    private fun typed(t: String) {
        query = t
        clear.setImageDrawable(IconDrawable(if (t.isEmpty()) "mic" else "close", l.ink2, dp(22)))
        clear.contentDescription = if (t.isEmpty()) "Search by voice" else "Clear"
        field.removeCallbacks(go)
        if (t.isBlank()) { job?.cancel(); results = emptyList(); note = ""; asked = ""; busy.visibility = View.INVISIBLE; fill() }
        else { fill(); field.postDelayed(go, 300) }
    }

    private fun ask() {
        val q = query.trim()
        if (q.length < 2 || q == asked) return
        Links.read(q, s.me ?: s.map.center)?.at?.let { p -> results = listOf(Place(if (q.contains('+')) q else "Coordinates", p, "pin", "%.5f, %.5f".format(p.lat, p.lon))); asked = q; fill(); return }
        asked = q
        job?.cancel()
        busy.visibility = View.VISIBLE
        val near = s.map.center
        val zoom = s.map.zoom
        job = Bg.run({ runCatching { Services.search(q, near, zoom) to "" }.getOrElse { e -> s.tiles.search(q, near) to s.problem(e) } }) { r ->
            busy.visibility = View.INVISIBLE
            val (found, trouble) = r.getOrElse { emptyList<Place>() to s.problem(it) }
            results = found
            note = if (trouble.isEmpty()) "" else if (found.isEmpty()) "$trouble, and no match in your saved areas" else "$trouble. These are from your saved areas"
            if (trouble.isNotEmpty()) asked = ""
            fill()
            // Small shops are often missing there, so the open list is asked as well.
            if (trouble.isEmpty()) job = Bg.run({ Around.named(q, near) }) { x -> val old = results; val (close, far) = old.partition { Geo.meters(near, it.at) < 3000 }; results = Around.join(close, x.getOrDefault(emptyList()), far); if (results.size > old.size) fill(); more(q, near) } else more(q, near)
        }
    }

    private var villages: List<Place> = emptyList()
    private var hinted = ""
    /** Villages that OpenStreetMap does not know. */
    private fun more(q: String, near: LL) {
        villages = emptyList()
        if (!s.hands.villages.here) { hinted = if (results.none { it.name.startsWith(q.substringBefore(',').trim(), true) }) q else ""; if (hinted.isNotEmpty()) fill(); return }
        job = Bg.run({ s.hands.villages.find(q, s.me ?: near) }) { r -> villages = (r.getOrNull() ?: emptyList()).filter { v -> results.none { Geo.meters(it.at, v.at) < 4000 && Villages.key(it.name) == Villages.key(v.name) } }; if (villages.isNotEmpty()) fill() }
    }

    private fun fill() {
        list.removeAllViews()
        val q = query.trim()
        if (q.isEmpty()) {
            if (origin || hint.startsWith("Where is")) {
                s.me?.let { p -> list.put(c.item("locate", "Your location", null, tint = l.red) { chosen(Place("Your location", p, "me")) }, MATCH) }
                list.put(c.item("pin", "Choose on the map") { s.swap(PointPage(s, chosen)) }, MATCH)
            }
            for ((r, i) in listOf("home" to "home_on", "work" to "work_on")) s.prefs.role(r)?.let { p -> list.put(c.item(i, r.replaceFirstChar { it.uppercase() }, p.name) { pick(p) }, MATCH) }
            for (p in (s.prefs.saved.filter { it.role == "star" }.map { "star_on" to it } + s.prefs.recent.map { "recent" to it }).distinctBy { it.second.key }.take(20)) list.put(line(p.first, p.second), MATCH)
            if (list.childCount == 0) list.put(c.text("Search for a shop, a street, a landmark, coordinates or a Plus Code.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14)
            return
        }
        if (note.isNotEmpty()) list.put(c.row { put(c.icon("offline", 20, l.amber), 20, 20, r = 12); put(c.text(note, 15, l.ink2), weight = 1f) }, MATCH, l = 26, r = 20, t = 8, b = 10)
        if (q.length >= 3 && !origin) for (k in Services.categories.filter { k -> k.label.lowercase().startsWith(q.lowercase()) || k.id.startsWith(q.lowercase()) })
            list.put(c.item(k.icon, k.label, "Show all nearby") { s.swap(nearby(k)) }, MATCH)
        // Stations are on the phone, so they are found without a connection too.
        if (q.length >= 3) s.trainsAt(s.map.center)?.let { t -> t.stations.filter { x -> x.name.startsWith(q, true) || x.name.split(' ').any { it.startsWith(q, true) } }.distinctBy { it.name }.take(2).forEach { x -> list.put(line(if (x.metro) "metro" else "train", Place(x.name + if (x.metro) " metro station" else " station", x.at, "station")), MATCH) } }
        // Your own places first: they are what people usually mean.
        if (!origin && (q.length in 4..5 && q.all(Char::isDigit) || q.length >= 5 && q.split(' ').any { it.lowercase() in setOf("express", "exp", "rajdhani", "shatabdi", "vande", "duronto", "tejas", "mail") })) s.withIndia { }
        if (!origin) s.india?.find(q)?.takeIf { q.all(Char::isDigit) || q.length >= 5 }?.take(3)?.forEach { t -> list.put(c.item("train", "${t.number}  ${t.name}", "Train") { s.go(TrainPage(s, t)) }, MATCH) }
        val own = (s.prefs.saved + s.prefs.recent).filter { p -> p.name.split(' ', ',').any { it.startsWith(q, true) } || p.name.startsWith(q, true) }.distinctBy { it.key }.take(3)
        for (p in own) list.put(line(if (p.role == "star") "star_on" else "recent", p), MATCH)
        for (p in results) if (own.none { it.key == p.key || (it.name.equals(p.name, true) && Geo.meters(it.at, p.at) < 200) }) list.put(line(Kit.iconFor(p.kind), p), MATCH)
        if (villages.isNotEmpty() && asked == q) {
            list.put(c.heading("Villages, from GeoNames"), MATCH, t = 12, b = 4)
            for (p in villages) list.put(line("city", p), MATCH)
        }
        if (hinted == q && !s.hands.villages.here) list.put(c.item("city", "Is it a village?", "Many are missing here. Get the list of India, 15 MB, once") { s.go(VillagePage(s)) }, MATCH, t = 8)
        if (results.isEmpty() && villages.isEmpty() && own.isEmpty() && asked == q && busy.visibility != View.VISIBLE && note.isEmpty()) list.put(c.text("Nothing found for “$q”. Try fewer words, or add the town.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14)
    }

    private fun line(icon: String, p: Place) = c.item(icon, p.name, p.whereabouts, c.text(s.distance(p.at), 14.5, l.ink2), subs = 1) { pick(p) }
    private fun pick(p: Place) { s.prefs.visited(p); chosen(p) }
}

/** Move the map under a fixed pin to choose a point. */
class PointPage(s: Shell, private val chosen: (Place) -> Unit) : Page(s) {
    private var job: Bg.Job? = null
    private var name = ""
    private var pin: View? = null
    private lateinit var label: android.widget.TextView

    override fun head() = c.col {
        label = c.text(name.ifEmpty { "Move the map" }, 20, l.ink, Kit.strong, 1)
        put(label, MATCH, l = 20, r = 20, t = 2)
        put(c.button("Use this point", "check") { val p = s.map.center; chosen(Place(name.ifEmpty { "Dropped pin" }, p, "pin")) }, MATCH, l = 16, r = 16, t = 16)
    }

    override fun shown() {
        val v = c.icon("pin_on", 46, l.ink)
        pin = v
        s.addView(v, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER).apply { bottomMargin = dp(46) + s.sheet.resting - s.over - dp(8) })
        moved()
    }
    override fun gone() { pin?.let { s.removeView(it) }; pin = null; job?.cancel() }
    override fun moved() {
        job?.cancel()
        val p = s.map.center
        job = Bg.run({ Thread.sleep(500); Services.reverse(p) }) { r -> name = r.getOrNull()?.let { listOf(it.name, it.address.substringBefore(',')).filter { x -> x.isNotEmpty() }.distinct().joinToString(", ") } ?: ""; label.text = name.ifEmpty { "Point on the map" } }
    }
    override fun tapped(at: LL, place: Place?, route: Int) = s.map.go(at)
    override fun held(at: LL) = s.map.go(at)
}

/** Everything about one place. The way there is worked out before you ask. */
class PlacePage(s: Shell, private var p: Place, private val move: Boolean = false) : Page(s) {
    private var eta = ""
    private var route: List<Route>? = null
    private var wiki: Services.Wiki? = null
    private var picture: android.graphics.Bitmap? = null
    private var allDays = false
    private var photo: Services.Photo? = null
    private var board: Trains.Station? = null
    private var net: Trains? = null
    private var long: India.Station? = null
    private var allLong = false
    private var boards: List<Buses.Board> = emptyList()
    private var allBuses = false
    private var sea: app.naksha.net.Water.Sea? = null
    private var wantBuses = p.kind in setOf("bus_stop", "bus_station", "bus")
    private var airport: Airports.Airport? = null
    private var flights: List<Flights.Flight>? = null
    private var liveBoard: List<app.naksha.net.Rail.Call>? = null
    private var way = 0
    private val jobs = ArrayList<Bg.Job>()
    private var asked = false

    override fun head() = c.col {
        put(c.row {
            gravity = Gravity.TOP
            put(c.col {
                put(c.text(p.name, 25, l.ink, Kit.strong, 3))
                val bits = listOf(Kinds.name(p.kind), p.tags["cuisine"]?.split(';')?.take(2)?.joinToString(", ") { it.replace('_', ' ').trim() }?.replaceFirstChar { it.uppercase() } ?: "", s.distance(p.at)).filter { it.isNotEmpty() }.distinct()
                put(c.text(bits.joinToString("  ·  "), 16, l.ink2, lines = 2), t = 5)
                status()?.let { (t, color) -> put(c.text(t, 16, color, Kit.medium, 1), t = 5) }
            }, weight = 1f, t = 2)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40, l = 10)
        }, MATCH, l = 20, r = 16)
        put(c.row {
            put(c.button(if (eta.isEmpty()) "Directions" else eta, icon(directionsMode())) { directions() }.apply { if (eta.isNotEmpty()) contentDescription = "Directions, $eta" }, 0, 52, 1f)
            val saved = s.prefs.isSaved(p)
            put(c.round(if (saved) "star_on" else "star", if (saved) "Change the list" else "Save") { s.saveCard(p) { s.refresh(this@PlacePage) } }, 52, 52, l = 8)
            put(c.round("share", "Share") { s.share(p) }, 52, 52, l = 8)
            phone()?.let { n -> put(c.round("phone", "Call") { s.hands.open(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$n"))) }, 52, 52, l = 8) }
        }, MATCH, l = 16, r = 16, t = 16)
    }

    private fun phone() = (p.tags["phone"] ?: p.tags["contact:phone"] ?: p.tags["contact:mobile"])?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
    private fun hours() = p.tags["opening_hours"]?.let { Hours.parse(it) }

    private fun status(): Pair<String, Int>? {
        val h = hours() ?: return null
        val near = s.me ?: return null
        if (Geo.meters(near, p.at) > 800_000) return null                     // probably another time zone
        val (open, t) = h.line()
        return t to if (!open) l.red else if (t.startsWith("Closes soon")) l.amber else l.green
    }

    override fun body() = c.col {
        put(c.gapLine(), t = 2, b = 6)
        s.prefs.mine(p)?.note?.takeIf { it.isNotEmpty() }?.let { n -> put(c.item("note", n, null) { s.saveCard(p) { s.refresh(this@PlacePage) } }, MATCH) }
        warnings(s, s.alertsAt(p.at).filter { it.level != app.naksha.net.Warnings.Level.LOW }, " there")
        sea?.let { seaCard(it) }
        board?.let { trainBoard(it) }
        for (b in boards) busBoard(this, b, allBuses) { allBuses = true; s.refresh(this@PlacePage) }
        airport?.let { a -> flights?.let { flightBoard(this, it, a) } ?: put(c.text("Looking for planes…", 16, l.ink2), l = 16, t = 12, b = 8) }
        s.india?.let { n -> long?.let { longBoard(this, n, it, allLong) { allLong = true; s.refresh(this@PlacePage) } } }
        if (p.kind in setOf("peak", "fort", "castle", "cave_entrance", "waterfall", "viewpoint", "ruins") || p.tags["historic"] == "fort") put(c.item("climb", "Treks to here", "Ways up on foot from the villages around") { s.go(TopPage(s, p)) }, MATCH)
        if (!wantBuses && (board != null || long != null) && Buses.served(p.at)) put(c.item("bus", "Buses from here", "Next departures, live") { wantBuses = true; travel(); every(30_000) { travel() } }, MATCH)
        picture?.let { b -> put(ImageView(c).apply {
            setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = shape(l.line, 18); contentDescription = "Picture of ${p.name}"
            photo?.let { f -> setOnClickListener { s.web(f.page) } }
        }, MATCH, 190, l = 16, r = 16, t = 8); put(c.text(if (photo != null) "Photo from Wikimedia Commons" else "Photo from Wikipedia", 13, l.ink3), l = 18, t = 6, b = 6) }
        put(c.item("camera", "Street photos", if (s.prefs.key("mapillary").isEmpty()) "From Mapillary. Needs a free token" else "The nearest one, from Mapillary") { s.look(p.at) }, MATCH)
        if (p.address.isNotEmpty()) put(c.item("pin", p.address, null) { s.copy(p.address, "Address") }, MATCH)
        val raw = p.tags["opening_hours"]
        val h = hours()
        if (h != null) {
            val today = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
            put(c.item("clock", if (h.always) "Open 24 hours" else h.day(today), if (h.always) null else "Today", if (h.always) null else c.icon("expand", 18, l.ink2).apply { rotation = if (allDays) 180f else 0f }) { if (!h.always) { allDays = !allDays; s.refresh(this@PlacePage) } }, MATCH)
            if (allDays && !h.always) for (i in 0..6) { val d = (today + i) % 7; put(c.row { put(c.text(Hours.names[d], 16, if (i == 0) l.ink else l.ink2, if (i == 0) Kit.medium else Kit.body), 120); put(c.text(h.day(d), 16, if (i == 0) l.ink else l.ink2, if (i == 0) Kit.medium else Kit.body), weight = 1f) }, MATCH, l = 70, r = 16, t = 5, b = 5) }
        } else if (raw != null) put(c.item("clock", raw, "Opening hours"), MATCH)
        phone()?.let { n -> put(c.item("phone", n, null) { s.hands.open(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$n"))) }, MATCH) }
        (p.tags["website"] ?: p.tags["contact:website"] ?: p.tags["url"])?.let { u -> put(c.item("web", u.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/').take(60), null) { s.web(u) }, MATCH) }
        val facts = listOfNotNull(
            when (p.tags["wheelchair"]) { "yes" -> "Step-free access"; "limited" -> "Partly step-free"; "no" -> "No step-free access"; else -> null },
            if (p.tags["diet:vegetarian"] == "only") "Vegetarian" else if (p.tags["diet:vegetarian"] == "yes") "Vegetarian options" else null,
            if (p.tags["outdoor_seating"] == "yes") "Outdoor seating" else null, if (p.tags["takeaway"] == "yes") "Takeaway" else null, if (p.tags["delivery"] == "yes") "Delivery" else null,
            if (p.tags["internet_access"] in setOf("wlan", "yes")) "Wi-Fi" else null, if (p.tags["air_conditioning"] == "yes") "Air conditioned" else null,
            if (p.tags["payment:upi"] == "yes") "UPI" else null, if (p.tags["payment:cards"] == "yes" || p.tags["payment:credit_cards"] == "yes") "Cards" else null,
            if (p.tags["fee"] == "no") "Free" else if (p.tags["fee"] == "yes") "Paid entry" else null, p.tags["capacity"]?.let { "$it spaces" }.takeIf { p.kind == "parking" }, p.tags["ele"]?.toDoubleOrNull()?.let { "${it.toInt()} m high" })
        if (facts.isNotEmpty()) put(c.item("check", facts.joinToString("  ·  "), null), MATCH)
        wiki?.let { w ->
            put(c.col {
                background = touch(shape(l.fill, 18), 18)
                pad(16)
                put(c.text(w.text, 16, l.ink, lines = 7))
                put(c.text("Wikipedia, CC BY-SA", 13.5, l.ink2), t = 10)
                if (w.url.isNotEmpty()) tap("Read more on Wikipedia") { s.web(w.url) }
            }, MATCH, l = 16, r = 16, t = 10, b = 10)
        }
        if (p.kind in setOf("city", "town", "suburb", "neighbourhood", "village", "administrative", "island", "quarter", "borough", "district", "state_district", "municipality")) put(c.item("star", "Things to do", "Sights, food and more around here") { s.go(ThingsPage(s, p.at, p.name)) }, MATCH)
        val parked = s.prefs.role("park")?.key == p.key
        if (p.kind == "pin" || parked) put(c.item("parking", if (parked) "Remove parking spot" else "I parked here") { if (parked) { s.prefs.unsave(p, "park"); s.home() } else { s.prefs.save(p.copy(name = "Parked car"), "park"); s.say("Parking spot saved"); s.home() } }, MATCH)
        for ((r, i) in listOf("home" to "house", "work" to "work")) if (s.prefs.role(r) == null) put(c.item(i, "Set as $r") { s.prefs.save(p, r); s.say("Saved as $r"); s.refresh(this@PlacePage) }, MATCH)
        put(c.item("ruler", "Measure a distance from here", null) { s.go(MeasurePage(s, p.at)) }, MATCH)
        val at = "%.6f, %.6f".format(java.util.Locale.US, p.at.lat, p.at.lon)
        put(c.item("hidden", at, "Plus Code " + Links.plusCode(p.at)) { s.copy(at, "Coordinates") }, MATCH)
        if (Villages.from(p)) put(c.text("From GeoNames, an open list. The spot can be a kilometre or more off. It is not on OpenStreetMap yet.", 14, l.ink3), MATCH, l = 20, r = 20, t = 10, b = 2)
        if (Around.foreign(p)) put(c.text("From Overture Maps, an open list that nobody has checked. It is not on OpenStreetMap yet.", 14, l.ink3), MATCH, l = 20, r = 20, t = 10, b = 2)
        put(c.item("edit", if (Villages.from(p)) "Do you know it? Put it on OpenStreetMap" else if (Around.foreign(p)) "Been here? Put it on OpenStreetMap" else if (p.osm.isEmpty()) "Add a missing place here" else "Correct this place", if (Around.foreign(p)) "Only what you have seen yourself" else "For everybody who uses OpenStreetMap") { s.go(FixPage(s, p, if (Villages.from(p)) "Village" else "")) }, MATCH)
        put(c.item("web", "Look in Google Maps", "Photos, reviews and hours") { s.google(p.name.takeIf { p.kind != "pin" } ?: "", p.at) }, MATCH)
    }

    private fun icon(m: Mode) = modeIcon(m)

    /** The next local trains, one tab for each direction. */
    private fun LinearLayout.trainBoard(b: Trains.Station) {
        val t = net ?: return
        val now = java.util.Calendar.getInstance()
        val ways = t.ways(t.departures(b, Trains.weekday(now), Trains.minute(now))).toList().take(6)
        put(c.chips { for (x in t.linesAt(b)) put(tag(x, true), r = 8) }, MATCH, t = 10)
        put(c.heading(if (b.metro) "Next metro trains" else "Next local trains"), MATCH, t = 14, b = 10)
        if (ways.isEmpty()) { put(c.text("No trains in the next three hours.", 16, l.ink2), l = 16, b = 8); return }
        way = way.coerceIn(0, ways.size - 1)
        put(c.chips { ways.forEachIndexed { i, w -> put(c.chip(w.first, null, i == way) { way = i; s.refresh(this@PlacePage) }, r = 8) } }, MATCH, b = 4)
        for (d in ways[way].second.take(7)) put(trainRow(d.minute, Trains.minute(now) + d.minute, d.to.name, d.train, b.metro).apply { background = touch(null); tap(null) { s.go(TrackPage(s, Run.of(t, d.train, Trains.minute(now) + d.minute - d.train.leave(d.index), now), false, t.line(d.train), d.index)) } }, MATCH)
        put(c.text((if (ways[way].second.firstOrNull()?.train?.about == true) "The operator gives only how often trains run, so times are approximate." else "Public timetable. Delays are not known."), 13.5, l.ink3), MATCH, l = 16, r = 16, t = 6, b = 10)
    }
    private fun directionsMode() = if (s.mode.road) s.mode else Mode.CAR
    private fun directions() { s.prefs.visited(p); s.go(RoutePage(s, p, known = route)) }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        s.map.pins(listOf(p), p)
        if (wantBuses || p.kind == "aerodrome" || p.kind == "airport") { travel(); every(if (wantBuses) 30_000 else 60_000) { travel() } }
        if (asked) return
        if (p.kind in setOf("station", "halt", "railway", "stop", "train_station", "subway", "yes", "")) { s.withTrains(p.at) { t -> t.station(p.name, p.at)?.let { board = it; net = t; s.refresh(this) } }; if (!p.name.contains("metro", true)) s.withIndia { n -> n.station(p.name, p.at)?.let { long = it; s.refresh(this) } } }
        asked = true
        s.freshAlerts { s.refresh(this) }
        if (p.kind in setOf("beach", "beach_resort", "ferry_terminal", "harbour", "harbor", "marina", "pier", "lighthouse", "island", "breakwater", "dive_centre") || p.name.contains("beach", true) || p.name.contains("jetty", true)) jobs += Bg.run({ app.naksha.net.Water.sea(p.at) }) { r -> r.getOrNull()?.let { sea = it; s.refresh(this) } }
        if (move || p.at !in s.map.box) p.box?.takeIf { Geo.meters(LL(it.south, it.west), LL(it.north, it.east)) > 900 }?.let { s.map.fit(listOf(LL(it.south, it.west), LL(it.north, it.east))) } ?: s.map.go(p.at, maxOf(s.map.zoom, 16.0))
        if (move) s.prefs.visited(p)
        val had = p
        jobs += Bg.run({
            if (had.osm.isNotEmpty() && had.tags.size < 3) Services.details(had)
            else if ((Around.foreign(had) || Villages.from(had)) && had.address.isNotEmpty()) had
            else if (had.osm.isEmpty()) Services.reverse(had.at)?.let { r -> had.copy(address = listOf(r.name, r.address).filter { it.isNotEmpty() }.distinct().joinToString(", ")) } ?: had
            else had
        }) { r -> r.onSuccess { p = it; s.refresh(this); more() } }
        val me = s.me ?: return
        val d = Geo.meters(me, p.at)
        if (d < 40 || d > (if (directionsMode() == Mode.WALK) 60_000 else 600_000)) return
        val m = directionsMode()
        jobs += Bg.run({ app.naksha.net.Ways.routes(listOf(Place("Your location", me, "me"), had), m, s.options) }) { r -> r.onSuccess { if (it.isNotEmpty()) { route = it; eta = Fmt.duration(it[0].seconds); s.refresh(this) } } }
    }

    /** Buses of a stop, or the planes of an airport. Asked again while the page is open. */
    private fun travel() {
        val at = p.at
        if (wantBuses) {
            if (!Buses.served(at)) return
            val stand = p.kind == "bus_station" || p.name.contains("depot", true) || p.name.contains("stand", true)
            jobs += Bg.run({ listOfNotNull(runCatching { Buses.board(at) }.getOrNull(), if (stand) Buses.state(at)?.let { x -> runCatching { Buses.board(at, x, 180) }.getOrNull() } else null) }) { r -> r.onSuccess { v -> boards = v.filter { it.calls.isNotEmpty() || it.lines.isNotEmpty() }.distinctBy { it.system }; if (boards.isEmpty() && v.isNotEmpty()) boards = v.take(1); s.refresh(this) } }
        } else s.withAirports { x ->
            val a = x.at(at) ?: return@withAirports
            airport = a
            jobs += Bg.run({ Flights.around(a) }) { r -> r.onSuccess { v -> flights = v; if (s.page === this) { s.refresh(this); s.map.pins(listOf(p) + v.map { Place(it.p.number, it.p.at, "live", role = "plane") }, p) } }; r.onFailure { if (flights == null) flights = emptyList(); s.refresh(this) } }
        }
    }

    private fun load(url: String, f: Services.Photo?) {
        jobs += Bg.run({ shrink(app.naksha.net.Http.bytes(url)) }) { x -> x.getOrNull()?.let { picture = it; photo = f; s.refresh(this) } }
    }

    /** Decodes a picture no larger than the screen needs. */
    private fun shrink(b: ByteArray): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
        o.inSampleSize = maxOf(1, o.outWidth / 900)
        o.inJustDecodeBounds = false
        o.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        return android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
    }

    private fun more() {
        val t = p.tags
        if (t["wikidata"] != null || t["wikimedia_commons"] != null) jobs += Bg.run({ Services.photo(t) }) { r -> r.getOrNull()?.let { load(it.url, it) } }
        if (t["wikipedia"] == null) return
        jobs += Bg.run({ Services.wiki(t) }) { r ->
            val w = r.getOrNull() ?: return@run
            wiki = w
            s.refresh(this)
            if (t["wikidata"] == null && w.image.startsWith("https://")) load(w.image, null)
        }
    }

    override fun gone() { for (j in jobs) j.cancel(); jobs.clear() }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place?.kind == "live") return; if (place != null) super.tapped(at, place, route) else s.home() }
}

/** Things that run have a page of their own, which knows when the next one leaves. */
fun Page.nearby(k: Services.Category): Page = when (k.id) { "station" -> HubPage(s, "train"); "bus" -> HubPage(s, "bus"); "airport" -> HubPage(s, "air"); "trek" -> TreksPage(s); else -> NearbyPage(s, k) }

/** One kind of place around here, on the map and in a list. Whatever answers first is shown first. */
@SuppressLint("SetTextI18n")
class NearbyPage(s: Shell, private val k: Services.Category) : Page(s) {
    override val start = 1
    private var all: List<Place> = emptyList()
    private var openOnly = false
    private var asked: Box? = null
    private var again: View? = null
    private var done = false
    private val jobs = ArrayList<Bg.Job>()
    private var turn = 0

    // The three sources: map tiles, Overture, and OpenStreetMap's own server, which alone knows opening hours.
    private var tiles: List<Place> = emptyList()
    private var more: List<Place> = emptyList()
    private var full: List<Place> = emptyList()
    private var waiting = 0
    private var trouble: Throwable? = null
    private var noHours = false
    private var wider = false

    private fun from() = s.me?.takeIf { asked?.contains(it) == true } ?: s.map.center
    private fun list() = all.filter { !openOnly || it.tags["opening_hours"]?.let { h -> Hours.parse(h)?.now()?.open } == true }

    override fun head() = c.col {
        put(c.row {
            put(c.text(k.label, 25, l.ink, Kit.strong, 1), weight = 1f)
            if (all.isNotEmpty() && all.any { it.tags.containsKey("opening_hours") }) put(c.chip("Open now", null, openOnly) { openOnly = !openOnly; pins(); s.refresh(this@NearbyPage) }, r = 8)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40)
        }, MATCH, l = 20, r = 16)
    }

    private fun empty() = when {
        openOnly && all.isNotEmpty() -> "None of the ${all.size} places here is known to be open now. Many places have no hours on the map."
        waiting > 0 -> if (wider) "None close by. Looking further out…" else "Looking around…"
        trouble != null -> s.problem(trouble!!)
        else -> "Nothing of this kind is on the map within about 50 km."
    }

    override fun body() = c.col {
        val v = list()
        if (v.isEmpty()) {
            put(c.text(empty(), 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14)
            if (waiting == 0 && trouble != null) put(c.button("Try again", null, false) { look() }, MATCH, l = 16, r = 16, b = 8)
        }
        val o = from()
        for (p in v.take(60)) {
            val h = p.tags["opening_hours"]?.let { Hours.parse(it) }?.line()
            val sub = listOf(p.tags["cuisine"]?.split(';')?.take(2)?.joinToString(", ") { it.replace('_', ' ').trim() }?.replaceFirstChar { it.uppercase() } ?: "", h?.second ?: "", p.address).filter { it.isNotEmpty() }.take(2).joinToString("  ·  ")
            put(c.item(k.icon, p.name, sub, c.text(Fmt.distance(Geo.meters(o, p.at)), 14.5, l.ink2)) { s.go(PlacePage(s, p, true)) }, MATCH)
        }
        if (v.isNotEmpty() || waiting == 0) {
            if (v.any(Around::foreign)) put(c.text("Some of these are from Overture Maps. Nobody has checked them, so a place may have moved or closed.", 13.5, l.ink3), MATCH, l = 20, r = 20, t = 10)
            if (noHours && v.isNotEmpty() && !openOnly) put(c.text("The server with the opening hours is busy just now.", 13.5, l.ink3), MATCH, l = 20, r = 20, t = 6)
            put(c.item("web", "Search in Google Maps", "Opens ${k.label.lowercase().let { if (k.id == "atm") "ATM" else it }} near here in their app") { s.google(k.label, from()) }, MATCH, t = 6)
        }
    }

    private fun pins() = s.map.pins(list().take(60), null)

    private fun area(mid: LL, h: Double, w: Double) = Box(mid.lat - h, mid.lon - w, mid.lat + h, mid.lon + w)

    private fun look() {
        val b = s.map.box
        val mid = s.map.center
        // At least about 1 km each way, at most about 10.
        val h = ((b.north - b.south) / 2).coerceIn(.009, .09)
        val w = ((b.east - b.west) / 2).coerceIn(.009, .09)
        val area = area(mid, h, w)
        asked = area
        again?.visibility = View.GONE
        jobs.forEach { it.cancel() }
        jobs.clear()
        tiles = emptyList(); more = emptyList(); full = emptyList()
        trouble = null; noHours = false; wider = false
        val now = ++turn
        waiting = 3
        if (all.isEmpty()) s.refresh(this)
        ask(now, { Around.mapped(k.id, area) }) { tiles = it }
        ask(now, { Around.more(k.id, area) }) { more = it }
        ask(now, { Services.nearby(k, area) }, { noHours = true }) { full = it }
    }

    private fun ask(now: Int, work: () -> List<Place>, sad: () -> Unit = {}, set: (List<Place>) -> Unit) {
        jobs += Bg.run(work) { r ->
            if (now != turn) return@run
            waiting--
            r.onSuccess(set)
            r.onFailure { if (trouble == null || it is java.net.UnknownHostException) trouble = it; sad() }
            merge()
            if (waiting == 0 && all.isEmpty() && !wider) further(now)
        }
    }

    private fun merge() {
        val o = from()
        // The full entries know more than the same ones in the tiles.
        val known = full.mapTo(HashSet()) { it.osm }
        all = Around.join(full.distinctBy { it.key }, tiles.filter { it.osm.isEmpty() || it.osm !in known }, more).sortedBy { Geo.meters(o, it.at) }
        if (s.page === this) { pins(); s.refresh(this) }
    }

    /** There is none close by, so look further out before saying so. */
    private fun further(now: Int) {
        val mid = asked!!.center
        wider = true
        waiting = 1
        s.refresh(this)
        jobs += Bg.run({
            var v = emptyList<Place>()
            var bad: Throwable? = null
            for ((d, wait) in listOf(.12 to 12000L, .5 to 20000L)) if (v.isEmpty()) try { v = Services.nearby(k, area(mid, d, d), wait); bad = null } catch (e: java.io.IOException) { bad = e }
            if (v.isEmpty()) v = runCatching { Around.join(Around.mapped(k.id, area(mid, .035, .035), 12), Around.more(k.id, area(mid, .025, .025), 9)) }.getOrDefault(emptyList())
            if (v.isEmpty() && bad != null) throw bad
            v
        }) { r ->
            if (now != turn) return@run
            waiting = 0
            r.onSuccess { full = it; trouble = null }
            r.onFailure { trouble = it }
            merge()
            if (all.isNotEmpty() && s.page === this) { asked = null; s.map.fit(all.take(3).map { it.at } + from()) }
        }
    }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        val b = c.button("Search here", "search", false) { look() }.apply { background = touch(shape(l.surface, 26), 26); elevation = dp(4).toFloat(); visibility = View.GONE; minimumHeight = dp(44) }
        again = b
        s.addView(b, FrameLayout.LayoutParams(WRAP, dp(44), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = s.over + dp(14) })
        if (!done) { done = true; if (s.map.zoom < 13) s.map.go(s.me ?: s.map.center, 14.0, false); look() } else if (waiting > 0) look() else pins()
    }
    override fun gone() { again?.let { s.removeView(it) }; again = null; jobs.forEach { it.cancel() } }
    override fun moved() {
        val a = asked ?: return
        if (Geo.meters(a.center, s.map.center) > Geo.meters(a.center, LL(a.north, a.east)) * .45) again?.visibility = View.VISIBLE
    }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place != null) { val p = all.firstOrNull { it.key == place.key } ?: place; s.go(PlacePage(s, p)) } }
}

class SavedPage(s: Shell) : Page(s) {
    private var only = ""

    override fun whole(): View {
        val all = s.prefs.saved
        val lists = all.filter { it.role == "star" }.map { it.list.ifEmpty { "Favourites" } }.distinct()
        if (only !in lists) only = ""
        val v = all.filter { if (only.isEmpty()) true else it.role == "star" && it.list.ifEmpty { "Favourites" } == only }.sortedBy { listOf("home", "work", "park", "star").indexOf(it.role) }
        val list = c.col {
            if (v.isEmpty()) put(c.text("Nothing saved yet. Open any place and tap the star.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14)
            if (lists.size > 1) put(c.chips { put(c.chip("All", null, only.isEmpty()) { only = ""; s.refresh(this@SavedPage) }, r = 8); for (x in lists) put(c.chip(x, null, x == only) { only = x; s.refresh(this@SavedPage) }, r = 8) }, MATCH, t = 4, b = 8)
            for (p in v) {
                val (i, t) = when (p.role) { "home" -> "home_on" to "Home"; "work" -> "work_on" to "Work"; "park" -> "parking_on" to "Parked car"; else -> "star_on" to p.name }
                val sub = if (p.role == "star") p.note.ifEmpty { listOf(p.list.takeIf { only.isEmpty() && lists.size > 1 } ?: "", p.address).filter { it.isNotEmpty() }.joinToString("  ·  ") } else p.name.takeIf { it != t } ?: p.address
                put(c.item(i, t, sub, c.round("trash", "Remove $t", 20, 0, l.ink2) { s.prefs.unsave(p, p.role); s.refresh(this@SavedPage) }.apply { minimumWidth = dp(44); minimumHeight = dp(44) }) { s.back(); s.openPlace(p) }, MATCH)
            }
        }
        list.put(c.item("folder", "Bring your lists from Google Maps") { s.go(TakeoutPage(s)) }, MATCH, t = 10)
        return scrolling(bar("Saved places"), list)
    }
}

/** Tap along anything to learn how long it is. */
class MeasurePage(s: Shell, from: LL) : Page(s) {
    private val points = arrayListOf(from)
    override val quiet = true

    override fun head() = c.col {
        val m = points.zipWithNext { a, b -> Geo.meters(a, b) }.sum()
        put(c.row {
            put(c.text(if (points.size < 2) "Tap the map" else Fmt.distance(m), if (points.size < 2) 22 else 34, l.ink, if (points.size < 2) Kit.strong else Kit.number, 1), weight = 1f)
            if (points.size > 1) put(c.round("undo", "Take back the last point", 22) { points.removeAt(points.size - 1); s.map.sketch(points); s.refresh(this@MeasurePage) }, 48, 48, r = 8)
            put(c.round("close", "Close", 22) { s.back() }, 48, 48)
        }, MATCH, l = 20, r = 16)
        put(c.text(if (points.size < 2) "Each tap adds a point to the line." else "Straight lines between ${points.size} points.", 15.5, l.ink2), l = 20, t = 4)
    }

    override fun shown() { s.map.pins(emptyList(), null); s.map.sketch(points) }
    override fun gone() { s.map.sketch(emptyList()) }
    override fun tapped(at: LL, place: Place?, route: Int) { points += at; s.map.sketch(points); s.refresh(this) }
    override fun held(at: LL) = tapped(at, null, -1)
}

/** One train in a list: when, where to, what kind. */
fun Page.trainRow(inMinutes: Int, at: Int, to: String, t: Trains.Train, metro: Boolean): LinearLayout = c.row {
    minimumHeight = dp(58)
    pad(16, 8)
    put(c.col {
        put(c.text((if (t.about) "~" else "") + Hours.clock(at % 1440), 17, l.ink, Kit.strong, 1))
        put(c.text(if (inMinutes < 1) "now" else if (inMinutes < 60) "in $inMinutes min" else "in ${inMinutes / 60} hr ${inMinutes % 60}", 13.5, if (inMinutes < 3) l.red else l.ink2, Kit.medium, 1), t = 3)
    }, 86)
    put(c.text(to, 17, l.ink, Kit.medium, 1), weight = 1f)
    fun tag(x: String, strong: Boolean) = put(c.text(x, 13.5, if (strong) l.onButton else l.ink2, Kit.strong, 1).apply { background = shape(if (strong) l.button else l.fill, 8); pad(8, 5) }, l = 6)
    if (metro) return@row
    if (t.ac) tag("AC", false)
    tag(if (t.fast) "Fast" else "Slow", t.fast)
}
