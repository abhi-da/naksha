package app.naksha.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.*
import org.json.JSONArray
import java.util.Calendar

/** The tabs of the first screen. */
fun Page.tabs(now: Int, f: (Int) -> Unit) = c.pick(listOf("Nearby", "Things to do", "Contribute"), now, f)

private val shots = object : LinkedHashMap<String, Bitmap>(16, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Bitmap>) = size > 24 }

/** What to see and do around here: a travel guide, Wikipedia and the map in one list, with what suits the hour first. */
@SuppressLint("SetTextI18n")
class ThingsPage(s: Shell, private var at: LL, private val name: String = "") : Page(s) {
    override val start = 1
    private var all: List<Things.Thing>? = null
    private var kind: Things.Kind? = null
    private var trouble = ""
    private var jobs = ArrayList<Bg.Job>()
    private var rest = false
    private var turn = 0
    private var again: View? = null

    override fun head() = c.col {
        if (name.isEmpty()) put(tabs(1) { if (it == 0) s.home() else if (it == 2) s.swap(ContributePage(s)) }, MATCH, l = 16, r = 16)
        else put(c.row { put(c.text("Things to do in $name", 23, l.ink, Kit.strong, 2), weight = 1f); put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40) }, MATCH, l = 20, r = 16)
        val v = all
        if (v != null && v.size > 4) put(c.chips {
            put(c.chip("All", null, kind == null) { kind = null; show() }, r = 8)
            for (k in Things.Kind.entries) if (v.any { it.kind == k }) put(c.chip(k.label, null, kind == k) { kind = if (kind == k) null else k; show() }, r = 8)
        }, MATCH, t = 12)
    }

    private fun sun() = Calendar.getInstance().let { Things.sun(at, it).first - Trains.minute(it) }
    private fun list(): List<Things.Thing> = Things.rank((all ?: emptyList()).filter { (kind == null || it.kind == kind) && Geo.meters(it.at, at) < 30_000 }, at, s.wet(), sun())

    private fun moment(): String? {
        val sun = sun()
        val m = Trains.minute(Calendar.getInstance()) + sun
        return if (s.wet()) "Rain is likely soon, so places with a roof come first." else if (sun in 0..150) "The sun sets at ${Hours.clock(m % 1440)}. Beaches, forts and viewpoints come first." else if (sun < -20) "It is dark now. Parks and forts are further down; check when places close." else null
    }

    override fun body() = c.col {
        if (all == null) { put(c.text(trouble.ifEmpty { "Looking what there is…" }, 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14); if (trouble.isNotEmpty()) put(c.link("Try again") { load(true) }, l = 10); return@col }
        val v = list()
        if (v.isEmpty()) put(c.text("Nothing of this kind is in the guide or on the map here. Move the map and tap “Look here”.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14)
        else moment()?.let { put(c.text(it, 15, l.ink2), MATCH, l = 20, r = 20, t = 4, b = 6) }
        for (t in v.take(if (rest) 80 else 15)) put(row(t), MATCH)
        if (!rest && v.size > 15) put(c.link("All ${v.size}") { rest = true; s.refresh(this@ThingsPage) }, l = 8)
        put(c.item("climb", "Treks", "Trails, forts and peaks further out") { s.go(TreksPage(s)) }, MATCH, t = 6)
        put(c.item("calendar", "Plan a day", "Several places in the best order") { s.go(DayPage(s)) }, MATCH)
        put(c.text("From Wikivoyage and Wikipedia (CC BY-SA 4.0) and OpenStreetMap. Written by travellers, so check hours and prices. It has no events or concerts.", 13.5, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }

    private fun icon(t: Things.Thing) = when (t.kind) { Things.Kind.OUT -> "tree"; Things.Kind.CULTURE -> if (Regex("(?i)museum|gallery").containsMatchIn(t.name)) "image" else if (Regex("(?i)theat|auditorium").containsMatchIn(t.name)) "mask" else "pray"; Things.Kind.FUN -> if (Regex("(?i)mall|market").containsMatchIn(t.name)) "shop" else "star"; Things.Kind.FOOD -> "fork"; else -> "camera" }

    private fun row(t: Things.Thing): View = c.row {
        pad(16, 9)
        gravity = Gravity.TOP
        val v = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = shape(l.fill, 16) }
        val old = shots[t.pic]
        if (old != null) v.setImageBitmap(old) else { v.setImageDrawable(IconDrawable(icon(t), l.ink, dp(24))); v.scaleType = ImageView.ScaleType.CENTER; if (t.pic.isNotEmpty()) picture(t.pic) { b -> v.scaleType = ImageView.ScaleType.CENTER_CROP; v.setImageBitmap(b) } }
        put(v, 72, 72, r = 14)
        put(c.col {
            put(c.text(t.name, 17, l.ink, Kit.medium, 2))
            put(c.text(listOf(t.kind.label.takeIf { kind == null } ?: "", Fmt.distance(Geo.meters(s.me ?: at, t.at)), t.price.takeIf { it.length < 24 } ?: "").filter { it.isNotEmpty() }.joinToString("  ·  "), 14.5, l.ink2, lines = 1), t = 3)
            if (t.text.isNotEmpty()) put(c.text(t.text, 14.5, l.ink2, lines = 2), t = 3)
        }, weight = 1f)
        background = touch(null)
        tap(null) { s.go(ThingPage(s, t)) }
    }

    private fun picture(u: String, f: (Bitmap) -> Unit) { jobs += Bg.run({ shot(u) }) { r -> r.getOrNull()?.let(f) } }

    private fun show() { s.refresh(this); pins() }
    private fun pins() = s.map.pins(list().take(25).map { it.osm?.copy(name = it.name, at = it.at) ?: Place(it.name, it.at, "attraction") }, null)

    private fun load(fresh: Boolean) {
        val now = ++turn
        val p = at
        trouble = ""
        again?.visibility = View.GONE
        s.refresh(this)
        val key = "do/%.2f/%.2f".format(java.util.Locale.US, p.lat, p.lon)
        jobs += Bg.run({
            val kept = s.tiles.keep(key)?.let { try { JSONArray(String(it)) } catch (e: org.json.JSONException) { null } }
            if (!fresh && kept != null && System.currentTimeMillis() - kept.getLong(0) < 5 * 86_400_000L) return@run (1 until kept.length()).map { Things.Thing.of(kept.getJSONObject(it)) }
            val bad = ArrayList<Throwable>()
            fun <T> ask(f: () -> List<T>): java.util.concurrent.FutureTask<List<T>> = java.util.concurrent.FutureTask<List<T>> { try { f() } catch (e: java.io.IOException) { synchronized(bad) { bad += e }; emptyList() } catch (e: org.json.JSONException) { emptyList() } }.also { Thread(it, "things").start() }
            val g = ask { Things.guide(p) }; val w = ask { Things.wiki(p) }; val m = ask { Things.map(p) }
            val v = Things.join(g.get(), w.get(), m.get())
            if (v.isEmpty()) bad.firstOrNull()?.let { throw it }
            if (bad.isEmpty() && v.isNotEmpty()) { val a = JSONArray().put(System.currentTimeMillis()); v.forEach { a.put(it.json()) }; s.tiles.keep(key, a.toString().toByteArray()); s.tiles.few("do/", 20) }
            v
        }) { r ->
            if (now != turn) return@run
            r.onSuccess { all = it; pins(); if (it.isNotEmpty() && s.page === this) s.map.fit(list().take(6).map { x -> x.at } + p) }
            r.onFailure { trouble = s.problem(it) }
            s.refresh(this)
        }
    }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        val b = c.button("Look here", "search", false) { at = s.map.center; all = null; rest = false; load(false) }.apply { background = touch(shape(l.surface, 26), 26); elevation = dp(4).toFloat(); visibility = View.GONE; minimumHeight = dp(44) }
        again = b
        s.addView(b, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, dp(44), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = s.over + dp(14) })
        if (all == null) load(false) else pins()
    }
    override fun gone() { again?.let { s.removeView(it) }; again = null; jobs.forEach { it.cancel() }; jobs.clear() }
    override fun moved() { if (all != null && Geo.meters(at, s.map.center) > 6000) again?.visibility = View.VISIBLE }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place != null) all?.firstOrNull { it.name == place.name }?.let { s.go(ThingPage(s, it)) } ?: s.go(PlacePage(s, place)) }
}

internal fun shot(u: String): Bitmap? {
    synchronized(shots) { shots[u] }?.let { return it }
    val b = Http.bytes(u)
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(b, 0, b.size, o)
    o.inSampleSize = maxOf(1, o.outWidth / 480)
    o.inJustDecodeBounds = false
    o.inPreferredConfig = Bitmap.Config.RGB_565
    return BitmapFactory.decodeByteArray(b, 0, b.size, o)?.also { synchronized(shots) { shots[u] = it } }
}

/** One thing to do, in the words of the guide. */
class ThingPage(s: Shell, private val t: Things.Thing) : Page(s) {
    override val start = 1
    private var pic: Bitmap? = null
    private var job: Bg.Job? = null
    private val place = (t.osm ?: Place(t.name, t.at, "attraction", t.address, tags = listOf("website" to t.web, "phone" to t.phone).filter { it.second.isNotEmpty() }.toMap())).copy(name = t.name)

    override fun head() = c.col {
        put(c.row {
            gravity = Gravity.TOP
            put(c.col { put(c.text(t.name, 25, l.ink, Kit.strong, 3)); put(c.text(listOf(t.kind.label, s.distance(t.at)).filter { it.isNotEmpty() }.joinToString("  ·  "), 16, l.ink2), t = 5) }, weight = 1f, t = 2)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 10)
        }, MATCH, l = 20, r = 16)
        put(c.row {
            put(c.button("Directions", "go") { s.prefs.visited(place); s.go(RoutePage(s, place)) }, 0, 52, 1f)
            put(c.round(if (s.prefs.isSaved(place)) "star_on" else "star", "Save") { s.saveCard(place) { s.refresh(this@ThingPage) } }, 52, 52, l = 8)
            put(c.round("share", "Share") { s.share(place) }, 52, 52, l = 8)
        }, MATCH, l = 16, r = 16, t = 16)
    }

    override fun body() = c.col {
        pic?.let { b -> put(ImageView(c).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = shape(l.line, 18); contentDescription = "Picture of ${t.name}" }, MATCH, 200, l = 16, r = 16, t = 10, b = 4) }
        if (t.text.isNotEmpty()) put(c.text(t.text, 16.5, l.ink), MATCH, l = 20, r = 20, t = 12, b = 8)
        // These can hold warnings, so nothing is cut short.
        fun full(icon: String, title: String, x: String) { if (x.isNotEmpty()) put(c.row { gravity = Gravity.TOP; pad(16, 9); put(c.icon(icon, 21).apply { background = shape(l.fill, 20) }, 40, 40, r = 14); put(c.col { put(c.text(title, 14.5, l.ink2)); put(c.text(x.replaceFirstChar { it.uppercase() }, 16, l.ink), t = 3) }, weight = 1f) }, MATCH) }
        full("clock", "Hours, check before you go", t.hours)
        full("rupee", "Price, may have changed", t.price)
        full("go", "Getting there", t.how)
        if (t.address.isNotEmpty()) put(c.item("pin", t.address) { s.copy(t.address, "Address") }, MATCH)
        if (t.phone.isNotEmpty()) put(c.item("phone", t.phone) { s.hands.open(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + t.phone.filter { it.isDigit() || it == '+' }))) }, MATCH)
        if (t.web.isNotEmpty()) put(c.item("web", t.web.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/').take(60)) { s.web(t.web) }, MATCH)
        put(c.item("info", "All about this place", "Street photos, weather warnings, buses and more") { s.go(PlacePage(s, place)) }, MATCH)
        if (t.page.isNotEmpty()) put(c.item("book", "Read on ${t.source}", "Text: ${t.source}, CC BY-SA 4.0" + if (pic != null) ". Picture: Wikimedia Commons" else "") { s.web(t.page) }, MATCH)
    }

    override fun shown() {
        s.map.pins(listOf(place), place)
        s.map.go(t.at, maxOf(s.map.zoom, 15.0))
        if (t.pic.isNotEmpty() && pic == null) job = Bg.run({ shot(t.pic) }) { r -> r.getOrNull()?.let { pic = it; s.refresh(this) } }
    }
    override fun gone() { job?.cancel() }
}

/** Small things missing on the map around you that a passer-by can see. */
class HelpPage(s: Shell, private var tab: Int = 0) : Page(s) {
    override val start = 1
    private val at = s.me ?: s.map.center
    private var gaps: List<Place>? = null
    private var new: List<Place>? = null
    private var notes: List<Services.Note>? = null
    private val bad = HashMap<Int, String>()
    private val jobs = ArrayList<Bg.Job>()
    private val box = Box(at.lat - .007, at.lon - .0075, at.lat + .007, at.lon + .0075)

    override fun head() = c.col {
        put(c.row { put(c.text("Help the map", 25, l.ink, Kit.strong, 1), weight = 1f); put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40) }, MATCH, l = 20, r = 16)
        put(c.chips { for ((i, n) in listOf("Missing details", "Maybe missing", "Questions").withIndex()) put(c.chip(n, null, tab == i) { tab = i; load(); show() }, r = 8) }, MATCH, t = 14)
    }

    override fun body() = c.col {
        val text = when (tab) { 0 -> "Shops and places near you without a name or opening hours. Look at the sign, tap, type it in."; 1 -> "In the list of Overture Maps, but not on OpenStreetMap. Go and look: only add what is really there, in your own words."; else -> "Open questions that other mappers have left here. Answer them on openstreetmap.org." }
        put(c.text(text, 15, l.ink2), MATCH, l = 20, r = 20, t = 4, b = 8)
        val n = when (tab) { 0 -> gaps?.size; 1 -> new?.size; else -> notes?.size }
        if (n == null || n == 0) { put(c.text(bad[tab] ?: if (n == null) "Looking around…" else "Nothing within about 800 m. Well mapped!", 16, l.ink), MATCH, l = 20, r = 20, t = 8, b = 14); if (tab in bad) put(c.link("Try again") { bad.remove(tab); load(); show() }, l = 10); return@col }
        fun far(p: LL) = c.text(Fmt.distance(Geo.meters(at, p)), 14.5, l.ink2)
        when (tab) {
            0 -> for (p in gaps!!.take(60)) put(c.item(if (p.name.isEmpty()) "shop" else "clock", p.name.ifEmpty { Kinds.name(p.kind).ifEmpty { "Shop" } }, if (p.name.isEmpty()) "No name on the map" else "No opening hours", far(p.at)) { s.go(FixPage(s, p)) }, MATCH)
            1 -> for (p in new!!.take(60)) put(c.item("plus", p.name, listOf(Kinds.name(p.kind), p.address).filter { it.isNotEmpty() }.joinToString("  ·  "), far(p.at)) { s.go(FixPage(s, p)) }, MATCH)
            else -> for (x in notes!!.take(40)) put(c.item("note", x.text.take(140), x.time, far(x.at)) { s.web("https://www.openstreetmap.org/note/${x.id}") }, MATCH)
        }
    }

    private fun show() { s.refresh(this); s.map.pins(when (tab) { 0 -> gaps?.map { it.copy(name = it.name.ifEmpty { "?" }) }; 1 -> new; else -> notes?.map { Place("", it.at, "pin") } } ?: emptyList(), null) }

    private fun load() {
        val i = tab
        if (i in bad || when (i) { 0 -> gaps != null; 1 -> new != null; else -> notes != null }) return
        jobs += Bg.run<Any>({
            when (i) {
                0 -> Services.gaps(box).sortedBy { Geo.meters(at, it.at) }
                1 -> { val known = Services.categories.filter { it.id !in setOf("station", "airport", "trek", "bus", "parking") }.flatMap { k -> Around.mapped(k.id, box) }
                    Services.categories.flatMap { k -> Around.more(k.id, box) }.distinctBy { it.key }.filter { p -> known.none { Around.same(it, p) } }.sortedBy { Geo.meters(at, it.at) } }
                else -> Services.notes(box).sortedBy { Geo.meters(at, it.at) }
            }
        }) { r ->
            @Suppress("UNCHECKED_CAST") r.onSuccess { when (i) { 0 -> gaps = it as List<Place>; 1 -> new = it as List<Place>; else -> notes = it as List<Services.Note> } }
            r.onFailure { bad[i] = s.problem(it) }
            if (i == tab) show()
        }
    }

    override fun shown() { s.map.routes(emptyList(), 0, null, null); if (s.map.zoom < 14.5) s.map.go(at, 16.0); load(); show() }
    override fun gone() { jobs.forEach { it.cancel() }; jobs.clear() }
    override fun tapped(at: LL, place: Place?, route: Int) { if (place != null && place.kind != "pin") (gaps.orEmpty() + new.orEmpty()).firstOrNull { it.key == place.key }?.let { s.go(FixPage(s, it)) } ?: super.tapped(at, place, route) }
}
