package app.naksha.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.view.Gravity
import android.view.View
import app.naksha.core.*
import app.naksha.store.Treks
import app.naksha.net.*
import app.naksha.store.Cover
import org.json.JSONObject
import java.util.Calendar

/** A page about the hills: the map under it shows the relief. */
abstract class HillPage(s: Shell) : Page(s) { override val hills = true }

private fun figures(m: Double, up: Double) = Fmt.distance(m) + (if (up > 0) "  ·  ${up.toInt()} m up" else "")
fun treksKey(p: LL) = "treks:%.1f:%.1f".format(java.util.Locale.US, Math.floor(p.lat * 5) / 5, Math.floor(p.lon * 5) / 5)

/** Trails, forts and peaks around the middle of the map, and your own treks. */
class TreksPage(s: Shell, private var tab: String = "near") : HillPage(s) {
    override val start = 1
    private var at = s.me ?: s.map.center
    private var found: Trails.Found? = null
    private var trouble = ""
    private var old = false
    private var wide = false
    private var all = false
    private var job: Bg.Job? = null
    private var mine: List<Treks.Entry>? = null

    override fun head() = c.col {
        put(c.row {
            put(c.text("Treks", 25, l.ink, Kit.strong, 1), weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40)
        }, MATCH, l = 20, r = 16)
        put(c.chips {
            put(c.chip("Trails", "climb", tab == "near") { tab = "near"; load(); show(true) }, r = 8)
            put(c.chip("My treks", "whole", tab == "mine") { tab = "mine"; load(); show(true) }, r = 8)
            if (tab == "near") put(c.chip("Search this area", "search") { at = s.map.center; found = null; load(true) }, r = 8)
        }, MATCH, t = 14)
    }

    override fun body() = c.col {
        if (tab == "mine") {
            put(c.item("record", "Record a trek", "Works with the screen off and without internet") { s.record("Trek", null) }, MATCH)
            put(c.item("folder", "Open a GPX file", "From another app, a website or a friend") { s.hands.pickFile { n, t -> s.openGpx(n, t) } }, MATCH, b = 6)
            val v = mine ?: return@col
            for ((own, g) in v.groupBy { it.own }.toSortedMap(compareByDescending { it })) {
                put(c.heading(if (own) "Recorded" else "Saved for later"), MATCH, t = 12, b = 4)
                for (e in g) put(c.item(if (own) "walk" else "climb", e.name, figures(e.meters, e.up) + "  ·  " + day(e.time) + (if (e.given.isNotEmpty()) "  ·  shared with OpenStreetMap" else "")) { open(e) }, MATCH)
            }
            return@col
        }
        val f = found
        if (f == null) { put(c.text(trouble.ifEmpty { "Looking for trails…" }, 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14); if (trouble.isNotEmpty()) put(c.link("Try again") { load(true) }, l = 10); return@col }
        val t = f.trails.sortedBy { it.meters(at) }
        if (t.isEmpty() && f.tops.isEmpty()) put(c.text("No trail is on the map within about 50 km. Move the map to the hills and tap “Search this area”.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14, b = 14)
        if (t.isNotEmpty()) put(c.heading("Trails"), MATCH, t = 6, b = 4)
        for (h in t.take(if (all) 200 else 10)) {
            val far = h.across > 60_000
            put(c.item("climb", h.name, listOfNotNull(if (h.across > 300) (if (far) "Long trail, " else "") + "about ${Fmt.distance(h.across)} across" else null, h.tags["operator"]?.ifEmpty { null }).joinToString("  ·  ").ifEmpty { "Trail" }, c.text(h.meters(at).let { if (it < 100) "here" else Fmt.distance(it) }, 14.5, l.ink2)) { s.go(TrailPage(s, h)) }, MATCH)
        }
        if (!all && t.size > 10) put(c.link("All ${t.size} trails") { all = true; s.refresh(this@TreksPage) }, l = 6)
        val tops = f.tops.sortedBy { Geo.meters(it.at, at) }
        if (tops.isNotEmpty()) put(c.heading("Forts and peaks"), MATCH, t = 14, b = 4)
        for (p in tops.take(if (all) 100 else 12)) put(c.item(if (p.kind == "fort") "castle" else "climb", p.name, listOf(if (p.kind == "fort") "Fort" else "Peak", p.address).filter { it.isNotEmpty() }.joinToString("  ·  "), c.text(Fmt.distance(Geo.meters(p.at, at)), 14.5, l.ink2)) { s.go(TopPage(s, p)) }, MATCH)
        put(c.text((if (old) "Shown from an earlier search. " else "") + "Trails: OpenStreetMap, drawn by volunteers. Anyone can add a missing one: record it and share it.", 13.5, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }

    private fun day(t: Long) = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(t))
    private fun open(e: Treks.Entry) { Bg.run({ s.hands.treks.open(e) }) { r -> r.getOrNull()?.let { s.go(TrailPage(s, it, e)) } ?: s.say("This file cannot be read") } }

    private fun show(fit: Boolean) {
        s.refresh(this)
        s.map.trail(emptyList(), emptyList())
        val f = found
        if (tab != "near" || f == null) { s.map.pins(emptyList(), null); return }
        s.map.pins(f.trails.map { Place(it.name, it.at, "trail", osm = it.ids[0]) } + f.tops, null)
        if (fit) (f.trails.sortedBy { it.meters(at) }.take(6).map { it.at } + f.tops.sortedBy { Geo.meters(it.at, at) }.take(4).map { it.at }).let { if (it.isNotEmpty()) s.map.fit(it) }
    }

    private fun load(fresh: Boolean = false) {
        if (tab == "mine") { Bg.run({ s.hands.treks.all() }) { r -> mine = r.getOrDefault(emptyList()); s.refresh(this) }; return }
        if (found != null && !fresh) return
        trouble = ""
        s.refresh(this)
        val p = at
        job?.cancel()
        job = Bg.run({
            val k = treksKey(p)
            val kept = s.tiles.keep(k)?.let { String(it) }
            val age = kept?.substringBefore('\n')?.toLongOrNull()?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            fun again() = Trails.Found.of(kept!!.substringAfter('\n'))
            if (age < 7 * 86_400_000L && !fresh) again() to false
            else try {
                var f = Trails.around(Box(p.lat - .2, p.lon - .2, p.lat + .2, p.lon + .2))
                // A city has none; its hills are further out.
                if (f.trails.count { it.across > 1500 } + f.tops.size < 8) f = Trails.around(Box(p.lat - .5, p.lon - .5, p.lat + .5, p.lon + .5))
                s.tiles.keep(k, (System.currentTimeMillis().toString() + "\n" + f.json()).toByteArray())
                f to false
            } catch (e: java.io.IOException) { if (kept != null) again() to true else throw e }
        }) { r ->
            r.onSuccess { (f, o) -> found = f; old = o; if (s.page === this) show(true) }
            r.onFailure { trouble = s.problem(it); s.refresh(this) }
        }
    }

    override fun shown() { s.map.routes(emptyList(), 0, null, null); load(); show(found != null) }
    override fun gone() { s.map.pins(emptyList(), null) }
    override fun tapped(at: LL, place: Place?, route: Int) {
        if (place == null) return
        val h = found?.trails?.firstOrNull { it.ids[0] == place.osm && it.name == place.name }
        if (h != null) s.go(TrailPage(s, h)) else found?.tops?.firstOrNull { it.name == place.name && Geo.meters(it.at, place.at) < 20 }?.let { s.go(TopPage(s, it)) }
    }
}

/** One trail: how long, how high, how it climbs. Then walk it, keep it, share it. */
@SuppressLint("SetTextI18n")
class TrailPage(s: Shell, private val title: String) : HillPage(s) {
    override val start = 1
    private var hit: Trails.Hit? = null
    private var entry: Treks.Entry? = null
    private var t: Trail? = null
    private var stages: List<Trails.Hit> = emptyList()
    private var heights: List<Double> = emptyList()
    private var trouble = ""
    private var saving = ""
    private var river: Water.Rise? = null
    private var dangers = false
    private fun bad() = t?.let { Warnings.along(s.alerts, it.line, System.currentTimeMillis(), System.currentTimeMillis() + 86_400_000) } ?: emptyList()
    private fun look() { val x = t ?: return; if (dangers || x.line.isEmpty()) return; dangers = true; s.freshAlerts { s.refresh(this) }; val m = x.line[x.line.size / 2]; if (entry?.own != true) Bg.run({ Water.river(m) }) { r -> r.getOrNull()?.let { river = it; s.refresh(this) } } }
    private var notice = ""

    constructor(s: Shell, h: Trails.Hit) : this(s, h.name) { hit = h }
    constructor(s: Shell, t: Trail, e: Treks.Entry? = null, note: String = "") : this(s, t.name) { this.t = t; entry = e; notice = note; heights = if (t.heights.size > 2) t.heights else emptyList() }

    private fun up() = Trail.climb(heights)
    private fun down() = Trail.climb(heights.reversed())

    override fun head() = c.col {
        put(c.row {
            gravity = Gravity.TOP
            put(c.col {
                put(c.text(title, 23, l.ink, Kit.strong, 3))
                val x = t
                put(c.text(if (x != null && x.lines.isNotEmpty()) figures(x.meters, up()) + "  ·  " + "about " + Fmt.duration(Trail.seconds(x.meters, up())) else if (stages.isNotEmpty()) "${stages.size} stages" else trouble.ifEmpty { "Fetching the trail…" }, 16, l.ink2, lines = 2), t = 5)
            }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 8)
        }, MATCH, l = 20, r = 16)
        val x = t
        if (x != null && x.lines.isNotEmpty()) put(c.row {
            put(c.button("Start", "walk") { s.record(title, x.with(emptyList())) }, 0, 52, 1f)
            put(c.button("Get there", "go", false) { s.go(RoutePage(s, Place("Start of $title", x.line.first(), "trail"))) }, 0, 52, 1f, l = 8)
            put(c.round("share", "Share as a GPX file") { share(x) }, 52, 52, l = 8)
        }, MATCH, l = 16, r = 16, t = 14)
        else if (trouble.isNotEmpty()) put(c.link("Try again") { load() }, l = 10)
    }

    override fun body() = c.col {
        val x = t ?: return@col
        val e = entry
        warnings(s, bad(), " on this trail")
        river?.let { put(c.item("warn", "Rivers here may rise", riverText(it), tint = l.amber), MATCH) }
        if (notice.isNotEmpty()) put(c.text(notice, 16, l.ink, Kit.medium), MATCH, l = 20, r = 20, b = 8)
        if (heights.size > 2) {
            put(c.heading("${Trail.grade(x.meters, up())}  ·  ${up().toInt()} m up, ${down().toInt()} m down", c.text("${heights.min().toInt()} to ${heights.max().toInt()} m", 14.5, l.ink2)), MATCH, t = 4, b = 8)
            put(HeightView(c, if (heights.size > 300) heights.filterIndexed { i, _ -> i % (heights.size / 300 + 1) == 0 } else heights), MATCH, l = 16, r = 16, b = 8)
        }
        for (w in Trails.facts(x.tags)) put(c.item("info", w), MATCH)
        if (x.gaps > 0 && e?.own != true) put(c.item("warn", if (x.gaps == 1) "The trail has a gap on the map" else "The trail has ${x.gaps} gaps on the map", "Ask locally how it goes on there"), MATCH)
        if (stages.isNotEmpty()) { put(c.heading("Stages"), MATCH, t = 10, b = 4); for (h in stages) put(c.item("climb", h.name, "about ${Fmt.distance(h.across)} across") { s.go(TrailPage(s, h)) }, MATCH) }
        if (x.lines.isNotEmpty()) {
            if (!x.loop && e?.own != true) put(c.item("swap", "Walk it the other way") { t = x.back(); heights = heights.reversed(); draw(false) }, MATCH)
            put(c.item("down", if (saving.isNotEmpty()) saving else "Keep for offline", "The trail, its map and its hills") { keep(x) }, MATCH)
            if (e == null || e.given.isEmpty()) { if (e?.own == true) put(c.item("send", "Share with OpenStreetMap", "So that this trail can be put on the open map") { s.go(GivePage(s, x, e)) }, MATCH) }
            else put(c.item("check", "Shared with OpenStreetMap", "Open it there to draw the path. Easier on a computer") { s.web(Osm.SITE + "/edit?gpx=" + e.given) }, MATCH)
        }
        hit?.let { h -> put(c.item("web", "On OpenStreetMap", "Correct it or see who drew it") { s.web(Osm.SITE + "/" + (if (h.ids[0][0] == 'R') "relation/" else "way/") + h.ids[0].drop(1)) }, MATCH) }
        if (e != null) put(c.item("trash", "Delete this trek", null, tint = l.red) { s.sure("Delete “${e.name}”?", "The file is removed from this phone.", "Delete") { s.hands.treks.delete(e); s.back() } }, MATCH)
        if (e?.own != true) put(c.text("Time is without rests. The grade comes from length and climb only: it knows nothing of loose rock, water or steep drops. Nobody checks trails on an open map, so ask locally, above all in the monsoon.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }

    private fun share(x: Trail) {
        val e = entry
        if (e != null) { s.hands.shareTrek(e.file); return }
        Bg.run({ s.hands.treks.save(if (heights.size == x.line.size) x.with(heights) else x, false) }) { r -> r.onSuccess { entry = it; s.hands.shareTrek(it.file); s.refresh(this) }; r.onFailure { s.say("Could not write the file") } }
    }

    private fun keep(x: Trail) {
        if (saving.isNotEmpty()) return
        val b = Box.of(x.line).let { Box(it.south - .012, it.west - .012, it.north + .012, it.east + .012) }
        if (Cover.count(b) > Cover.MAX_TILES) { s.say("This trail is too long for one download. Keep its stages instead"); return }
        saving = "Saving…"
        s.refresh(this)
        Saver(s.tiles, title, b) { v ->
            saving = if (v.finished) "" else "Map: ${v.done.get()} of ${v.total}"
            if (v.finished) {
                if (v.error.isNotEmpty()) { s.say(v.error); s.refresh(this) }
                else {
                    saving = "Hills…"
                    Bg.run({ keepHills(b); if (entry == null) s.hands.treks.save(x, false) else entry!! }) { r ->
                        saving = ""
                        r.onSuccess { entry = it; s.say("$title works without internet now. It is under My treks") }
                        r.onFailure { s.say(s.problem(it)) }
                        s.refresh(this)
                    }
                }
            } else s.refresh(this)
        }.start()
    }

    private fun keepHills(b: Box) {
        // Zoom 13 holds everything there is; the smaller ones are few.
        for (z in 9..13) for (x in Geo.tileX(b.west, z) - 1..Geo.tileX(b.east, z) + 1) for (y in Geo.tileY(b.north, z) - 1..Geo.tileY(b.south, z) + 1) {
            val u = Dem.url(z, x, y)
            if (s.tiles.keep(u) == null) try { s.tiles.keep(u, Http.bytes(u)) } catch (e: HttpError) { if (e.code != 404 && e.code != 403) throw e }
        }
    }

    private fun draw(fit: Boolean) {
        s.refresh(this)
        val x = t ?: return
        if (entry?.own == true) s.map.trail(emptyList(), x.lines) else s.map.trail(x.lines, emptyList())
        val l = x.line
        s.map.pins(if (l.isEmpty()) stages.map { Place(it.name, it.at, "trail") } else listOfNotNull(Place("Start", l.first(), "live"), if (x.loop) null else Place("End", l.last(), "live")), null)
        if (fit) (l.ifEmpty { stages.map { it.at } }).let { if (it.isNotEmpty()) s.map.fit(it) }
    }

    private fun load() {
        val h = hit ?: return
        trouble = ""
        s.refresh(this)
        Bg.run({ Trails.whole(h.ids, h.name) }) { r ->
            r.onSuccess { w -> t = w.trail; stages = w.stages; if (w.trail.lines.isEmpty() && w.stages.isEmpty()) trouble = "This trail has no path on the map yet"; if (s.page === this) draw(true); climb(); look() }
            r.onFailure { trouble = s.problem(it); s.refresh(this) }
        }
    }

    private fun climb() {
        val x = t ?: return
        if (x.lines.isEmpty() || heights.isNotEmpty()) return
        val n = (x.meters / 40).toInt().coerceIn(20, 1200)
        Bg.run({ s.hands.dem.heights(Trail.even(x.line, n)) }) { r -> r.onSuccess { heights = it; s.refresh(this) } }
    }

    override fun shown() { s.map.routes(emptyList(), 0, null, null); if (t == null) load() else { draw(true); climb(); look() } }
    override fun gone() { s.map.trail(emptyList(), emptyList()); s.map.pins(emptyList(), null) }
    override fun tapped(at: LL, place: Place?, route: Int) { stages.firstOrNull { it.name == place?.name }?.let { s.go(TrailPage(s, it)) } }
}

/** A fort or peak: ways up from the villages around it, along the paths of the map. */
class TopPage(s: Shell, private val p: Place) : HillPage(s) {
    override val start = 1
    private var bases: List<Place>? = null
    private var pick = 0
    private var ways = HashMap<Int, Route>()
    private var trouble = ""

    private fun way() = ways[pick]
    private fun trail(r: Route) = Trail("route", "${bases!![pick].name} to ${p.name}", listOf(r.line))
    private fun short(r: Route) = Geo.meters(r.line.last(), p.at)

    override fun head() = c.col {
        put(c.row {
            gravity = Gravity.TOP
            put(c.col {
                put(c.text(p.name, 23, l.ink, Kit.strong, 2))
                val r = way()
                put(c.text(if (r != null) figures(r.meters, r.climb) + "  ·  about " + Fmt.duration(Trail.seconds(r.meters, r.climb)) else trouble.ifEmpty { "Looking for ways up…" }, 16, l.ink2, lines = 3), t = 5)
            }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 8)
        }, MATCH, l = 20, r = 16)
        bases?.let { b -> if (b.isNotEmpty()) put(c.chips { b.forEachIndexed { i, x -> put(c.chip("From ${x.name}", null, i == pick) { pick = i; find() }, r = 8) } }, MATCH, t = 14) }
        val r = way()
        if (r != null) put(c.row {
            put(c.button("Start", "walk") { s.record(trail(r).name, trail(r)) }, 0, 52, 1f)
            put(c.button("Get there", "go", false) { s.go(RoutePage(s, bases!![pick])) }, 0, 52, 1f, l = 8)
            put(c.round("dots", "More about this way") { s.go(TrailPage(s, trail(r).with(emptyList()))) }, 52, 52, l = 8)
        }, MATCH, l = 16, r = 16, t = 12)
    }

    override fun body() = c.col {
        warnings(s, s.alertsAt(p.at), " there")
        val r = way()
        if (r != null) {
            val m = short(r)
            if (m > 120) put(c.item("warn", "The mapped path stops ${Fmt.distance(m)} before the top", "The last part is not on the map. Ask in the village", tint = l.amber), MATCH)
            if (r.heights.size > 3) {
                put(c.heading("${Trail.grade(r.meters, r.climb)}  ·  ${r.climb.toInt()} m up", c.text("${r.heights.min().toInt()} to ${r.heights.max().toInt()} m", 14.5, l.ink2)), MATCH, t = 6, b = 8)
                put(HeightView(c, r.heights), MATCH, l = 16, r = 16, b = 8)
            }
        }
        put(c.item("pin", "About this place", "Pictures, address, saving") { s.go(PlacePage(s, p, true)) }, MATCH)
        put(c.text("One way only. Worked out along the paths of OpenStreetMap, which may be overgrown, closed or steep. Take water, start early, and ask in the village.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12, b = 8)
    }

    private fun show(fit: Boolean) {
        s.refresh(this)
        val r = way()
        s.map.trail(if (r != null) listOf(r.line) else emptyList(), emptyList())
        s.map.pins(listOf(p) + (bases ?: emptyList()).filterIndexed { i, _ -> i == pick }, p)
        if (fit) s.map.fit(r?.line ?: listOf(p.at))
    }

    private fun find() {
        val b = bases ?: return
        if (b.isEmpty()) { trouble = "No village or car park is mapped within 7 km"; show(true); return }
        if (way() != null) { show(true); return }
        trouble = ""
        s.refresh(this)
        val i = pick
        Bg.run({ Services.routes(listOf(b[i], p), Mode.WALK, Services.Options(), 0).first() }) { r ->
            r.onSuccess { ways[i] = it }
            r.onFailure { trouble = if (it is Services.NoRoute) "No path on the map leads there from ${b[i].name}" else s.problem(it) }
            if (s.page === this) show(true)
        }
    }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        show(true)
        s.freshAlerts { s.refresh(this) }
        if (bases == null) Bg.run({ Trails.bases(p.at) }) { r -> r.onSuccess { bases = it; find() }; r.onFailure { trouble = s.problem(it); s.refresh(this) } }
    }
    override fun gone() { s.map.trail(emptyList(), emptyList()); s.map.pins(emptyList(), null) }
    override fun tapped(at: LL, place: Place?, route: Int) {}
}

/** The trek under way. */
@SuppressLint("SetTextI18n")
class RecordPage(s: Shell) : HillPage(s) {
    override val start = 1
    private val t get() = s.hands.track

    private fun Page.big(v: String, w: String, tint: Int = l.ink) = c.col { put(c.text(v, 25, tint, Kit.number, 1)); put(c.text(w, 14, l.ink2, Kit.medium, 1), t = 2) }

    override fun head() = c.col {
        val x = t ?: return@col
        val f = x.follow
        put(c.row {
            put(c.text(if (x.paused) "Paused" else x.name, 18, l.ink2, Kit.strong, 1), weight = 1f)
            put(c.round("expand", "Hide, and go on recording", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40, l = 8)
        }, MATCH, l = 20, r = 16)
        if (f != null && x.off > 60 && x.points.isNotEmpty()) put(c.row { background = shape(l.amberFill, 14); pad(14, 10); put(c.icon("warn", 21, 0xFF161B19.toInt()), 22, 22, r = 10); put(c.text("${Fmt.distance(x.off)} off the trail", 16, 0xFF161B19.toInt(), Kit.strong, 1)) }, MATCH, l = 16, r = 16, t = 10)
        val hs = x.points.map { it.height }.filter { !it.isNaN() }
        put(c.row {
            put(big(Fmt.distance(x.meters), "walked"), 0, WRAP, 1f)
            put(big(Fmt.duration(x.moving / 1000.0), "moving"), 0, WRAP, 1.1f)
            put(if (f != null) big(Fmt.distance(maxOf(0.0, f.meters - x.done)), "left") else big("${Trail.climb(hs).toInt()} m", "up, by GPS"), 0, WRAP, 1f)
        }, MATCH, l = 20, r = 20, t = 12)
        put(c.row {
            put(c.button(if (x.paused) "Go on" else "Pause", if (x.paused) "play" else "pause", x.paused) { s.hands.pauseTrek(!x.paused); s.refresh(this@RecordPage) }, 0, 52, 1f)
            put(c.button("Finish", "check", !x.paused) { finish() }, 0, 52, 1f, l = 8)
        }, MATCH, l = 16, r = 16, t = 14)
    }

    override fun body() = c.col {
        val x = t ?: return@col
        val f = x.follow
        if (x.points.isEmpty()) put(c.text("Waiting for GPS. It needs open sky.", 16, l.ink2), MATCH, l = 20, r = 20, b = 8)
        x.points.lastOrNull()?.height?.takeIf { !it.isNaN() }?.let { put(c.item("climb", "About ${it.toInt()} m above the sea", "By GPS, which can be 20 m wrong"), MATCH) }
        if (f != null && x.meters > 500 && x.moving > 600_000) {
            val left = Trail.seconds(maxOf(0.0, f.meters - x.done), 0.0) * (x.moving / 1000.0) / Trail.seconds(x.meters, 0.0)
            val k = Calendar.getInstance().apply { add(Calendar.SECOND, left.toInt()) }
            put(c.item("clock", "At this pace you finish about ${Hours.clock(k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE))}", "Without rests"), MATCH)
        }
        x.points.firstOrNull()?.let { p -> put(c.item("undo", "Way back to the start", "Follow your own track backwards") { turnBack() }, MATCH) }
        put(c.item("trash", "Throw this recording away", null, tint = l.red) { s.sure("Throw the recording away?", "${Fmt.distance(x.meters)} will be lost.", "Throw away") { s.hands.endTrek(); s.home() } }, MATCH)
        put(c.text("You can lock the phone: recording goes on." + (if (f != null) " It buzzes if you leave the trail." else ""), 14, l.ink3), MATCH, l = 20, r = 20, t = 10, b = 8)
    }

    /** The track so far becomes the trail to follow, the other way round. What was recorded is kept. */
    private fun turnBack() { val x = t ?: return; val way = x.trail().back(); if (way.line.size < 2) { s.say("Too short for that yet"); return }; s.hands.followTrek(Trail("back", x.name, listOf(way.line))); draw(true) }

    private fun finish() {
        val x = t ?: return
        if (x.points.size < 2) { s.hands.endTrek(); s.say("Nothing was recorded"); s.home(); return }
        s.askText("Name of the trek", "For example Lohagad from Malavli", if (x.name == "Trek") "" else x.name) { n -> save(x, n.trim().ifEmpty { "Trek" }) }
    }

    private fun save(x: Track, n: String) {
        val raw = x.trail(n)
        if (raw.lines.isEmpty()) { s.say("Too short to keep"); return }
        s.hands.pauseTrek(true)
        Bg.run({
            // The map's heights are steadier than those of GPS.
            val h = try { s.hands.dem.heights(raw.line) } catch (e: java.io.IOException) { raw.heights }
            val done = raw.with(h)
            done to s.hands.treks.save(done, true)
        }) { r ->
            r.onSuccess { (d, e) -> s.hands.endTrek(); s.home(); s.go(TrailPage(s, d, e, "Saved. You were on the move for ${Fmt.duration(x.moving / 1000.0)}.")) }
            r.onFailure { s.say("Could not save. The recording is still here") }
        }
    }

    private fun draw(fit: Boolean) {
        val x = t ?: run { s.home(); return }
        s.refresh(this)
        s.map.trail(x.follow?.lines ?: emptyList(), x.trail().lines.map { l -> val k = l.size / 1500 + 1; if (k == 1) l else l.filterIndexed { i, _ -> i % k == 0 || i == l.size - 1 } })
        if (fit) { val p = s.me; if (p != null) { s.map.go(p, 15.0); s.map.follow = MapHost.Follow.CENTER } else x.follow?.let { s.map.fit(it.line) } }
    }
    override fun shown() { s.map.pins(emptyList(), null); s.map.routes(emptyList(), 0, null, null); draw(true); every(2500) { draw(false) } }
    override fun gone() { s.map.follow = MapHost.Follow.NO; s.map.trail(emptyList(), emptyList()) }
    override fun tapped(at: LL, place: Place?, route: Int) {}
}

/** Gives a recorded trek to OpenStreetMap, where anybody may use it to draw the path. */
class GivePage(s: Shell, private val t: Trail, private val e: Treks.Entry) : Page(s) {
    private var cut = true
    private var named = false
    private var busy = false
    private var words = "Trek: " + t.name

    override fun whole(): View {
        val signed = s.prefs.key("osm_token").isNotEmpty()
        val v = c.col {
            put(c.text("Your GPS track goes to OpenStreetMap. Mappers use such tracks to draw paths that are missing or wrong, and every app built on the open map gets them.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
            put(c.item("edit", "Description", words) { s.askText("Description", "What is this trail?", words) { if (it.isNotBlank()) words = it.trim(); s.refresh(this@GivePage) } }, MATCH)
            put(c.toggle("hidden", "Leave out the first and last 200 m", "So that nobody sees where you live or parked", cut) { cut = it; s.refresh(this@GivePage) }, MATCH)
            put(c.toggle("user", "Show my OpenStreetMap name", if (named) "Listed publicly under your name" else "Without a name, but the points and times can be seen", named) { named = it; s.refresh(this@GivePage) }, MATCH)
            put(c.button(if (busy) "Sending…" else if (signed) "Share for everyone" else "Sign in to OpenStreetMap", "send") { if (signed) send() else s.go(OsmPage(s)) }, MATCH, l = 16, r = 16, t = 16)
            put(c.text("This is public. Only share what you walked yourself. Tracks copied from AllTrails or other apps are not allowed there.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
        }
        return scrolling(bar("Share with OpenStreetMap"), v)
    }

    private fun send() {
        if (busy) return
        val x = Gpx.trim(t, if (cut) 200.0 else 0.0)
        if (x.line.size < 10) { s.say("Too short to share" + if (cut) " once the ends are left out" else ""); return }
        if (x.times.size != x.line.size) { s.say("OpenStreetMap takes only tracks with times, recorded by GPS"); return }
        busy = true
        s.refresh(this)
        val token = s.prefs.key("osm_token")
        Bg.run({ val id = Osm.trace(Gpx.write(x.named("Trek")).toByteArray(), words, named, token); s.hands.treks.given(e.file, id); id }) { r ->
            busy = false
            r.onSuccess { id -> s.back(); s.swap(TrailPage(s, t, Treks.Entry(e.file, e.name, e.meters, e.up, e.time, e.own, id), "Thank you. OpenStreetMap has your track now.")) }
            r.onFailure { x -> s.say(if (x is HttpError && x.code in listOf(401, 403)) "Sign out and in again, and allow “upload GPS traces”" else s.problem(x)); s.refresh(this) }
        }
    }
}

/** Starts recording, with or without a trail to follow. */
fun Shell.record(name: String, follow: Trail?) {
    val now = hands.track
    if (now != null) { say("A trek is being recorded already"); go(RecordPage(this)); return }
    if (!loc.allowed()) { hands.askLocation { if (it) { startLocation(); record(name, follow) } else say("Recording needs your location") }; return }
    if (!loc.switchedOn()) { say("Location is switched off on this phone"); hands.open(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)); return }
    hands.startTrek(Track(name, follow))
    go(RecordPage(this))
}

/** A GPX file from somewhere else. */
fun Shell.openGpx(name: String, text: String) = Bg.run({ Gpx.read(text, name) }) { r -> r.getOrNull()?.let { go(TrailPage(this, it)) } ?: say("There is no route in this file") }

/** Asks before something is lost. */
fun Shell.sure(title: String, text: String, yes: String, f: () -> Unit) = pop { close ->
    val l = Kit.look
    put(c.text(title, 19, l.ink, Kit.strong), MATCH, l = 12, r = 12)
    put(c.text(text, 16, l.ink2), MATCH, l = 12, r = 12, t = 8)
    put(c.row { put(c.button("Keep", null, false) { close() }, 0, 52, 1f); put(c.button(yes) { close(); f() }, 0, 52, 1f, l = 8) }, MATCH, t = 18)
}
