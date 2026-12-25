package app.naksha.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.naksha.core.*
import app.naksha.nav.Loc
import app.naksha.nav.Trip
import app.naksha.net.Bg
import app.naksha.net.HttpError
import app.naksha.net.Services
import app.naksha.store.Prefs
import app.naksha.store.Tiles
import java.io.IOException
import java.util.Calendar

/** Things only an activity can do. */
interface Hands {
    fun askLocation(then: (Boolean) -> Unit)
    fun listenToSpeech(then: (String) -> Unit)
    fun open(i: Intent)
    fun awake(on: Boolean)
    fun redraw()                                    // build everything again, after a theme change
    fun startTrip(route: Route, o: Services.Options, practice: Boolean): Trip
    fun endTrip()
    fun keyboard(v: View, show: Boolean)
    fun muted(on: Boolean)
    fun mini(on: Boolean)                           // may this screen shrink to a small window?
    fun crash(): String?
    fun uncrash()
    val villages: app.naksha.net.Villages
    fun guess(r: Route, at: Calendar): Pace.Guess                       // from your own trips
    fun remind(leave: Long, to: String, detail: String)
    fun bells(): List<Pair<Long, String>>
    fun unbell(time: Long)
    fun wake(name: String, at: LL, due: Long)                            // an alarm before a station
    fun waking(): String
    fun unwake()
    fun signIn(client: String)
    fun signOut()
    val roads: RoadBox
    // Treks
    val dem: app.naksha.net.Dem
    val treks: app.naksha.store.Treks
    val track: Track?
    fun startTrek(t: Track)
    fun followTrek(t: Trail)
    fun pauseTrek(on: Boolean)
    fun endTrek()
    fun shareTrek(file: String)
    fun pickFile(then: (name: String, text: String) -> Unit)
    fun pickBytes(then: (name: String, data: ByteArray) -> Unit)
    fun saveFile(name: String, data: ByteArray, then: (Boolean) -> Unit)
    // The private timeline
    val days: Days
    fun diary(on: Boolean)
    fun always(): Boolean                                               // may positions be noted while the app is closed?
    fun askAlways(then: (Boolean) -> Unit)
}

/** The files for directions without a connection. */
interface RoadBox {
    fun have(): List<String>
    fun size(name: String): Long
    fun look(): List<app.naksha.net.Roads.State>
    fun fetch(name: String, anyNetwork: Boolean)
    fun stop(name: String)
    fun delete(name: String)
    fun ask(name: String): Long
}

/** One screen. It fills the panel at the bottom, or the whole display if [whole] is given. */
abstract class Page(val s: Shell) {
    internal var clock: Runnable? = null
    val c: Context get() = s.c
    val l get() = Kit.look
    open val start = 0
    open fun head(): View = View(c)
    open fun body(): View? = null
    open fun whole(): View? = null
    open val bare = false                           // hides the search button column and the panel
    open val hills = false                          // the map shows the relief under this page
    open val quiet = false                          // hides the round buttons only
    open fun shown() {}
    open fun gone() {}
    open fun back() = false
    open fun tapped(at: LL, place: Place?, route: Int) { if (place != null) s.go(PlacePage(s, place)) }
    open fun held(at: LL) { s.go(PlacePage(s, Place("Dropped pin", at, "pin"))) }
    open fun moved() {}
    open fun located() {}
    open fun small(on: Boolean) {}                  // the app became a small window, or full again
}

@SuppressLint("ViewConstructor")
class Shell(val c: Context, val hands: Hands, val map: MapHost, val prefs: Prefs, val tiles: Tiles, val loc: Loc) : FrameLayout(c), MapHost.Ear {
    private val stack = ArrayList<Page>()
    val page get() = stack.last()
    private val controls = c.col()
    private val locate: android.widget.ImageView
    private val compass: android.widget.ImageView
    private val credit: TextView
    private val note: TextView
    private val skyChip = c.row { visibility = View.GONE }
    private val scale = Scale(c)
    // Before "init", because the first page is drawn there and looks at them.
    var alerts: List<app.naksha.net.Warnings.Alert> = emptyList(); private set
    var alertsTime = 0L; private set
    private var alertsAsked = 0L
    val sheet = Sheet(c, ::sheetMoved)
    private val full = FrameLayout(c)
    /** Height of the status bar and of the navigation bar. */
    var over = 0; private set
    var under = 0; private set
    val me get() = loc.at
    var mode: Mode = runCatching { Mode.valueOf(prefs.text("mode", "CAR")) }.getOrDefault(Mode.CAR)
        set(v) { field = v; prefs.put("mode", v.name) }
    var options = Services.Options(prefs.flag("noTolls"), prefs.flag("noHighways"), prefs.flag("noFerries"))
        set(v) { field = v; prefs.flag("noTolls", false, v.noTolls); prefs.flag("noHighways", false, v.noHighways); prefs.flag("noFerries", false, v.noFerries) }
    private var firstFix = true
    var ready = false; private set

    init {
        val l = Kit.look
        fun float(name: String, label: String, f: () -> Unit) = c.round(name, label, 23, l.float, l.ink, 24, f).apply { elevation = dp(4).toFloat() }
        put(map.view)
        controls.put(float("layers", "Map type") { layersCard() }, 48, 48)
        compass = float("go_on", "Turn north up") { map.north() }
        compass.visibility = View.GONE
        controls.put(compass, 48, 48, t = 10)
        put(controls, WRAP, WRAP, Gravity.TOP or Gravity.END, r = 12, t = 12)
        credit = c.text("© OpenStreetMap", 11.5, l.ink2, Kit.medium).apply { pad(12, 8); setShadowLayer(dp(2).toFloat(), 0f, 0f, l.surface); tap("Map credits") { go(CreditPage(this@Shell)) } }
        put(credit, WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
        put(scale, 130, 30, Gravity.BOTTOM or Gravity.START, l = 12, b = 32)
        skyChip.apply { background = touch(shape(l.float, 22), 22); elevation = dp(4).toFloat(); minimumHeight = dp(44); pad(14, 0); tap(null) { sky?.let { skyCard(it) } } }
        put(skyChip, WRAP, 44, Gravity.TOP or Gravity.START, l = 12, t = 14)
        locate = float("locate", "Show my location") { locateMe() }
        put(locate, 56, 56, Gravity.BOTTOM or Gravity.END, r = 12, b = 12)
        locate.background = touch(shape(l.float, 28), 28)
        put(sheet)
        full.visibility = View.GONE
        full.isClickable = true
        put(full)
        note = c.text("", 15.5, l.onButton, Kit.medium).apply { background = shape(l.button, 16); pad(16, 12); elevation = dp(8).toFloat(); alpha = 0f; visibility = View.GONE }
        put(note, WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL, l = 24, r = 24, t = 12)
        map.ear = this
        stack += HomePage(this)
        draw(false)
    }

    fun insets(t: Int, b: Int) {
        if (t == over && b == under) return
        over = t
        under = b
        (controls.layoutParams as LayoutParams).topMargin = t + dp(12)
        (skyChip.layoutParams as LayoutParams).topMargin = t + dp(14)
        (note.layoutParams as LayoutParams).topMargin = t + dp(12)
        controls.requestLayout()
        sheet.insets(t, b)
        if (full.visibility == View.VISIBLE) draw(false)
    }

    // Moving between pages ------------------------------------------------------------------------

    fun go(p: Page) {
        page.gone()
        // Opening one place after another should not make "back" a long walk.
        if (p is PlacePage && page is PlacePage) stack.removeAt(stack.size - 1)
        stack += p
        draw(true)
        p.shown()
    }

    /** Replaces the page on top. */
    fun swap(p: Page) { page.gone(); stack.removeAt(stack.size - 1); stack += p; draw(true); p.shown() }

    fun back(): Boolean {
        if (popped != null) { unpop(); return true }
        if (page.back()) return true
        if (stack.size == 1) { if (sheet.resting > 0 && sheet.isFull) { sheet.rise(0); return true }; return false }
        page.gone()
        stack.removeAt(stack.size - 1)
        draw(true)
        page.shown()
        return true
    }

    fun home() {
        page.gone()
        while (stack.size > 1) stack.removeAt(stack.size - 1)
        draw(true)
        page.shown()
    }

    /** Draws the current page again after its data changed, without moving the panel. */
    fun refresh(p: Page) {
        if (p !== page) return
        val w = p.whole()
        if (w != null) { full.removeAllViews(); full.addView(w, LayoutParams(MATCH, MATCH)) } else { sheet.change(p.head(), p.body()) }
    }

    private var hilly = false
    private fun draw(animate: Boolean) {
        val p = page
        if (p.hills != hilly) { hilly = p.hills; if (ready) applyLook() }
        val w = p.whole()
        controls.visibility = if (p.bare || p.quiet || w != null) View.GONE else View.VISIBLE
        locate.visibility = if (p.bare || p.quiet || w != null) View.GONE else View.VISIBLE
        credit.visibility = if (w != null) View.GONE else View.VISIBLE
        scale.visibility = credit.visibility
        skyChip.visibility = if (p is HomePage && sky != null && prefs.flag("sky", true)) View.VISIBLE else View.GONE
        if (w != null) {
            full.removeAllViews()
            full.addView(w, LayoutParams(MATCH, MATCH))
            full.setBackgroundColor(if (p.bare) 0 else Kit.look.surface)
            full.isClickable = !p.bare
            if (full.visibility != View.VISIBLE && animate && !p.bare) { full.alpha = 0f; full.translationY = dp(24).toFloat(); full.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(Kit.ease).start() }
            else { full.alpha = 1f; full.translationY = 0f }
            full.visibility = View.VISIBLE
            sheet.visibility = View.GONE
            if (p.bare) credit.translationY = 0f
        } else {
            full.visibility = View.GONE
            full.removeAllViews()
            sheet.visibility = View.VISIBLE
            sheet.show(p.head(), p.body(), p.start, animate)
        }
    }

    private fun sheetMoved(h: Int, settled: Boolean) {
        val lift = -h.coerceAtMost((height * .62f).toInt()).toFloat()
        locate.translationY = lift
        credit.translationY = lift
        scale.translationY = lift
        val fade = if (height > 0 && h > height * .66f) 0f else 1f
        locate.alpha = fade
        credit.alpha = fade
        skyChip.alpha = if (height > 0 && h > height * .8f) 0f else 1f
        if (settled && height > 0) map.space(over + dp(8), h.coerceAtMost((height * .6f).toInt()))
    }

    // Map ------------------------------------------------------------------------------------------

    override fun ready() {
        ready = true
        applyLook()
        page.shown()
        metro()
        postDelayed({ freshSky() }, 1200)
        loc.last?.let(::place)
    }

    fun applyLook() = map.look(Kit.look.dark, if (page.hills) "terrain" else prefs.text("layer", "map"), prefs.flag("buildings", true), prefs.flag("english", true), traffic(), prefs.key("mapillary").let { if (it.isNotEmpty() && prefs.flag("street", false)) app.naksha.net.Street.tiles(it) else "" })

    /** TomTom's coloured roads, once you have put your own key into Settings. */
    private fun traffic(): String { val k = prefs.key("tomtom"); credit.text = if (k.isNotEmpty() && prefs.flag("traffic", true)) "© OpenStreetMap, TomTom" else "© OpenStreetMap"; return if (k.isEmpty() || !prefs.flag("traffic", true)) "" else "https://api.tomtom.com/traffic/map/4/tile/flow/{style}/{z}/{x}/{y}.png?key=" + app.naksha.net.Http.q(k) }

    override fun tapped(at: LL, place: Place?, route: Int) {
        // A tap on a green street opens its photos.
        if (place == null && route < 0 && page is HomePage && prefs.flag("street", false) && prefs.key("mapillary").isNotEmpty() && map.zoom >= 13.5) { look(at) { page.tapped(at, null, route) }; return }
        page.tapped(at, place, route)
    }

    /** Opens the street photo nearest to a place. */
    fun look(at: LL, none: () -> Unit = { say("No street photo within 80 m") }) {
        val k = prefs.key("mapillary")
        if (k.isEmpty()) { go(StreetKeyPage(this)); return }
        Bg.run({ app.naksha.net.Street.near(at, k) }) { r ->
            r.onSuccess { if (it != null) go(StreetPage(this, it)) else none() }
            r.onFailure { say(if (it is HttpError && it.code in listOf(400, 401, 403)) "Mapillary did not accept your token" else problem(it)) }
        }
    }

    // Official warnings: looked up every 20 minutes at most, and only while the app is in use.
    fun warned() = prefs.flag("warnings", true) && (me ?: map.center).let { app.naksha.net.Buses.served(it) }
    fun alertsAt(p: LL) = if (prefs.flag("warnings", true)) app.naksha.net.Warnings.at(alerts, p, System.currentTimeMillis()) else emptyList()
    fun freshAlerts(then: () -> Unit) {
        val now = System.currentTimeMillis()
        if (!warned() || now - alertsAsked < 20 * 60_000) return
        alertsAsked = now
        Bg.run({ app.naksha.net.Warnings.all(now, { tiles.keep("warnings")?.let { String(it) } }) { tiles.keep("warnings", it.toByteArray()) } }) { r ->
            r.onSuccess { alerts = it; alertsTime = now; paintSky(); then() }
            r.onFailure { alertsAsked = now - 17 * 60_000 }
        }
    }
    override fun held(at: LL) { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); page.held(at) }
    override fun byHand() { map.follow = MapHost.Follow.NO; paintLocate(); page.moved() }
    override fun idle() { prefs.put("camera", "%.5f,%.5f,%.2f".format(java.util.Locale.US, map.center.lat, map.center.lon, map.zoom)); page.moved(); metro() }
    override fun turned(bearing: Double, tilt: Double) {
        scale.show(map.center.lat, map.zoom)
        compass.rotation = -bearing.toFloat()
        val on = Math.abs(Geo.turn(0.0, bearing)) > 1 || tilt > 5
        val v = if (on) View.VISIBLE else View.GONE
        if (compass.visibility != v) compass.visibility = v
    }

    private fun paintLocate() {
        val on = map.follow != MapHost.Follow.NO
        locate.setImageDrawable(IconDrawable(if (map.follow == MapHost.Follow.HEADING) "go_on" else "locate", if (on) Kit.look.red else Kit.look.ink, dp(24)))
        locate.contentDescription = if (map.follow == MapHost.Follow.CENTER) "Turn the map with me" else "Show my location"
    }

    private fun locateMe() {
        if (!loc.allowed()) { hands.askLocation { if (it) { startLocation(); locateMe() } else say("Without location access the map cannot show where you are") }; return }
        if (!loc.switchedOn()) { say("Location is switched off on this phone"); hands.open(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)); return }
        val p = me ?: run { say("Finding your position…"); firstFix = true; return }
        if (map.follow == MapHost.Follow.CENTER) map.follow = MapHost.Follow.HEADING
        else { map.follow = MapHost.Follow.NO; map.go(p, maxOf(map.zoom, 15.5)); map.follow = MapHost.Follow.CENTER }
        paintLocate()
    }

    private val heard: (android.location.Location) -> Unit = { l -> place(l) }

    private fun place(l: android.location.Location) {
        if (page !is NavPage) map.me(LL(l.latitude, l.longitude), if (l.hasBearing() && l.speed > 1.5f) l.bearing else null, l.accuracy, l.speed)
        if (firstFix && ready) {
            firstFix = false
            if (page is HomePage) { map.go(LL(l.latitude, l.longitude), 15.2); map.follow = MapHost.Follow.CENTER; paintLocate() }
        }
        page.located()
        if (page is HomePage && ready) freshSky()
    }

    fun startLocation() = loc.listen(4000, heard)
    fun stopLocation() = loc.drop(heard)

    // Small services for the pages ------------------------------------------------------------------

    fun say(s: String) {
        note.animate().cancel()
        note.text = s
        note.visibility = View.VISIBLE
        note.animate().alpha(1f).setStartDelay(0).setDuration(150).withEndAction { note.animate().alpha(0f).setStartDelay(2600L + s.length * 25).setDuration(250).withEndAction { note.visibility = View.GONE }.start() }.start()
        note.announceForAccessibility(s)
    }

    fun distance(p: LL): String = me?.let { Fmt.distance(Geo.meters(it, p)) } ?: ""

    fun arrival(sec: Double): String { val k = Calendar.getInstance().apply { add(Calendar.SECOND, sec.toInt()) }; return Hours.clock(k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE)) }

    fun problem(e: Throwable): String = when {
        e is Services.NoRoute -> e.message ?: "No route found"
        e is HttpError && e.code == 429 -> "The server is busy. Try again in a moment"
        e is HttpError -> "The server had a problem (${e.code}). Try again in a moment"
        e is java.net.SocketTimeoutException -> "The servers are busy. Try again in a moment"
        e is IOException -> "No connection"
        else -> "Something went wrong. Try again"
    }

    fun share(p: Place) {
        val at = "%.6f,%.6f".format(java.util.Locale.US, p.at.lat, p.at.lon)
        val (y, x) = at.split(",")
        val text = listOf(p.name.takeIf { p.kind != "pin" } ?: "", p.address, "https://www.openstreetmap.org/?mlat=$y&mlon=$x#map=17/$y/$x", "Plus Code: " + Links.plusCode(p.at)).filter { it.isNotEmpty() }.joinToString("\n")
        hands.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share this place"))
    }

    fun copy(s: String, what: String) {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText(what, s))
        if (android.os.Build.VERSION.SDK_INT < 33) say("$what copied")
    }

    fun web(u: String) = hands.open(Intent(Intent.ACTION_VIEW, Uri.parse(if (u.startsWith("http")) u else "https://$u")))

    /** Is it dark there now? */
    fun dark(p: LL, at: Calendar = Calendar.getInstance()): Boolean { val (set, rise) = app.naksha.net.Things.sun(p, at); val m = at.get(Calendar.HOUR_OF_DAY) * 60 + at.get(Calendar.MINUTE); return m > set + 12 || m < rise - 20 }
    /** Rain is likely within three hours, as far as the first screen knows. */
    fun wet() = sky?.let { k -> k.code in 51..99 || k.hours.take(3).any { it.rain >= 55 } } == true

    /** The same search over there. Nothing comes back into this app. */
    fun google(q: String, at: LL) {
        val p = "%.6f,%.6f".format(java.util.Locale.US, at.lat, at.lon)
        web(if (q.isEmpty()) "https://www.google.com/maps/search/?api=1&query=${Uri.encode(p)}" else "https://www.google.com/maps/search/${Uri.encode(q)}/@$p,17z")
    }

    /** A link or text from another app. */
    fun receive(text: String) {
        val f = Links.read(text, me ?: map.center)
        when {
            f == null -> go(SearchPage(this, text.take(120)) { openPlace(it) })
            f.resolve.isNotEmpty() -> {
                say("Opening the link…")
                Bg.run({ app.naksha.net.Http.follow(f.resolve) }) { r ->
                    val u = r.getOrNull()
                    val g = u?.let { Links.read(it) }
                    if (g != null && g.resolve.isEmpty()) show(g) else say(if (r.isFailure) problem(r.exceptionOrNull()!!) else "This link has no place in it that can be read")
                }
            }
            else -> show(f)
        }
    }

    private fun show(f: Links.Found) {
        val p = f.at
        if (p != null) openPlace(Place(f.label.ifEmpty { "Dropped pin" }, p, "pin")) else go(SearchPage(this, f.query) { openPlace(it) })
    }

    /** From a long press on the app's icon. */
    fun shortcut(r: String) {
        val p = prefs.role(r)
        if (p != null) go(RoutePage(this, p)) else if (r == "search") go(SearchPage(this) { openPlace(it) }) else say("Set your $r first, on the first screen")
    }

    fun openPlace(p: Place) { if (page is SearchPage) swap(PlacePage(this, p, true)) else go(PlacePage(this, p, true)) }

    // Cards over the screen ---------------------------------------------------------------------------

    internal var popped: View? = null
    internal fun unpop() { popped?.let { removeView(it) }; popped = null }

    // Weather -------------------------------------------------------------------------------------------

    private var sky: Services.Sky? = null
    private var skyAt: LL? = null
    private var skyTime = 0L

    /** Asked for at most every half hour, or after moving a long way. */
    private fun freshSky() {
        freshAlerts { if (page is HomePage) refresh(page) }
        if (!prefs.flag("sky", true)) { skyChip.visibility = View.GONE; return }
        val p = me ?: map.center
        if (skyAt?.let { Geo.meters(it, p) < 15_000 } == true && System.currentTimeMillis() - skyTime < 1_800_000) return
        skyAt = p
        skyTime = System.currentTimeMillis()
        Bg.run({ Services.sky(p) }) { r -> r.onSuccess { sky = it; paintSky() } }
    }

    private fun paintSky() {
        val k = sky ?: return
        skyChip.removeAllViews()
        skyChip.put(c.icon(skyIcon(k.code, k.day), 20, Kit.look.ink), 20, 20, r = 7)
        skyChip.put(c.text("${k.degrees}°", 16, Kit.look.ink, Kit.strong, 1))
        if (k.aqi >= 0) { skyChip.put(View(c).apply { background = shape(airColor(k.aqi), 4) }, 8, 8, l = 11, r = 6); skyChip.put(c.text("AQI ${k.aqi}", 14.5, Kit.look.ink2, Kit.medium, 1)) }
        alertsAt(me ?: map.center).firstOrNull()?.let { skyChip.put(c.icon("warn", 19, warnColor(it.level)), 19, 19, l = 10) }
        skyChip.contentDescription = "Weather, ${k.degrees} degrees, ${skyWord(k.code)}" + if (k.aqi >= 0) ", air quality ${k.aqi}" else ""
        skyChip.visibility = if (page is HomePage) View.VISIBLE else View.GONE
    }

    // Trains and metro ---------------------------------------------------------------------------------------

    var openTransit: (String) -> java.io.InputStream = { c.assets.open("transit/$it") }
    val cities by lazy { City.list(openTransit("index.json").use { it.readBytes().toString(Charsets.UTF_8) }) }
    private val nets = LinkedHashMap<String, Trains>()
    private val waiting = HashMap<String, ArrayList<(Trains) -> Unit>>()

    fun cityAt(p: LL): City? = cities.filter { it.near(p) }.minByOrNull { Geo.meters(it.box.center, p) }
    fun trainsAt(p: LL): Trains? = cityAt(p)?.let { nets[it.file] }

    /** Reads a city's timetable the first time it is needed. Two are kept in memory. */
    fun withTrains(near: LL, then: (Trains) -> Unit) { withCity(cityAt(near) ?: return, then) }
    fun withCity(k: City, then: (Trains) -> Unit) {
        nets[k.file]?.let { then(it); return }
        waiting[k.file]?.let { it += then; return }
        waiting[k.file] = arrayListOf(then)
        Bg.run({ openTransit(k.file).use { Trains(it) } }) { r ->
            val w = waiting.remove(k.file) ?: return@run
            r.onSuccess { t -> while (nets.size > 1) nets.remove(nets.keys.first()); nets[k.file] = t; for (f in w) f(t) }
        }
    }

    var india: India? = null; private set
    private var indiaWait: ArrayList<(India) -> Unit>? = null
    fun withIndia(then: (India) -> Unit) {
        india?.let { then(it); return }
        indiaWait?.let { it += then; return }
        indiaWait = arrayListOf(then)
        Bg.run({ openTransit("india.bin").use { India(it) } }) { r -> val w = indiaWait; indiaWait = null; r.onSuccess { india = it; w?.forEach { f -> f(it) } } }
    }

    var airports: Airports? = null; private set
    fun withAirports(then: (Airports) -> Unit) {
        airports?.let { then(it); return }
        Bg.run({ Airports(java.util.zip.GZIPInputStream(openTransit("airports.bin")).use { it.readBytes().toString(Charsets.UTF_8) }) }) { r -> r.onSuccess { airports = it; then(it) } }
    }

    private var drawn = ""
    /** One line only, while its page is open. */
    var onlyLine = -1
        set(v) { if (field != v) { field = v; drawn = ""; metro() } }

    /** Shows the lines of the city you look at. */
    fun metro() {
        if (!ready) return
        if (!prefs.flag("metro", true)) { if (drawn.isNotEmpty() || onlyLine >= 0) { drawn = ""; map.transit(null) }; return }
        val k = if (map.zoom < 8) null else cityAt(map.center)
        if (k == null || drawn == k.file + onlyLine) return
        withCity(k) { t -> if (cityAt(map.center)?.file == k.file) { drawn = k.file + onlyLine; map.transit(t, onlyLine) } }
    }
}

/** How long a stretch of the map is. It shows while you zoom. */
@SuppressLint("ViewConstructor")
class Scale(c: Context) : View(c) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var label = ""
    private var long = 0f
    private var zoom = -1.0
    init { alpha = 0f }

    fun show(lat: Double, z: Double) {
        if (Math.abs(z - zoom) < .02) return
        val first = zoom < 0
        zoom = z
        if (first) return
        val perDp = 78271.517 * Math.cos(Math.toRadians(lat)) / Math.pow(2.0, z)
        val steps = if (Fmt.miles) listOf(15.24, 30.48, 60.96, 152.4, 304.8, 804.672, 1609.344, 3218.7, 8046.7, 16093.4, 32186.9, 80467.2, 160934.4, 804672.0) else listOf(5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1e3, 2e3, 5e3, 1e4, 2e4, 5e4, 1e5, 2e5, 5e5, 1e6, 2e6)
        val m = steps.lastOrNull { it / perDp <= 92 } ?: steps[0]
        label = Fmt.distance(m)
        long = (m / perDp).toFloat() * Kit.density
        animate().cancel()
        alpha = 1f
        animate().alpha(0f).setStartDelay(1500).setDuration(300).start()
        invalidate()
    }

    override fun onDraw(k: android.graphics.Canvas) {
        p.typeface = Kit.strong
        p.textSize = dp(12.5).toFloat()
        val y = height - dp(4).toFloat()
        for ((w, col) in listOf(dp(4).toFloat() to Kit.look.surface, dp(1.6).toFloat() to Kit.look.ink)) {
            p.color = col
            p.style = android.graphics.Paint.Style.STROKE
            p.strokeWidth = w
            val x = dp(3).toFloat()
            k.drawLines(floatArrayOf(x, y, x + long, y, x, y, x, y - dp(5), x + long, y, x + long, y - dp(5)), p)
            if (col == Kit.look.ink) p.style = android.graphics.Paint.Style.FILL else p.strokeWidth = dp(3).toFloat()
            k.drawText(label, x + dp(4), y - dp(7), p)
        }
    }
}

/** The row at the top of a full-screen page. */
fun Page.bar(title: String, end: View? = null): LinearLayout = c.row {
    setPadding(dp(6), s.over + dp(6), dp(6), dp(6))
    put(c.round("back", "Back", 24, 0) { s.back() }, 48, 48)
    put(c.text(title, 21, l.ink, Kit.strong, 1), weight = 1f, l = 6)
    if (end != null) put(end)
}

fun Page.scrolling(top: View, content: LinearLayout): View = c.col {
    put(top, MATCH)
    put(android.widget.ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(0, 0, 0, s.under + dp(20)); addView(content) }, MATCH, 0, 1f)
}
