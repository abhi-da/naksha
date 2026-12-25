package app.naksha.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.*
import java.util.Calendar

fun warnColor(l: Warnings.Level) = when (l) { Warnings.Level.HIGH -> Kit.look.red; Warnings.Level.SOME -> Kit.look.amber; else -> Kit.look.ink2 }

private fun moment(t: Long): String {
    val k = Calendar.getInstance(); val today = k.get(Calendar.DAY_OF_YEAR)
    k.timeInMillis = t
    val c = Hours.clock(k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE))
    return if (k.get(Calendar.DAY_OF_YEAR) == today) c else java.text.SimpleDateFormat("EEE", java.util.Locale.ENGLISH).format(k.time) + " " + c
}
private fun span(a: Warnings.Alert) = (if (a.from > System.currentTimeMillis() + 600_000) "From ${moment(a.from)} until " else "Until ") + moment(a.until)

/** Warnings as rows, the worst first. */
fun LinearLayout.warnings(s: Shell, l: List<Warnings.Alert>, where: String) {
    for (a in l.take(3)) put(context.item("warn", a.event + where, span(a) + "  ·  " + a.sender, tint = warnColor(a.level)) { s.go(WarnPage(s, a)) }, MATCH)
    if (l.size > 3) put(context.link("${l.size - 3} more warnings") { s.go(WarnListPage(s)) }, l = 6)
}

/** One official warning, with its area on the map. */
class WarnPage(s: Shell, private val a: Warnings.Alert) : Page(s) {
    override val start = 1
    override fun head() = c.col {
        put(c.row {
            gravity = Gravity.TOP
            put(c.icon("warn", 26, warnColor(a.level)), 30, 30, r = 12)
            put(c.col { put(c.text(a.event, 23, l.ink, Kit.strong, 2)); put(c.text(span(a), 16, l.ink2, lines = 2), t = 5) }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 8)
        }, MATCH, l = 20, r = 16)
    }
    override fun body() = c.col {
        put(c.text(a.text, 17, l.ink), MATCH, l = 20, r = 20, t = 2, b = 10)
        if (a.advice.isNotEmpty()) put(c.item("info", a.advice), MATCH)
        put(c.item("pin", a.area.ifEmpty { "The area is on the map" }, if (s.me?.let(a::covers) == true) "You are inside this area" else if (s.me != null) "You are outside this area" else null), MATCH)
        put(c.item("web", "On the SACHET site", "All warnings, and the official app") { s.web(Warnings.PAGE) }, MATCH)
        put(c.text("From ${a.sender}, through SACHET of the National Disaster Management Authority. Naksha looks only while it is open. For warnings at any time, use the official SACHET app. Emergency: 112.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }
    override fun shown() { s.map.routes(emptyList(), 0, null, null); s.map.pins(emptyList(), null); a.rings.map { it + it[0] }.let { if (a.level == Warnings.Level.HIGH) s.map.trail(emptyList(), it) else s.map.trail(it, emptyList()) }; if (a.rings.isNotEmpty()) s.map.fit(Box.of(a.rings.flatten()).let { listOf(LL(it.south, it.west), LL(it.north, it.east)) }) }
    override fun gone() { s.map.trail(emptyList(), emptyList()) }
    override fun tapped(at: LL, place: Place?, route: Int) {}
}

/** Every warning in force in the country. */
class WarnListPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val v = c.col {
            val now = System.currentTimeMillis()
            val p = s.me ?: s.map.center
            val (here, far) = s.alerts.filter { it.live(now) }.partition { it.covers(p) }
            fun rows(x: List<Warnings.Alert>) { for (a in x) put(c.item("warn", a.event, a.area.ifEmpty { a.text.take(80) } + "  ·  " + span(a), tint = warnColor(a.level)) { s.go(WarnPage(s, a)) }, MATCH) }
            put(c.heading("Where you are"), MATCH, t = 4, b = 4)
            if (here.isEmpty()) put(c.text(if (s.alertsTime == 0L) "The warnings could not be fetched yet." else "None in force.", 16, l.ink2), MATCH, l = 20, r = 20, b = 8) else rows(here)
            if (far.isNotEmpty()) { put(c.heading("Elsewhere in India"), MATCH, t = 14, b = 4); rows(far) }
            put(c.text("Official warnings from SACHET, National Disaster Management Authority." + if (s.alertsTime > 0) " Looked up at ${moment(s.alertsTime)}." else "", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
        }
        return scrolling(bar("Official warnings"), v)
    }
    override fun shown() { s.freshAlerts { s.refresh(this) } }
}

private fun tide(x: Water.Tide) = (if (x.high) "High" else "Low") + " tide about " + Hours.clock(x.time) + (if (x.tomorrow) " tomorrow" else "")

/** Waves and tide at a beach, harbour or ferry. */
fun LinearLayout.seaCard(q: Water.Sea) {
    val l = Kit.look
    put(context.heading("The sea now"), MATCH, t = 14, b = 6)
    val high = q.most > q.waves + .4
    put(context.item("boat", "${Water.word(q.waves)}, ${"%.1f".format(java.util.Locale.US, q.waves)} m" + if (!q.degrees.isNaN()) "  ·  water ${Math.round(q.degrees)}°" else "", if (high) "Up to ${"%.1f".format(java.util.Locale.US, q.most)} m in the next 12 hours" else "Much the same for the next 12 hours", tint = if (q.most >= 2.5) l.red else if (q.most >= 1.25) l.amber else l.ink), MATCH)
    val t = q.tides
    if (t.isNotEmpty()) put(context.item("clock", tide(t[0]), (if (t.size > 1) "Then " + tide(t[1]).replaceFirstChar { it.lowercase() } + ". " else "") + "Can be half an hour out"), MATCH)
    put(context.text("A forecast by Open-Meteo for the open water nearby, not a promise that swimming is safe. Heed flags and lifeguards.", 13.5, l.ink3), MATCH, l = 16, r = 16, t = 4, b = 8)
}

fun riverText(r: Water.Rise): String {
    val d = try { java.text.SimpleDateFormat("EEEE", java.util.Locale.ENGLISH).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(r.day)!!) } catch (e: java.text.ParseException) { "soon" }
    return (if (r.times < 50) "About ${Math.round(r.times)} times the usual flow" else "Far more water than usual") + " expected on $d. Streams may be impossible to cross"
}

/** The token for street photos. */
class StreetKeyPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val k = s.prefs.key("mapillary")
        return scrolling(bar("Street photos"), c.col {
            put(c.text("Mapillary holds street photos that anybody may take and use. It is the nearest free thing to Street View. In India some roads have many, others none. It needs a free token of your own.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
            for ((i, t) in listOf("Make a free account and open the developer page below.", "Register an application. Any name will do, such as Naksha.", "Copy the Client Token, which begins with MLY, and put it in here.").withIndex())
                put(c.row { gravity = Gravity.TOP; pad(20, 8); put(c.text("${i + 1}", 16, l.ink, Kit.strong), 24); put(c.text(t, 16, l.ink), weight = 1f) }, MATCH)
            put(c.item("web", "Open the developer page", "mapillary.com/dashboard/developers") { s.web("https://www.mapillary.com/dashboard/developers") }, MATCH, t = 6)
            put(c.item("key", "Client token", if (k.isEmpty()) "Not set" else "•••• " + k.takeLast(4)) { s.askText("Client token", "MLY|…", k) { x -> val t = x.trim(); if (t.isNotEmpty() && !t.startsWith("MLY|")) s.say("A client token begins with MLY|") else { s.prefs.key("mapillary", t); s.prefs.flag("street", false, t.isNotEmpty()); s.applyLook(); s.refresh(this@StreetKeyPage) } } }, MATCH)
            if (k.isNotEmpty()) put(c.toggle("camera", "Show photo streets on the map", "Green lines. Tap one to look around", s.prefs.flag("street", false)) { s.prefs.flag("street", false, it); s.applyLook() }, MATCH)
            put(c.text("The token stays on this phone. While the lines are on, Mapillary (owned by Meta) sees which part of the map you look at.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
        })
    }
}

/** Street photos, one after another along the way they were taken. */
@SuppressLint("ViewConstructor")
class StreetPage(s: Shell, private var shot: Street.Shot) : Page(s) {
    private var ids: List<String> = emptyList()
    private var picture: Bitmap? = null
    private var busy = false
    private var asked = ""

    override fun whole(): View = FrameLayout(c).apply {
        setBackgroundColor(0xFF0C0F0E.toInt())
        val i = ids.indexOf(shot.id)
        picture?.let { b -> put(if (shot.round) RoundView(c, b) else ShotView(c, b), MATCH, MATCH, t = 0) }
        if (picture == null) put(c.text(if (busy) "Fetching the photo…" else "No photo", 16, 0xFFD0D5D2.toInt()), WRAP, WRAP, Gravity.CENTER)
        val dark = 0xCC161B19.toInt(); val white = 0xFFF4F6F4.toInt()
        put(c.round("back", "Back", 24, dark, white, 24) { s.back() }, 48, 48, Gravity.TOP or Gravity.START, l = 12, t = s.over / Kit.density + 12)
        put(c.col {
            background = shape(dark, 18)
            pad(16, 12)
            put(c.text(java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(shot.time)), 17, white, Kit.strong, 1))
            put(c.text((if (shot.by.isNotEmpty()) "By ${shot.by}, " else "") + "Mapillary, CC BY-SA", 14, 0xFFAAB2AE.toInt(), lines = 1).apply { minHeight = dp(44); gravity = Gravity.CENTER_VERTICAL; tap("Open on Mapillary") { s.web("https://www.mapillary.com/app/?pKey=${shot.id}&focus=photo") } })
            put(c.row {
                put(c.button("Previous", "back", false) { step(ids[i - 1]) }.apply { isEnabled = i > 0; alpha = if (i > 0) 1f else .35f }, 0, 50, 1f)
                put(c.button("Next", "right", false) { step(ids[i + 1]) }.apply { isEnabled = i >= 0 && i < ids.size - 1; alpha = if (isEnabled) 1f else .35f }, 0, 50, 1f, l = 8)
            }, MATCH, t = 4)
        }, MATCH, WRAP, Gravity.BOTTOM, l = 12, r = 12, b = s.under / Kit.density + 12)
    }

    private fun step(id: String) {
        if (busy) return
        busy = true
        val k = s.prefs.key("mapillary")
        Bg.run({ Street.shot(id, k) }) { r -> busy = false; r.getOrNull()?.let { shot = it; load() } ?: s.say("This photo cannot be fetched") }
    }

    private fun load() {
        val x = shot
        if (asked == x.id && picture != null) return
        asked = x.id
        busy = true
        s.refresh(this)
        Bg.run({ val b = Http.bytes(x.url); android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size) }) { r -> busy = false; if (x === shot) { r.getOrNull()?.let { picture = it } ?: s.say("This photo cannot be fetched"); s.refresh(this) } }
        if (x.id !in ids && x.sequence.isNotEmpty()) { val k = s.prefs.key("mapillary"); Bg.run({ Street.ids(x.sequence, k) }) { r -> r.onSuccess { ids = it; s.refresh(this) } } }
    }
    override fun shown() { load() }
}

/** A photo that can be moved from side to side to see all of it at full height. */
@SuppressLint("ViewConstructor")
open class ShotView(c: android.content.Context, protected val b: Bitmap) : View(c) {
    protected val p = Paint(Paint.FILTER_BITMAP_FLAG)
    protected var side = .5f
    private var last = 0f
    init { contentDescription = "Street photo" }
    protected open fun scale() = minOf(maxOf(width.toFloat() / b.width, height * .62f / b.height), height.toFloat() / b.height).coerceAtLeast(width.toFloat() / b.width)
    override fun onDraw(k: Canvas) {
        val m = scale(); val w = b.width * m; val h = b.height * m
        val l = -(w - width) * side; val t = ((height - h) * .38f).coerceAtLeast(0f)
        k.drawBitmap(b, null, RectF(l, t, l + w, t + h), p)
    }
    protected open fun moved(d: Float) { val w = b.width * scale() - width; if (w > 1) side = (side - d / w).coerceIn(0f, 1f) }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_MOVE) { moved(e.x - last); invalidate() }; last = e.x; return true }
}

/** A photo of everything around: turn it with a finger, without end. */
@SuppressLint("ViewConstructor")
class RoundView(c: android.content.Context, b: Bitmap) : ShotView(c, b) {
    override fun onDraw(k: Canvas) {
        // The middle 110 degrees of height; the sky and the car roof are not worth the room.
        val top = (b.height * .2f).toInt(); val h = (b.height * .61f).toInt()
        val m = height.toFloat() / h
        val from = side * b.width
        for (i in -1..1) { val l = (i * b.width - from) * m + width / 2f; if (l < width && l + b.width * m > 0) k.drawBitmap(b, Rect(0, top, b.width, top + h), RectF(l, 0f, l + b.width * m, height.toFloat()), p) }
    }
    override fun moved(d: Float) { val m = height / (b.height * .61f); side = ((side - d / (b.width * m)) % 1f + 1f) % 1f }
}
