package app.naksha.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.*
import app.naksha.store.Backup
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal fun Page.sure(title: String, text: String, yes: String, f: () -> Unit) { AlertDialog.Builder(c, dialogTheme()).setTitle(title).setMessage(text).setNegativeButton("Cancel", null).setPositiveButton(yes) { _, _ -> f() }.show() }

/** Where you were, day by day. Off until you switch it on, and only on this phone. */
@SuppressLint("SetTextI18n")
class TimelinePage(s: Shell) : Page(s) {
    override val start = 1
    private var day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private var parts: List<Days.Part> = emptyList()
    private var names: List<String> = emptyList()
    private var all: List<String> = emptyList()
    private var job: Bg.Job? = null
    private val on get() = s.prefs.flag("diary")

    private fun title(d: String): String { val t = SimpleDateFormat("yyyy-MM-dd", Locale.US); return if (d == t.format(Date())) "Today" else if (d == t.format(Date(System.currentTimeMillis() - 86_400_000))) "Yesterday" else SimpleDateFormat("EEE d MMM yyyy", Locale.ENGLISH).format(t.parse(d)!!) }

    override fun head() = c.col {
        put(c.row {
            put(c.text("Timeline", 25, l.ink, Kit.strong, 1), weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40)
        }, MATCH, l = 20, r = 16)
        if (on || all.isNotEmpty()) put(c.row {
            val i = all.indexOf(day)
            val older = if (i < 0) all.firstOrNull { it < day } else all.getOrNull(i + 1)
            val newer = all.lastOrNull { it > day }
            put(c.round("back", "Day before", 20, if (older != null) l.fill else 0, if (older != null) l.ink else l.ink3) { if (older != null) open(older) }, 44, 44)
            put(c.mid(c.text(title(day), 18, l.ink, Kit.medium, 1)), weight = 1f)
            put(c.round("right", "Day after", 20, if (newer != null) l.fill else 0, if (newer != null) l.ink else l.ink3) { if (newer != null) open(newer) }, 44, 44)
        }, MATCH, l = 16, r = 16, t = 12)
    }

    override fun body() = c.col {
        if (!on) {
            put(c.text(if (all.isEmpty()) "See where you were on any day, how you got there and how long you stayed. It is off now." else "The timeline is off. The days below are kept until you delete them.", 16, l.ink), MATCH, l = 20, r = 20, t = 12)
            put(c.text("The positions stay in files on this phone. They are never sent anywhere, and are left out of Google's backup. Android asks for “Allow all the time”, because otherwise nothing can be noted while the app is closed. It uses a rough position every few minutes, so the battery barely notices.", 15, l.ink2), MATCH, l = 20, r = 20, t = 8, b = 10)
            put(c.button("Switch it on", "recent") { s.hands.askAlways { ok -> if (s.loc.allowed()) { s.hands.diary(true); s.say(if (ok) "The timeline is on" else "On, but only while the app is open"); s.refresh(this@TimelinePage) } else s.say("The timeline needs your location") } }, MATCH, l = 16, r = 16, b = 10)
        } else if (!s.hands.always()) put(c.item("warn", "It notes nothing while the app is closed", "Tap, then choose “Allow all the time”") { s.hands.askAlways { s.refresh(this@TimelinePage) } }, MATCH, t = 6)
        if (parts.isEmpty() && (on || all.isNotEmpty())) put(c.text(if (day in all) "Not enough positions on this day." else "Nothing noted yet. The first places show after you have been somewhere for about ten minutes.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14)
        if (parts.isNotEmpty()) {
            val foot = parts.filter { !it.stay && it.walked }.sumOf { it.meters }; val ride = parts.filter { !it.stay && !it.walked }.sumOf { it.meters }
            put(c.text(listOfNotNull("${parts.count { it.stay }} places", if (foot > 0) "${Fmt.distance(foot)} on foot" else null, if (ride > 0) "${Fmt.distance(ride)} by vehicle" else null).joinToString("  ·  "), 15, l.ink2), MATCH, l = 20, r = 20, t = 10, b = 4)
        }
        for ((i, p) in parts.withIndex()) {
            val time = clock(p.begin) + " – " + if (i == parts.size - 1 && day == all.firstOrNull() && System.currentTimeMillis() - p.end < 1_200_000) "now" else clock(p.end)
            if (p.stay) put(c.item(icon(p.at), names[i].ifEmpty { "Somewhere" }, "$time  ·  ${Fmt.duration((p.end - p.begin) / 1000.0)}", if (names[i].isEmpty()) c.link("Look up") { look(p.at) } else null) { s.openPlace(Place(names[i].ifEmpty { "Dropped pin" }, p.at, "pin")) }, MATCH)
            else put(c.item(if (p.walked) "walk" else "bus", (if (p.walked) "On foot" else "By vehicle") + ", ${Fmt.distance(p.meters)}", "$time  ·  ${Fmt.duration((p.end - p.begin) / 1000.0)}") { s.map.fit(p.line); s.sheet.rise(0) }, MATCH)
        }
        if (all.isNotEmpty()) {
            put(c.gapLine(16), t = 10, b = 6)
            if (day in all) put(c.item("trash", "Delete this day") { sure("Delete ${title(day)}?", "The positions of this day are removed from the phone.", "Delete") { s.hands.days.delete(day); reload(all.firstOrNull { it != day } ?: day) } }, MATCH)
            put(c.item("trash", "Delete the whole timeline", if (all.size == 1) "1 day" else "${all.size} days") { sure("Delete everything?", "All ${all.size} days are removed. This cannot be undone.", "Delete all") { s.hands.days.clear(); reload(day) } }, MATCH)
        }
        if (on) {
            put(c.text("Keep days for", 17, l.ink, Kit.medium), MATCH, l = 16, r = 16, t = 14)
            val v = listOf("90", "365", "0")
            put(c.pick(listOf("3 months", "1 year", "Always"), v.indexOf(s.prefs.text("diary_keep", "365")).coerceAtLeast(0)) { s.prefs.put("diary_keep", v[it]); s.refresh(this@TimelinePage) }, MATCH, l = 16, r = 16, t = 10)
            put(c.button("Switch it off", null, false) { s.hands.diary(false); s.refresh(this@TimelinePage) }, MATCH, l = 16, r = 16, t = 16, b = 8)
        }
    }

    private fun clock(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { Hours.clock(Trains.minute(it)) }
    private fun own(p: LL) = s.prefs.saved.filter { it.role != "park" && Geo.meters(it.at, p) < 170 }.minByOrNull { Geo.meters(it.at, p) }
    private fun icon(p: LL) = when (own(p)?.role) { "home" -> "home_on"; "work" -> "work_on"; "star" -> "star_on"; else -> "pin" }
    private fun look(p: LL) { s.say("Asking OpenStreetMap…"); Bg.run({ Services.reverse(p) }) { r -> r.getOrNull()?.let { x -> s.hands.days.call(p, x.name.ifEmpty { x.address.substringBefore(',') }); reload(day) } ?: s.say("No name was found") } }

    private fun open(d: String) = reload(d)
    private fun reload(d: String) {
        day = d
        job?.cancel()
        job = Bg.run({ val days = s.hands.days; val f = days.read(d); val v = Days.parts(f, System.currentTimeMillis()); Triple(days.days(), v, v.map { if (it.stay) days.called(it.at) else "" }) }) { r ->
            r.getOrNull()?.let { (a, v, n) -> all = a; parts = v; names = v.mapIndexed { i, p -> if (!p.stay) "" else own(p.at)?.let { o -> when (o.role) { "home" -> "Home"; "work" -> "Work"; else -> o.name } } ?: n[i] } }
            s.refresh(this)
            if (s.page === this) { s.map.trail(emptyList(), parts.filter { !it.stay }.map { it.line }); s.map.pins(parts.withIndex().filter { it.value.stay }.map { (i, p) -> Place(names[i], p.at, "stop") }, null); parts.flatMap { it.line }.let { if (it.isNotEmpty()) s.map.fit(it) } }
        }
    }

    override fun shown() { s.map.routes(emptyList(), 0, null, null); s.map.pins(emptyList(), null); reload(day) }
    override fun gone() { job?.cancel(); s.map.trail(emptyList(), emptyList()) }
}

/** Everything of yours in one file, and back again. */
class BackupPage(s: Shell) : Page(s) {
    private var busy = ""
    private var withDays = false

    override fun whole(): View {
        val v = c.col {
            put(c.text("One file with your saved places, lists, treks and settings. Keep it somewhere safe, or take it to a new phone.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 8)
            if (s.hands.days.days().isNotEmpty()) put(c.toggle("recent", "With my timeline", "Everybody who has the file can then see where you were", withDays) { withDays = it }, MATCH)
            put(c.button(busy.ifEmpty { "Save a backup" }, "down") { save() }, MATCH, l = 16, r = 16, t = 10)
            put(c.button("Restore from a file", "folder", false) { restore() }, MATCH, l = 16, r = 16, t = 10)
            put(c.text("Your keys and the sign-in to OpenStreetMap are left out on purpose: you put them in again on a new phone. Offline maps and what the app has learnt from your trips are not in the file either. Restoring only adds: nothing you have now is removed, except that settings are taken from the file.", 14, l.ink3), MATCH, l = 20, r = 20, t = 14, b = 10)
            put(c.heading("From Google Maps"), MATCH, t = 10, b = 4)
            put(c.item("star", "Bring your saved places", "Lists and starred places, through Google Takeout") { s.go(TakeoutPage(s)) }, MATCH)
        }
        return scrolling(bar("Backup and import"), v)
    }

    private fun save() {
        if (busy.isNotEmpty()) return
        busy = "Packing…"; s.refresh(this)
        val d = s.hands.days.takeIf { withDays }
        Bg.run({ Backup.write(s.prefs, s.hands.treks, d).toByteArray() }) { r ->
            busy = ""; s.refresh(this)
            r.onSuccess { b -> s.hands.saveFile("naksha-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".json", b) { ok -> s.say(if (ok) "The backup is saved" else "The file could not be written") } }
            r.onFailure { s.say("The backup could not be made") }
        }
    }

    private fun restore() = s.hands.pickFile { _, t ->
        val f = Backup.look(t)
        if (f == null) { s.say("This is not a backup from Naksha"); return@pickFile }
        sure("Restore this backup?", "From ${SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(f.time))}: ${f.places} saved places, ${f.treks} treks" + (if (f.days > 0) ", ${f.days} days of your timeline" else "") + ". What you have now stays; settings are taken from the file.", "Restore") {
            Bg.run({ Backup.restore(f, s.prefs, s.hands.treks, s.hands.days) }) { r -> r.onSuccess { (p, k) -> s.say("Added $p places and $k treks"); s.hands.redraw() }; r.onFailure { s.say("The file is damaged") } }
        }
    }
}

/** Finds places that Google names without saying where they are. It goes on when you leave the page. */
object Bring {
    var total = 0; private set
    var done = 0; private set
    var added = 0; private set
    var missing: List<Takeout.Item> = emptyList(); private set
    var running = false; private set
    var changed: (() -> Unit)? = null
    @Volatile private var stop = false

    fun stop() { stop = true }
    fun begin(items: List<Takeout.Item>, s: Shell) {
        if (running) return
        val me = s.me
        val old = s.prefs.saved.mapTo(HashSet()) { it.name.lowercase() + "|" + it.list }
        val sure = items.filter { it.at != null }
        val rest = items.filter { it.at == null && it.name.lowercase() + "|" + it.list !in old }
        total = items.size; done = items.size - rest.size; missing = emptyList(); stop = false
        added = s.prefs.add(sure.map { Place(it.name, it.at!!, "", it.address, role = "star", list = it.list, note = it.note) })
        if (rest.isEmpty()) { changed?.invoke(); return }
        running = true
        Thread({
            val lost = ArrayList<Takeout.Item>()
            for (x in rest) {
                if (stop) { lost += x; continue }
                val t = System.currentTimeMillis()
                val p = try { find(x, me) } catch (e: java.io.IOException) { null }
                Bg.main.post { done++; if (p != null) added += s.prefs.add(listOf(p.copy(name = x.name, role = "star", list = x.list, note = x.note))); changed?.invoke() }
                if (p == null) lost += x
                // The search server is free for everybody: one question a second.
                val wait = t + pace - System.currentTimeMillis()
                if (wait > 0) Thread.sleep(wait)
            }
            Bg.main.post { missing = lost; running = false; done = total; changed?.invoke() }
        }, "bring").start()
    }
    internal var pace = 1100L

    fun find(x: Takeout.Item, me: LL?): Place? {
        val near = x.near ?: me ?: return null
        val reach = if (x.near != null) 7_000.0 else 40_000.0
        return Services.search(x.name, near, 13.0).filter { Geo.meters(it.at, near) < reach && Around.same(Place(x.name, it.at), Place(it.name, it.at)) }.minByOrNull { Geo.meters(it.at, near) }
    }
}

class TakeoutPage(s: Shell) : Page(s) {
    private var trouble = ""
    override fun whole(): View {
        val v = c.col {
            if (Bring.running || Bring.total > 0) {
                put(c.text(if (Bring.running) "${Bring.done} of ${Bring.total} places" else "Done: ${Bring.added} places are new", 22, l.ink, Kit.strong), MATCH, l = 20, r = 20, t = 6)
                if (Bring.running) { put(c.text("Google's lists name places without saying where they are, so each one is looked up on OpenStreetMap, one a second. You can leave this page.", 15, l.ink2), MATCH, l = 20, r = 20, t = 8, b = 10); put(c.button("Stop", null, false) { Bring.stop() }, MATCH, l = 16, r = 16) }
                else {
                    put(c.item("star", "Saved places", "Each list keeps its name") { s.go(SavedPage(s)) }, MATCH, t = 6)
                    if (Bring.missing.isNotEmpty()) {
                        put(c.heading(if (Bring.missing.size == 1) "1 was not found" else "${Bring.missing.size} were not found"), MATCH, t = 12, b = 4)
                        put(c.text("They are not on OpenStreetMap under this name. Tap one to search for it yourself and save it.", 14.5, l.ink2), MATCH, l = 20, r = 20, b = 6)
                        for (x in Bring.missing.take(100)) put(c.item("search", x.name, x.list) { x.near?.let { s.map.go(it, 13.0) }; s.go(SearchPage(s, x.name) { p -> s.prefs.add(listOf(p.copy(name = x.name, role = "star", list = x.list, note = x.note))); s.back(); s.say("Saved in ${x.list}") }) }, MATCH)
                    }
                }
                put(c.gapLine(16), t = 12, b = 8)
            }
            if (!Bring.running) {
                put(c.text("Google gives you your own lists as a file:", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 6)
                for ((i, t) in listOf("Open takeout.google.com and tap “Deselect all”.", "Tick “Saved” (your lists) and “Maps (your places)” (starred places). Then “Next step” and “Create export”.", "Google sends you a link. Download the zip file to this phone.", "Choose that zip here. A single list (.csv) works too.").withIndex())
                    put(c.row { gravity = android.view.Gravity.TOP; pad(20, 7); put(c.text("${i + 1}", 16, l.ink, Kit.strong), 24); put(c.text(t, 16, l.ink), weight = 1f) }, MATCH)
                put(c.item("web", "Open Google Takeout") { s.web("https://takeout.google.com/settings/takeout/custom/saved,local_actions") }, MATCH, t = 4)
                put(c.button("Choose the file", "folder") { s.hands.pickBytes { n, b -> read(n, b) } }, MATCH, l = 16, r = 16, t = 12)
                if (trouble.isNotEmpty()) put(c.text(trouble, 15, l.red), MATCH, l = 20, r = 20, t = 10)
            }
            put(c.text("The file is read on this phone. Only names without a position are sent to the search of OpenStreetMap. These places are for you: names and positions from Google must not be copied into OpenStreetMap, so the app never sends them there.", 14, l.ink3), MATCH, l = 20, r = 20, t = 14)
        }
        return scrolling(bar("From Google Maps"), v)
    }

    private fun read(n: String, b: ByteArray) {
        trouble = ""
        Bg.run({ Takeout.read(n, b) }) { r ->
            r.onSuccess { l -> if (l.isEmpty()) trouble = "There are no saved places in this file." else Bring.begin(l, s) }
            r.onFailure { trouble = if (it is IllegalArgumentException) "This is not a list of saved places from Google." else "This file cannot be read." }
            s.refresh(this)
        }
    }
    override fun shown() { Bring.changed = { if (s.page === this) s.refresh(this) }; s.refresh(this) }
    override fun gone() { Bring.changed = null }
}

/** The official fares of a region, and a way to put them right. */
class FarePage(s: Shell, private val a: Fares.Area?, private val meters: Double = 0.0) : Page(s) {
    override fun whole(): View {
        val v = c.col {
            if (a == null) {
                put(c.text("What a meter should show. Only official rates that could be confirmed are here, so some cities are missing.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 8)
                for (x in Fares.areas) put(c.item("rupee", x.name, x.rates.map { Fares.now(x, it) }.joinToString("  ·  ") { "${it.vehicle} ₹${n(it.first)} + ₹${n(it.per)}/km" }) { s.go(FarePage(s, x)) }, MATCH)
                return@col
            }
            put(c.text("Rate of ${a.since}." + if (a.note.isNotEmpty()) " " + a.note else "", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 8)
            for (r0 in a.rates) {
                val r = Fares.now(a, r0)
                put(c.heading(r.vehicle, c.link("Change") { change(r0, r) }), MATCH, t = 12, b = 4)
                fun line(x: String, y: String) = put(c.row { put(c.text(x, 16, l.ink2), weight = 1f); put(c.text(y, 16, l.ink, Kit.medium)) }, MATCH, l = 20, r = 20, t = 5, b = 5)
                line("First ${n(r.upTo)} km", "₹${n(r.first)}")
                r.second?.let { line("Up to ${n(it.first)} km", "₹${n(it.second)}") }
                line("Each further km", "₹${n(r.per)}")
                if (r.night > 0) line("Night, ${Hours.clock(r.from * 60)} to ${Hours.clock(r.to * 60)}", "+${r.night}%")
                for (km in listOf(3, 5, 10, 15)) line("$km km by day", "₹${r.price(km * 1000.0, 720)}")
                if (Fares.key(a, r0) in Fares.own) put(c.link("Back to the official rate") { keep(Fares.own - Fares.key(a, r0)) }, l = 10)
            }
            put(c.text("Waiting in traffic, luggage and tolls come on top. App cabs such as Ola, Uber and Rapido set their own prices.", 14, l.ink3), MATCH, l = 20, r = 20, t = 14)
            if (meters > 0) put(c.item("list", "Other cities") { s.go(FarePage(s, null)) }, MATCH, t = 8)
        }
        return scrolling(bar(a?.name ?: "Auto and taxi fares"), v)
    }
    private fun n(x: Double) = if (x == Math.floor(x)) x.toInt().toString() else "%.2f".format(Locale.US, x).trimEnd('0')
    private fun keep(m: Map<String, Triple<Double, Double, Double>>) { Fares.own = m; s.prefs.put("fares", Fares.text(m)); s.refresh(this) }
    private fun change(r0: Fares.Rate, r: Fares.Rate) = s.askText("${r.vehicle}: first fare, km it covers, ₹ per km", "27, 1.5, 18.22", "${n(r.first)}, ${n(r.upTo)}, ${n(r.per)}") { t ->
        val x = t.split(',', ' ', ';').filter { it.isNotBlank() }.mapNotNull { it.trim().toDoubleOrNull() }
        if (x.size != 3 || x[0] !in 5.0..1000.0 || x[1] !in 0.0..20.0 || x[2] !in 1.0..200.0) s.say("Write three numbers, like 27, 1.5, 18.22") else keep(Fares.own + (Fares.key(a!!, r0) to Triple(x[0], x[1], x[2])))
    }
}
