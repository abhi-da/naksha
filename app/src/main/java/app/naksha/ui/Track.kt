package app.naksha.ui

import android.annotation.SuppressLint
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.HttpError
import app.naksha.net.Rail

/** Where is my train: on the map and along its stops. */
@SuppressLint("SetTextI18n")
class TrackPage(s: Shell, private val r: Run, private val national: Boolean, private val lines: List<LL> = emptyList(), private val stop: Int = -1) : Page(s) {
    override val start = 1
    private var aboard = false
    private var spot: Run.Spot = r.clock(System.currentTimeMillis())
    private var live: Rail.Live? = null
    private var busy = false
    private var asked = 0L
    private var hint = false                       // the phone moves like this train

    private fun now() = System.currentTimeMillis()
    private fun key() = s.prefs.key("railradar")

    private fun source(): String {
        val m = ((now() - spot.time) / 60_000).toInt()
        return when (spot.how) {
            Run.How.PHONE -> "From your phone's GPS" + if (m >= 2) ", $m min ago" else ""
            Run.How.SERVER -> "RailRadar, " + if (m < 1) "just now" else "$m min ago"
            Run.How.CLOCK -> "Only by the timetable, not live"
        }
    }

    override fun head() = c.col {
        put(c.row {
            gravity = android.view.Gravity.TOP
            put(c.col {
                put(c.text(live?.words?.takeIf { it == "Cancelled" } ?: r.words(spot, now()), 22, l.ink, Kit.strong, 3))
                val late = Run.lateness(spot.late)
                put(c.row {
                    if (spot.how != Run.How.CLOCK) put(c.text(late, 16.5, if (spot.late > 4) l.red else l.green, Kit.strong, 1), r = 8)
                    put(c.text(source(), 15, l.ink2, Kit.medium, 1), weight = 1f)
                }, MATCH, t = 6)
            }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40, l = 10)
        }, MATCH, l = 20, r = 16)
        put(c.row {
            put(c.button(if (aboard) "On board" else "I am on this train", if (aboard) "check" else "locate", !aboard) { board() }, 0, 52, 1f)
            if (national) put(c.button(if (busy) "Asking…" else "Live", "clock", false) { ask() }, 0, 52, .62f, l = 8)
            put(c.round("share", "Share where the train is") { share() }, 52, 52, l = 8)
        }, MATCH, l = 16, r = 16, t = 14)
    }

    override fun body() = c.col {
        if (hint && !aboard) put(c.item("locate", "You seem to be on this train", "Tap to follow it with GPS") { board() }, MATCH)
        put(c.text(r.title + if (r.number.isNotEmpty()) "  ·  ${r.number}" else "", 15.5, l.ink2, Kit.medium, 2), MATCH, l = 20, r = 20, b = 6)
        val next = r.next(spot, now())
        r.stops.forEachIndexed { i, x ->
            val past = i < next || r.over(spot)
            val real = live?.actual?.get(x.code)
            put(c.row {
                minimumHeight = dp(58)
                pad(20, 0, 8, 0)
                put(TrainDot(c, l.button, i == 0, i == r.stops.size - 1, past, if (i == spot.before && r.started(spot, now())) spot.part else null), 26, 58, r = 12)
                put(c.col {
                    put(c.text(x.name, 17, if (past) l.ink3 else l.ink, if (i == next || i == stop) Kit.strong else Kit.medium, 1))
                    val plan = Hours.clock(x.arrive % 1440)
                    val e = r.expected(i, spot)
                    put(c.text(if (real != null) "Left ${clockOf(r.time(real.first))}" + (if (real.second.isNotEmpty()) ", platform ${real.second}" else "") else if (past || spot.how == Run.How.CLOCK || spot.late <= 1) plan + (if (x.arrive >= 1440) ", day ${x.arrive / 1440 + 1}" else "") else "$plan, now about ${Hours.clock(e % 1440)}",
                        14.5, if (!past && spot.how != Run.How.CLOCK && spot.late > 4) l.red else l.ink2, lines = 1), t = 3)
                }, weight = 1f)
                if (!past && x.at != null) put(c.round("bell", "Wake me before ${x.name}", 20, 0, l.ink2, 22) { s.wakeCard(x.name, x.at, r.time(r.expected(i, spot))) }, 44, 44)
            }, MATCH)
        }
        if (national && key().isEmpty()) put(c.item("key", "Live position without being on board", "Needs a free RailRadar key") { s.go(LiveTrainPage(s)) }, MATCH, t = 8)
        if (national) put(c.item("web", "Railway's own live status", "Opens NTES. The number is copied for you") { s.copy(r.number, "Train number"); s.web(NTES) }, MATCH)
        put(c.text(if (aboard) "Works without internet. Keep the screen on, or set the bell for your stop: that also rings in your pocket." else "On board, your phone's GPS shows where the train is and how late, also without internet.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
    }

    private fun board() {
        if (aboard) { aboard = false; spot = live?.spot ?: r.clock(now()); redraw(); return }
        if (!s.loc.allowed()) { s.hands.askLocation { if (it) { s.startLocation(); board() } else s.say("This needs your location") }; return }
        val p = s.me ?: run { s.say("Finding your position…"); s.startLocation(); return }
        val x = r.phone(p, now(), s.loc.last?.speed?.toDouble() ?: -1.0)
        if (x == null) { s.say("You are not near this train's line"); return }
        aboard = true
        spot = x
        redraw()
    }

    override fun located() {
        val p = s.me ?: return
        val v = s.loc.last?.speed?.toDouble() ?: -1.0
        if (aboard) { r.phone(p, now(), v, spot)?.let { val old = spot; spot = it; if (old.before != it.before || old.late != it.late || Math.abs(old.part - it.part) > .02) redraw() } }
        else if (!hint && v > 8) r.phone(p, now(), v)?.let { if (it.part > 0 && it.late in -10..180) { hint = true; s.refresh(this) } }
    }

    private fun ask() {
        if (key().isEmpty()) { s.go(LiveTrainPage(s)); return }
        // The free plan has 500 questions a month, so it never asks by itself.
        if (busy || now() - asked < 45_000) { if (!busy) s.say("This is from less than a minute ago"); return }
        busy = true
        s.refresh(this)
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(r.time(0)))
        Bg.run({ Rail.train(key(), r, day) }) { x ->
            busy = false
            x.onSuccess { v -> asked = now(); live = v; if (!aboard) spot = v.spot ?: r.clock(now(), v.late, Run.How.SERVER); if (s.page === this) redraw() }
            x.onFailure { e -> s.say(if (e is HttpError) when (e.code) { 401, 403 -> "RailRadar did not accept your key"; 404 -> "RailRadar does not know this train"; 422 -> "It does not run on this day"; 429 -> "This month's free questions are used up"; else -> s.problem(e) } else s.problem(e)); s.refresh(this) }
        }
    }

    private fun share() {
        val next = r.next(spot, now()).coerceAtMost(r.stops.size - 1)
        val text = listOf(r.title, r.number).filter { it.isNotEmpty() }.joinToString(" ") + ": " + r.words(spot, now()) + ", " + (if (spot.how == Run.How.CLOCK) "by the timetable" else Run.lateness(spot.late).lowercase()) + ".\nNext: ${r.stops[next].name}, about ${Hours.clock(r.expected(next, spot) % 1440)}. ${r.stops.last().name}: about ${Hours.clock(r.expected(r.stops.size - 1, spot) % 1440)}."
        s.hands.open(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Share"))
    }

    private fun clockOf(t: Long) = java.util.Calendar.getInstance().let { it.timeInMillis = t; Hours.clock(Trains.minute(it)) }
    private fun redraw() { s.refresh(this); draw(false) }
    private fun draw(fit: Boolean) {
        val at = r.place(spot)
        if (lines.isNotEmpty()) s.map.trail(listOf(lines), emptyList()) else s.map.sketch(r.stops.mapNotNull { it.at })
        s.map.pins(listOfNotNull(at?.let { Place(if (r.number.isEmpty()) "Train" else r.number, it, "live", role = "train") }), null)
        if (fit && at != null) { val i = spot.before; s.map.fit((listOf(at) + listOfNotNull(r.stops.getOrNull(i)?.at, r.stops.getOrNull(i + 1)?.at)).let { if (r.over(spot) || it.size < 2) r.stops.mapNotNull { x -> x.at } else it }) }
    }

    override fun shown() {
        s.map.routes(emptyList(), 0, null, null)
        draw(true)
        located()
        // Between two reports the train moves on by the clock.
        every(20_000) { if (!aboard) { val v = live; spot = if (v?.spot == null) r.clock(now(), v?.late ?: 0, if (v == null) Run.How.CLOCK else Run.How.SERVER) else if (now() - v.updated < 300_000) v.spot else r.clock(now(), v.late).let { Run.Spot(it.before, it.part, v.late, Run.How.SERVER, v.updated) } }; redraw() }
    }
    override fun gone() { s.map.sketch(emptyList()) }
    override fun tapped(at: LL, place: Place?, route: Int) {}
}

/** The line down the stops, with the train on it. */
class TrainDot(c: android.content.Context, private val color: Int, private val first: Boolean, private val last: Boolean, private val past: Boolean, private val train: Double?) : android.view.View(c) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(k: android.graphics.Canvas) {
        val x = width / 2f
        val y = height / 2f
        val pale = Kit.look.line
        p.color = if (past) color else pale
        if (!first) k.drawRect(x - dp(2.5), 0f, x + dp(2.5), y, p)
        p.color = if (past && (train == null)) color else pale
        if (!last) k.drawRect(x - dp(2.5), y, x + dp(2.5), height.toFloat(), p)
        val t = train
        if (t != null && !last) { p.color = color; k.drawRect(x - dp(2.5), y, x + dp(2.5), (y + (height - y) * t.toFloat().coerceIn(0f, 1f)), p) }
        p.color = if (past) color else Kit.look.ink3
        k.drawCircle(x, y, dp(6).toFloat(), p)
        p.color = Kit.look.surface
        k.drawCircle(x, y, dp(3).toFloat(), p)
        if (t != null) { val z = if (last) y else y + (height - y - dp(10)) * t.toFloat(); p.color = Kit.look.surface; k.drawCircle(x, z, dp(12).toFloat(), p); p.color = Kit.look.green; k.drawCircle(x, z, dp(10).toFloat(), p); k.save(); k.translate(x - dp(7), z - dp(7)); k.scale(dp(14) / 256f, dp(14) / 256f); p.color = Kit.look.surface; k.drawPath(Kit.path("train"), p); k.restore() }
    }
}

/** The key for live trains. */
class LiveTrainPage(s: Shell) : Page(s) {
    override fun whole() = scrolling(bar("Live trains"), c.col {
        put(c.text("Indian Railways gives no live data to apps. RailRadar is an independent service that does, with 500 free questions a month. It needs a key of your own.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 10)
        put(c.item("web", "Get a free key", "railradar.in") { s.web("https://railradar.in/docs/authentication") }, MATCH)
        val k = s.prefs.key("railradar")
        put(c.item("key", "Your key", if (k.isEmpty()) "Not set" else "•••• " + k.takeLast(4)) { s.askText("RailRadar key", "Paste it here", k) { s.prefs.key("railradar", it.trim()); s.refresh(this@LiveTrainPage) } }, MATCH)
        put(c.text("Naksha asks only when you tap Live, once each time. The key stays on this phone. RailRadar sees the number of the train you ask about.", 14, l.ink3), MATCH, l = 20, r = 20, t = 12)
    })
}
