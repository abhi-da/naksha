package app.naksha.ui

import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.HttpError
import app.naksha.net.Osm

/** Correct a place or add a missing one, for everybody who uses OpenStreetMap. */
class FixPage(s: Shell, private val p: Place, first: String = "") : Page(s) {
    private val new = p.osm.isEmpty()
    private var kind = first
    private var own = ""                                              // your own words, if no kind fits
    private var at = p.at
    private val was = mapOf("name" to if (new) "" else p.name, "name:hi" to (p.tags["name:hi"] ?: ""), "opening_hours" to (p.tags["opening_hours"] ?: ""), "phone" to (p.tags["phone"] ?: p.tags["contact:phone"] ?: ""), "website" to (p.tags["website"] ?: p.tags["contact:website"] ?: ""))
    private val now = HashMap(was)
    private var words = ""
    private var busy = false
    private var done = ""
    private var checked = false
    private var moved = !app.naksha.net.Villages.from(p)            // the spot of another list is neither exact nor ours to give away
    private val sort get() = Sorts.of(kind)

    private fun signed() = s.prefs.key("osm_token").isNotEmpty()

    override fun whole(): View {
        val v = c.col {
            if (done.isNotEmpty()) {
                put(c.text("Thank you. It is sent.", 22, l.ink, Kit.strong), MATCH, l = 20, r = 20, t = 6)
                put(c.text(if (done.contains("/note/")) "Local mappers will read your note and change the map." else "The change is in OpenStreetMap now. It can take a few days until the map tiles and the search in this app show it.", 16, l.ink2), MATCH, l = 20, r = 20, t = 10, b = 16)
                put(c.item("web", "See it on OpenStreetMap") { s.web(done) }, MATCH)
                if (new) put(c.item("plus", "Add another place", "Close to this one") { s.swap(FixPage(s, Place("Dropped pin", at, "pin"))) }, MATCH)
                return@col
            }
            val rule = "Enter only what you know or have seen yourself, and do not copy from Google Maps."
            if (signed()) put(c.text("Your change goes straight into OpenStreetMap as ${s.prefs.key("osm_user").ifEmpty { "you" }}. $rule", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 6)
            else {
                put(c.text("Without an account your correction goes to OpenStreetMap as a public note, and a local mapper puts it on the map. $rule", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 4)
                put(c.item("user", "Edit the map yourself", "Sign in with an OpenStreetMap account") { s.go(OsmPage(s)) }, MATCH)
            }
            val settled = sort?.settled == true
            if (new) {
                val far = s.me?.let { Geo.meters(it, at) }
                put(c.item("pin", if (!moved) "Show where it is" else if (far == null) "The pin: %.5f, %.5f".format(java.util.Locale.US, at.lat, at.lon) else if (far < 150) "The pin is where you are now" else "The pin is ${Fmt.distance(far)} from you", if (!moved) "The spot from GeoNames is only rough. Tap, and put the pin where you know it is" else if (settled) "It belongs in the middle of the ${if (kind == "Village") "village" else "place"}. Tap to move it" else "Tap to move it") { move() }, MATCH, t = 4)
                put(c.heading("What is here?"), MATCH, t = 12, b = 10)
                val quick = (listOf(kind) + s.prefs.text("kinds").split("|") + Sorts.first).filter { Sorts.of(it) != null }.distinct().take(9)
                put(c.chips { if (own.isNotEmpty()) put(c.chip(own, null, true) { own = ""; s.refresh(this@FixPage) }, r = 8); for (k in quick) put(c.chip(k, null, k == kind) { kind = if (kind == k) "" else k; own = ""; s.refresh(this@FixPage) }, r = 8) }, MATCH, b = 4)
                put(c.item("list", "All kinds, or in your own words", "${Sorts.all.size} kinds: shops, health, nature…") { s.go(KindPage(s) { k, o -> kind = k; own = o; s.back() }) }, MATCH)
            }
            input("Name", "name", if (settled) "As the people there write it" else "As on the sign", InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            if (settled || !new && p.tags.containsKey("place") || now["name:hi"]!!.isNotEmpty()) input("Name in Hindi, if you know it", "name:hi", "हिन्दी में", 0)
            if (!settled && sort?.plain != true) {
                input("Opening hours", "opening_hours", "Mo-Sa 10:00-21:00; Su off", 0)
                input("Phone", "phone", "+91 22 2840 0919", InputType.TYPE_CLASS_PHONE)
                input("Website", "website", "https://", InputType.TYPE_TEXT_VARIATION_URI)
            }
            put(c.heading(if (new) "Anything else" else "Something else is wrong"), MATCH, t = 18, b = 8)
            put(field(words, if (new) "Words here go as a note for a mapper" else "Closed for good, wrong place, a new speed breaker…", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { words = it }, MATCH, 52, l = 16, r = 16)
            put(c.button(if (busy) "Sending…" else if (direct()) "Put it on the map" else "Send the note", "send") { send() }, MATCH, l = 16, r = 16, t = 20)
        }
        return scrolling(bar(if (new) "Add a place" else "Correct ${p.name.ifEmpty { Kinds.name(p.kind).ifEmpty { "this place" }.lowercase() }}"), v)
    }

    private fun move() { s.go(PointPage(s) { x -> at = x.at; moved = true; checked = false; s.back() }.also { s.map.go(at, maxOf(s.map.zoom, 15.0), false) }) }

    /** Words for a mapper to read always go as a note, and so does a kind the map has no word for. */
    private fun direct() = signed() && words.isBlank() && own.isEmpty()

    private fun LinearLayout.input(title: String, key: String, hint: String, type: Int) { put(c.heading(title), MATCH, t = 14, b = 8); put(field(now[key] ?: "", hint, type) { now[key] = it.trim() }, MATCH, 52, l = 16, r = 16) }
    private fun field(text: String, hint: String, type: Int, f: (String) -> Unit) = EditText(c).apply {
        background = shape(l.fill, 16); setText(text); this.hint = hint; textSize = 17f; typeface = Kit.medium; setTextColor(l.ink); setHintTextColor(l.ink3); pad(16, 0); isSingleLine = true
        inputType = if (type == InputType.TYPE_CLASS_PHONE) type else InputType.TYPE_CLASS_TEXT or type
        addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable) = f(e.toString())
            override fun beforeTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
        })
    }

    private fun send() {
        if (busy) return
        val change = now.filter { (k, v) -> v != was[k] }
        val bad = Osm.problem(change.filterValues { it.isNotEmpty() })
        when {
            bad != null -> { s.say(bad); return }
            new && kind.isEmpty() && own.isEmpty() && words.isBlank() -> { s.say("Choose what is here, or describe it"); return }
            new && !moved -> { s.say("First show where it is"); return }
            new && sort?.settled == true && now["name"].isNullOrBlank() -> { s.say("A ${kind.lowercase()} needs its name"); return }
            !new && change.isEmpty() && words.isBlank() -> { s.say("Nothing has been changed yet"); return }
            !new && change["name"]?.isEmpty() == true -> { s.say("A place needs its name"); return }
        }
        if (new && !checked) { check(); return }
        busy = true
        s.refresh(this)
        val token = s.prefs.key("osm_token")
        val text = listOf(if (new) "Missing here" + (if (own.isNotEmpty()) ": $own" else if (kind.isNotEmpty()) ": $kind" else "") else "${p.name} (${p.osm.replace("N", "node ").replace("W", "way ").replace("R", "relation ")})", change.entries.joinToString("\n") { (k, v) -> k.replace("name:hi", "name in Hindi").replace('_', ' ').replaceFirstChar { it.uppercase() } + ": " + v.ifEmpty { "remove" } }, words.trim(), "Sent from the Naksha app").filter { it.isNotEmpty() }.joinToString("\n")
        val straight = direct()
        Bg.run({
            if (!straight) Osm.SITE + "/note/" + Osm.note(if (new) at else p.at, text, token)
            else if (new) Osm.add(at, Sorts.of(kind)!!.map + change.filterValues { it.isNotEmpty() }, token)
            else Osm.change(p.osm, change, p.name, token)
        }) { r ->
            busy = false
            r.onSuccess { done = it; if (kind.isNotEmpty()) s.prefs.put("kinds", (listOf(kind) + s.prefs.text("kinds").split("|")).filter { k -> k.isNotEmpty() }.distinct().take(4).joinToString("|")); Gave.add(s, (if (new) "Added " else "Corrected ") + (change["name"] ?: p.name.takeIf { !new } ?: own.ifEmpty { kind.ifEmpty { "a place" } }.lowercase()), it) }
            r.onFailure { e -> s.say(if (e is HttpError && e.code == 401) "OpenStreetMap wants you to sign in again" else if (e is HttpError && e.code == 409) "Somebody changed this place just now. Open it again and retry" else if (e is HttpError && e.code == 403) "OpenStreetMap does not take notes without an account from here. Sign in first" else s.problem(e)) }
            s.refresh(this)
        }
    }

    /** Before something is added: is it there already, and is the pin where it should be? */
    private fun check() {
        val name = now["name"].orEmpty()
        val settled = sort?.settled == true
        fun near() {
            val far = s.me?.let { Geo.meters(it, at) }
            if (settled && far != null && far < 100) sure("Is this the right spot?", "The pin is exactly where you are now. A ${kind.lowercase()} gets its pin in the middle of the place.", "Yes, put it here") { checked = true; send() }
            else { checked = true; send() }
        }
        if (name.isEmpty()) { near(); return }
        busy = true; s.refresh(this)
        val reach = if (settled) 4000.0 else 250.0
        Bg.run({ app.naksha.net.Services.search(name, at, 15.0).firstOrNull { Geo.meters(it.at, at) < reach && (app.naksha.net.Around.same(Place(name, it.at), Place(it.name, it.at)) || app.naksha.net.Villages.key(it.name) == app.naksha.net.Villages.key(name)) } }) { r ->
            busy = false; s.refresh(this)
            val x = r.getOrNull()
            if (x == null) near()
            else android.app.AlertDialog.Builder(c, dialogTheme()).setTitle("Already on the map?").setMessage("${x.name} (${Kinds.name(x.kind).lowercase()}) is ${Fmt.distance(Geo.meters(x.at, at))} from your pin.").setNegativeButton("Show it") { _, _ -> s.openPlace(x) }.setPositiveButton("It is another place") { _, _ -> near() }.show()
        }
    }
}

/** What you gave, kept on this phone. */
object Gave {
    class One(val time: Long, val text: String, val url: String)
    fun all(s: Shell): List<One> = try { org.json.JSONArray(s.prefs.text("gave", "[]")).let { a -> (0 until a.length()).map { a.getJSONArray(it) }.map { One(it.getLong(0), it.getString(1), it.getString(2)) } } } catch (e: org.json.JSONException) { emptyList() }
    fun add(s: Shell, text: String, url: String) = s.prefs.put("gave", org.json.JSONArray((listOf(One(System.currentTimeMillis(), text, url)) + all(s)).take(200).map { org.json.JSONArray(listOf(it.time, it.text, it.url)) }).toString())
}

/** Every kind of place, with a search field. What is not there can be said in your own words. */
class KindPage(s: Shell, private val chosen: (kind: String, own: String) -> Unit) : Page(s) {
    private lateinit var list: LinearLayout
    private var q = ""
    override fun whole(): View {
        list = c.col()
        val f = EditText(c).apply {
            background = shape(l.fill, 16); setText(q); hint = "Search: tola, chakki, temple…"; textSize = 17f; typeface = Kit.medium; setTextColor(l.ink); setHintTextColor(l.ink3); pad(16, 0); isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable) { q = e.toString().trim(); fill() }
                override fun beforeTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
            })
        }
        fill()
        return scrolling(c.col { put(bar("What is here?"), MATCH); put(f, MATCH, 52, l = 16, r = 16, b = 8) }, list)
    }

    private fun fill() {
        list.removeAllViews()
        val v = Sorts.find(q)
        for ((g, x) in if (q.isEmpty()) v.groupBy { it.group }.toList() else listOf("" to v)) {
            if (g.isNotEmpty()) list.put(c.heading(g), MATCH, t = 14, b = 2)
            for (k in x) list.put(c.item(null, k.label, k.words.split(' ').filter { it.isNotEmpty() }.take(3).joinToString(", ").ifEmpty { null }) { chosen(k.label, "") }, MATCH)
        }
        if (q.length > 1) list.put(c.item("edit", "“$q”, in my own words", "Goes as a note. A mapper finds the right kind for it") { chosen("", q.take(60)) }, MATCH, t = 6)
        else list.put(c.text("Not in the list? Type it above, in your own words.", 14.5, l.ink3), MATCH, l = 20, r = 20, t = 14)
    }
}

/** Everything you can do for the map, in one place. */
class ContributePage(s: Shell) : Page(s) {
    override val start = 1
    private var mine: Pair<Int, Int>? = null
    private var asked = false

    override fun head() = c.col {
        put(tabs(2) { if (it == 0) s.home() else if (it == 1) s.swap(ThingsPage(s, s.me ?: s.map.center)) }, MATCH, l = 16, r = 16)
        put(c.row {
            gravity = android.view.Gravity.TOP
            fun act(icon: String, t: String, f: () -> Unit) = put(c.col { gravity = android.view.Gravity.CENTER_HORIZONTAL; pad(2, 8); put(c.icon(icon, 25).apply { background = shape(l.fill, 18) }, 60, 52); put(c.text(t, 14, l.ink, Kit.medium, 2).apply { gravity = android.view.Gravity.CENTER }, t = 7); background = touch(null, 16); tap(t, f) }, 0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            act("plus", "Add place") { s.go(PointPage(s) { p -> s.swap(FixPage(s, Place("Dropped pin", p.at, "pin"))) }) }
            act("city", "Add village") { s.go(PointPage(s) { p -> s.swap(FixPage(s, Place("Dropped pin", p.at, "pin"), "Village")) }) }
            act("edit", "Correct place") { s.go(SearchPage(s, "", "Which place is wrong?") { p -> if (p.osm.isEmpty()) s.swap(FixPage(s, Place("Dropped pin", p.at, "pin"))) else correct(p) }) }
            act("warn", "Report") { s.go(PointPage(s) { p -> s.swap(ReportPage(s, p.at)) }) }
        }, MATCH, l = 8, r = 8, t = 10)
    }

    /** What the map knows has to be read first, or a change could be made blindly. */
    private fun correct(p: Place) { s.say("Reading what is on the map…"); Bg.run({ app.naksha.net.Services.details(p) }) { r -> r.onSuccess { s.swap(FixPage(s, it)) }; r.onFailure { s.say(s.problem(it)) } } }

    override fun body() = c.col {
        val gave = Gave.all(s)
        val signed = s.prefs.key("osm_token").isNotEmpty()
        val n = maxOf(mine?.first ?: 0, gave.size)
        put(c.col {
            background = shape(l.fill, 18); pad(16)
            put(c.text(s.prefs.key("osm_user").ifEmpty { "Your contributions" }, 18, l.ink, Kit.strong, 1))
            val next = listOf(1, 5, 10, 25, 50, 100, 250, 500, 1000, 5000).firstOrNull { it > n } ?: (n + 1000)
            put(c.text(if (n == 0) "Your first one is the hardest. Add a shop you know." else "$n ${if (n == 1) "change" else "changes"} to the map" + (mine?.second?.takeIf { it > 0 }?.let { ", $it traces" } ?: ""), 15.5, l.ink2), t = 4)
            put(c.row { background = shape(l.line, 4); put(View(c).apply { background = shape(l.green, 4) }, 0, 8, n.toFloat().coerceAtLeast(.01f)); put(View(c), 0, 8, (next - n).toFloat()) }, MATCH, 8, t = 12)
            put(c.text("Next: $next", 13.5, l.ink2), t = 6)
        }, MATCH, l = 16, r = 16, t = 6, b = 8)
        if (!signed) put(c.item("user", "Sign in to OpenStreetMap", "Then your changes appear at once, under your name") { s.go(OsmPage(s)) }, MATCH)
        put(c.heading("Easy ones near you"), MATCH, t = 10, b = 4)
        put(c.item("clock", "Missing names and hours", "Look at the sign, type it in") { s.go(HelpPage(s)) }, MATCH)
        put(c.item("shop", "Shops that may be missing", "Go and look whether they are there") { s.go(HelpPage(s, 1)) }, MATCH)
        put(c.item("note", "Questions from other mappers") { s.go(HelpPage(s, 2)) }, MATCH)
        put(c.item("record", "Give a trek", "A path you walked, for everybody") { s.go(TreksPage(s, "mine")) }, MATCH)
        if (gave.isNotEmpty()) { put(c.heading("What you gave"), MATCH, t = 12, b = 4); for (x in gave.take(20)) put(c.item("check", x.text, java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(x.time))) { s.web(x.url) }, MATCH) }
        if (signed && s.prefs.key("osm_user").isNotEmpty()) put(c.item("web", "All your changes", "On openstreetmap.org") { s.web(Osm.SITE + "/user/" + android.net.Uri.encode(s.prefs.key("osm_user")) + "/history") }, MATCH)
        put(c.text("Everything you add belongs to OpenStreetMap and helps every app that uses it. It is public, with your user name.", 13.5, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null); s.map.pins(emptyList(), null)
        val t = s.prefs.key("osm_token")
        if (t.isNotEmpty() && !asked) { asked = true; Bg.run({ Osm.mine(t) }) { r -> r.getOrNull()?.let { mine = it; s.refresh(this) } } } else s.refresh(this)
    }
}

/** Something on the map is wrong, told in your own words. */
class ReportPage(s: Shell, private val at: LL) : Page(s) {
    private var what = ""
    private var words = ""
    private var busy = false
    private var done = ""
    override fun whole(): View = scrolling(bar("Report a problem"), c.col {
        if (done.isNotEmpty()) { put(c.text("Thank you. It is sent.", 22, l.ink, Kit.strong), MATCH, l = 20, r = 20, t = 6); put(c.item("web", "See it on OpenStreetMap") { s.web(done) }, MATCH, t = 10); return@col }
        put(c.text("A public note at this spot. Mappers read it and put the map right.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
        for (r in listOf("Road is missing", "Road is closed", "One-way is wrong", "New speed breaker", "Wrong name", "Place has closed", "Path is blocked", "Something else").chunked(4)) put(c.chips { for (k in r) put(c.chip(k, null, k == what) { what = if (what == k) "" else k; s.refresh(this@ReportPage) }, r = 8) }, MATCH, b = 8)
        put(c.heading("Tell more"), MATCH, t = 10, b = 8)
        put(EditText(c).apply { background = shape(l.fill, 16); setText(words); hint = "Since when, how far, what is right"; textSize = 17f; typeface = Kit.medium; setTextColor(l.ink); setHintTextColor(l.ink3); pad(16, 12); minLines = 3; gravity = android.view.Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : android.text.TextWatcher { override fun afterTextChanged(e: android.text.Editable) { words = e.toString() }; override fun beforeTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {} }) }, MATCH, l = 16, r = 16)
        put(c.button(if (busy) "Sending…" else "Send the note", "send") { send() }, MATCH, l = 16, r = 16, t = 20)
    })
    private fun send() {
        if (busy) return
        if (what.isEmpty() && words.isBlank() || what == "Something else" && words.isBlank()) { s.say("Say what is wrong"); return }
        busy = true; s.refresh(this)
        val token = s.prefs.key("osm_token")
        Bg.run({ Osm.SITE + "/note/" + Osm.note(at, listOf(what.takeIf { it != "Something else" } ?: "", words.trim(), "Sent from the Naksha app").filter { it.isNotEmpty() }.joinToString("\n"), token) }) { r ->
            busy = false
            r.onSuccess { done = it; Gave.add(s, "Reported: " + what.ifEmpty { words.take(40) }.replaceFirstChar { c -> c.lowercase() }, it) }
            r.onFailure { e -> s.say(if (e is HttpError && e.code in listOf(401, 403)) "OpenStreetMap wants you to sign in first" else s.problem(e)) }
            s.refresh(this)
        }
    }
}

/** The list of Indian villages, for those that OpenStreetMap misses. */
class VillagePage(s: Shell) : Page(s) {
    private var trouble = ""
    private val v get() = s.hands.villages
    override fun whole(): View = scrolling(bar("Villages of India"), c.col {
        put(c.text("OpenStreetMap misses many Indian villages. GeoNames, a free list, has a lot of them. With it on the phone, search finds them even if you spell the name a little differently, and without a connection.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
        if (v.busy) put(c.text(if (v.done < app.naksha.net.Villages.BYTES * .97) "${v.done / 1_000_000} of about 15 MB" else "Sorting…", 20, l.ink, Kit.strong), MATCH, l = 20, r = 20, t = 6, b = 10)
        else if (v.here) { put(c.item("check", "The list is on this phone", "${v.size / 1_000_000} MB. Used in every search"), MATCH); put(c.button("Get the newest list", "down", false) { get() }, MATCH, l = 16, r = 16, t = 10); put(c.item("trash", "Delete the list") { v.drop(); s.refresh(this@VillagePage) }, MATCH, t = 6) }
        else put(c.button("Get the list, about 15 MB", "down") { get() }, MATCH, l = 16, r = 16, t = 6)
        if (trouble.isNotEmpty()) put(c.text(trouble, 15, l.red), MATCH, l = 20, r = 20, t = 10)
        put(c.text("Spots in it can be a kilometre or more off, and some villages are missing there too. If you know a village, put it on OpenStreetMap yourself: Contribute, Add village.", 14, l.ink3), MATCH, l = 20, r = 20, t = 14)
    })
    override fun shown() { super.shown(); if (v.busy) look() }
    private fun look() = every(700) { if (v.busy) s.refresh(this) }
    private fun get() { trouble = ""; if (v.busy) return; Bg.run({ v.fetch() }) { r -> r.onFailure { trouble = s.problem(it) }; if (r.isSuccess) s.say("The villages are here. Search again"); if (s.page === this) s.refresh(this) }; look() }
}

/** Your OpenStreetMap account. */
class OsmPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val v = c.col {
            if (s.prefs.key("osm_token").isNotEmpty()) {
                put(c.item("user", s.prefs.key("osm_user").ifEmpty { "Signed in" }, "Corrections go straight into the map") { s.web(Osm.SITE + "/user/" + s.prefs.key("osm_user")) }, MATCH)
                put(c.button("Sign out", null, false) { s.hands.signOut(); s.refresh(this@OsmPage) }, MATCH, l = 16, r = 16, t = 12)
                return@col
            }
            if (Osm.CLIENT.isNotEmpty()) {
                put(c.text("OpenStreetMap is the free map that everybody makes together. With an account, what you add appears under your name. The account is free.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 8)
                put(c.button("Sign in", "user") { s.hands.signIn(Osm.CLIENT) }, MATCH, l = 16, r = 16, t = 14)
                put(c.item("plus", "Make a free account", "On openstreetmap.org") { s.web(Osm.SITE + "/user/new") }, MATCH, t = 8)
                put(c.text("You type your password on openstreetmap.org. This app never sees it.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
                return@col
            }
            put(c.text("OpenStreetMap wants every app that edits the map to be registered. You do this once, on their site, with your own account:", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 8)
            for ((i, t) in listOf("Make a free account on openstreetmap.org, if you have none.", "Open the page for new apps below. Name: Naksha. Redirect address: ${Osm.BACK}. Take the tick away from “Confidential”. Tick: read user preferences, modify the map, modify notes, upload GPS traces.", "Copy the Client ID it shows, and put it in here.").withIndex())
                put(c.row { gravity = android.view.Gravity.TOP; pad(20, 8); put(c.text("${i + 1}", 16, l.ink, Kit.strong), 24); put(c.text(t, 16, l.ink), weight = 1f) }, MATCH)
            put(c.item("copy", "Copy the redirect address", Osm.BACK) { s.copy(Osm.BACK, "Address") }, MATCH, t = 6)
            put(c.item("web", "Open the page for new apps") { s.web(Osm.SITE + "/oauth2/applications/new") }, MATCH)
            put(c.item("key", "Client ID", s.prefs.key("osm_client").ifEmpty { "Not set" }) { s.askText("Client ID", "Paste it here", s.prefs.key("osm_client")) { s.prefs.key("osm_client", it.trim()); s.refresh(this@OsmPage) } }, MATCH)
            put(c.button("Sign in", "user") { val k = s.prefs.key("osm_client"); if (k.length < 10) s.say("Put the Client ID in first") else s.hands.signIn(k) }, MATCH, l = 16, r = 16, t = 14)
            put(c.text("You type your password on openstreetmap.org. This app never sees it.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
        }
        return scrolling(bar("OpenStreetMap account"), v)
    }
}

/** Live traffic from TomTom, with your own free key. */
class TrafficPage(s: Shell) : Page(s) {
    override fun whole(): View {
        val v = c.col {
            put(c.text("TomTom shows live traffic for India, and its free plan is enough for one person. It needs a key of your own.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
            put(c.item("web", "Get a free key", "developer.tomtom.com") { s.web("https://developer.tomtom.com/user/register") }, MATCH)
            val k = s.prefs.key("tomtom")
            put(c.item("key", "Your key", if (k.isEmpty()) "Not set" else "•••• " + k.takeLast(4)) { s.askText("TomTom key", "Paste it here", k) { s.prefs.key("tomtom", it.trim()); s.prefs.flag("traffic", true, true); s.applyLook(); s.refresh(this@TrafficPage) } }, MATCH)
            if (k.isNotEmpty()) put(c.toggle("traffic", "Show traffic on the map", null, s.prefs.flag("traffic", true)) { s.prefs.flag("traffic", true, it); s.applyLook() }, MATCH)
            put(c.text("Green roads are free, orange is slow, red is a jam. Route times in Naksha do not use it. The key stays on this phone. While traffic is on, TomTom sees which part of the map you look at.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
        }
        return scrolling(bar("Live traffic"), v)
    }
}
