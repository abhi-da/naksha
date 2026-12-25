package app.naksha.ui

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.naksha.core.*
import java.util.Calendar

const val NTES = "https://enquiry.indianrail.gov.in/mntes/"

/** A line's name on its own colour. */
fun Page.tag(line: Trains.Line, short: Boolean = false): View {
    val dark = androidx.core.graphics.ColorUtils.calculateLuminance(line.color) > .42
    return c.text(if (short) line.name.substringBefore(" (") else line.name, 14, if (dark) 0xFF161B19.toInt() else -1, Kit.strong, 1).apply { background = shape(line.color, 8); pad(9, 5) }
}

private fun rupees(n: Int) = "₹$n"

/** Everything on rails: find a train, the metro of every city, and what leaves near you. */
@SuppressLint("SetTextI18n")
class RailPage(s: Shell) : Page(s) {
    private var query = ""
    private lateinit var found: LinearLayout

    override fun whole(): View {
        found = c.col()
        val field = EditText(c).apply {
            background = shape(l.fill, 26); setText(query); hint = "Train name or number"; textSize = 17f; typeface = Kit.medium; setTextColor(l.ink); setHintTextColor(l.ink2); isSingleLine = true
            pad(20, 0); minHeight = dp(52)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable) { query = e.toString(); fill() }
                override fun beforeTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, d: Int, e: Int) {}
            })
        }
        fill()
        val list = c.col {
            put(field, MATCH, 52, l = 16, r = 16, t = 4)
            put(found, MATCH)
            put(c.text("To go somewhere by train, search for the place and choose the train in Directions.", 15, l.ink2), MATCH, l = 20, r = 20, t = 12)
            val near = s.me ?: s.map.center
            s.trainsAt(near)?.let { t ->
                val st = t.stations.map { it to Geo.meters(it.at, near) }.filter { it.second < 6000 }.sortedBy { it.second }.distinctBy { it.first.name }.take(3)
                if (st.isNotEmpty()) put(c.heading("Near you"), MATCH, t = 20, b = 4)
                for ((x, m) in st) put(c.item(if (x.metro) "metro" else "train", x.name, t.linesAt(x).joinToString(", ") { it.name.substringBefore(" (") }, c.text(Fmt.distance(m), 14.5, l.ink2)) { s.home(); s.openPlace(Place(x.name, x.at, "station")) }, MATCH)
            }
            put(c.heading("Metro and local trains"), MATCH, t = 20, b = 4)
            for (k in s.cities.sortedByDescending { it.near(near) }) put(c.item("metro", k.name, "${k.lines} ${if (k.lines == 1) "line" else "lines"}, ${k.stations} stations") { s.home(); s.go(CityPage(s, k)) }, MATCH)
            put(c.text("Everything here works without a connection. Metro lines and times: India Metro. Mumbai locals: the railways' public timetables. Long-distance trains: Trains at a Glance 2026.", 14, l.ink3), MATCH, l = 20, r = 20, t = 16)
        }
        return scrolling(bar("Trains and metro"), list)
    }

    private fun fill() {
        found.removeAllViews()
        if (query.trim().length < 3) return
        s.withIndia { n ->
            found.removeAllViews()
            val v = n.find(query)
            if (v.isEmpty()) found.put(c.text("No such train in the 2026 book. It has long-distance trains, not passenger trains.", 16, l.ink2), MATCH, l = 20, r = 20, t = 14)
            for (t in v) found.put(c.item("train", "${t.number}  ${t.name}", "${n.stations[t.stops.first()].name} to ${n.stations[t.stops.last()].name}") { s.go(TrainPage(s, t)) }, MATCH)
        }
    }

    override fun shown() { s.withTrains(s.me ?: s.map.center) { s.refresh(this) } }
}

/** One long-distance train: every stop, with day and time. */
class TrainPage(s: Shell, private val t: India.Train, private val from: Int = -1, private val to: Int = -1, private val day: Int = 0) : Page(s) {
    override fun whole(): View {
        val n = s.india!!
        val list = c.col {
            put(c.text(t.name, 23, l.ink, Kit.strong, 3), MATCH, l = 20, r = 20, t = 2)
            put(c.text("${t.number}  ·  ${t.days()}" + if (!t.sure) ". The book may leave out the first stations" else "", 16, l.ink2), MATCH, l = 20, r = 20, t = 6)
            put(c.row {
                put(c.button("Where is it?", "train") { Run.of(n, t, Calendar.getInstance())?.let { s.go(TrackPage(s, it, true, stop = to)) } ?: s.say("It does not run in the next days") }, 0, 52, 1.3f)
                put(c.button("Tickets", "rupee", false) { s.web("https://www.irctc.co.in/nget/train-search") }, 0, 52, 1f, l = 8)
            }, MATCH, l = 16, r = 16, t = 16)
            for (i in t.stops.indices) {
                val st = n.stations[t.stops[i]]
                val a = t.arrive[i]
                val b = t.leave[i]
                val on = from < 0 || i in from..to
                val m = t.time(i)
                put(c.row {
                    minimumHeight = dp(58)
                    pad(20, 7, 12, 7)
                    put(c.col { put(c.text(if (m == India.NONE) "–" else Hours.clock(m % 1440), 16.5, if (on) l.ink else l.ink3, Kit.strong, 1)); if (m != India.NONE && m >= 1440) put(c.text("day ${m / 1440 + 1}", 13.5, l.ink2, Kit.medium, 1), t = 3) }, 88)
                    put(c.col {
                        put(c.text(st.name + if (st.code.isNotEmpty()) "  ${st.code}" else "", 17, if (on) l.ink else l.ink3, if (i == from || i == to) Kit.strong else Kit.medium, 2))
                        if (a != India.NONE && b != India.NONE && b > a) put(c.text("Arrives ${Hours.clock(a % 1440)}, stops ${b - a} min", 14.5, l.ink2, lines = 1), t = 3)
                    }, weight = 1f)
                    if (st.at != null && i > 0) put(c.round("bell", "Wake me before ${st.name}", 20, 0, l.ink2, 22) { alarm(st, m) }, 44, 44)
                    if (st.at != null) { background = touch(null); tap(null) { s.home(); s.openPlace(Place(st.name + " station", st.at, "station")) } }
                }, MATCH)
            }
            put(c.text("From Trains at a Glance 2026, the yearly book of Indian Railways. Some trains have changed since. Check before you travel.", 14, l.ink3), MATCH, l = 20, r = 20, t = 14)
        }
        return scrolling(bar("Train ${t.number}"), list)
    }

    /** The next time the train is due there, from now on. */
    private fun alarm(st: India.Station, m: Int) {
        val now = Calendar.getInstance()
        val at = now.clone() as Calendar
        at.set(Calendar.HOUR_OF_DAY, m % 1440 / 60); at.set(Calendar.MINUTE, m % 60); at.set(Calendar.SECOND, 0)
        if (at.before(now)) at.add(Calendar.DAY_OF_MONTH, 1)
        s.wakeCard(st.name, st.at!!, if (m == India.NONE) 0L else at.timeInMillis)
    }
}

/** Asks once more, since the alarm keeps GPS on until the station. */
fun Shell.wakeCard(name: String, at: LL, due: Long) = pop { close ->
    val l = Kit.look
    put(c.text("Wake me before $name", 20, l.ink, Kit.strong), l = 12, r = 12, b = 8)
    put(c.text("Set this once you are on the train. It rings about two minutes before the station, also with the screen locked. GPS stays on until then.", 16, l.ink2), MATCH, l = 12, r = 12, b = 16)
    fun set() { hands.wake(name, at, due); say("The alarm is set for $name") }
    put(c.button("Set the alarm", "bell") { close(); if (loc.allowed()) set() else hands.askLocation { if (it) set() else say("The alarm needs your location") } }, MATCH, l = 4, r = 4)
}

/** The metro and local trains of a city, on the map and as a list of lines. */
class CityPage(s: Shell, private val k: City) : Page(s) {
    override val start = 1
    private var t: Trains? = null

    override fun head() = c.col {
        put(c.row {
            put(c.col { put(c.text(k.name, 25, l.ink, Kit.strong, 1)); put(c.text("${k.lines} ${if (k.lines == 1) "line" else "lines"}  ·  ${k.stations} stations", 16, l.ink2, lines = 1), t = 4) }, weight = 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.home() }, 40, 40)
        }, MATCH, l = 20, r = 16)
    }

    override fun body() = c.col {
        val t = t ?: run { put(c.text("Opening the map…", 16, l.ink2), l = 20, t = 14, b = 20); return@col }
        val day = Trains.weekday(Calendar.getInstance())
        for (x in t.lines) {
            val main = t.branches(x).firstOrNull() ?: continue
            val st = t.stops(x)
            val h = t.hours(x, day)
            put(c.row {
                minimumHeight = dp(72)
                pad(16, 10)
                put(View(c).apply { background = shape(x.color, 4) }, 8, 44, r = 14)
                put(c.col {
                    put(c.text(x.name, 17, l.ink, Kit.strong, 1))
                    put(c.text("${main.first().name} to ${main.last().name}", 15, l.ink2, lines = 1), t = 4)
                    put(c.text(if (h == null) "No trains today" else "${Hours.clock(h.first % 1440)} to ${Hours.clock(h.second % 1440)}  ·  ${st.size} stations", 15, l.ink2, lines = 1), t = 3)
                }, weight = 1f)
                put(c.icon("right", 18, l.ink3), 20, 20)
                background = touch(null)
                tap(null) { s.go(LinePage(s, t, x)) }
            }, MATCH)
        }
    }

    override fun shown() {
        s.map.pins(emptyList(), null)
        s.map.routes(emptyList(), 0, null, null)
        s.withCity(k) { x -> t = x; if (s.page === this) { s.refresh(this); s.map.fit(core(x).map { it.at }) } }
    }

    /** The inner part of a large network: all of Delhi's lines out to Meerut would make the city itself tiny. */
    private fun core(t: Trains): List<Trains.Station> { val v = t.stations.filter { it.metro }.ifEmpty { t.stations }; val y = v.map { it.at.lat }.sorted(); val x = v.map { it.at.lon }.sorted(); val a = v.size / 14; return v.filter { it.at.lat in y[a]..y[v.size - 1 - a] && it.at.lon in x[a]..x[v.size - 1 - a] } }
}

/** One line with all its stations. */
class LinePage(s: Shell, private val t: Trains, private val road: Trains.Line) : Page(s) {
    override val start = 1
    override fun head() = c.col {
        put(c.row {
            put(tag(road), r = 10)
            put(View(c), 0, 1, 1f)
            put(c.round("close", "Close", 20, l.fill, l.ink2, 20) { s.back() }, 40, 40)
        }, MATCH, l = 20, r = 16)
    }

    override fun body() = c.col {
        val parts = t.branches(road)
        val far = parts.firstOrNull()?.let { t.fare(it.first(), it.last()) }
        if (far != null) put(c.text("End to end ${rupees(far)}", 15.5, l.ink2), l = 20, b = 6)
        for ((k, v) in parts.withIndex()) { if (k > 0) put(c.heading("Branch from ${v[0].name}"), MATCH, t = 18, b = 4); v.forEachIndexed { i, st ->
            val other = t.stations.filter { Geo.meters(it.at, st.at) < 450 }.flatMap { t.linesAt(it) }.filter { it.id != road.id }.distinctBy { it.name }
            put(c.row {
                minimumHeight = dp(54)
                pad(20, 0, 16, 0)
                put(LineDot(c, road.color, i == 0, i == v.size - 1), 22, 54, r = 14)
                put(c.col { put(c.text(st.name, 17, l.ink, Kit.medium, 1)); if (other.isNotEmpty()) put(c.text("Change to " + other.joinToString(", ") { it.name.substringBefore(" (") }, 14, l.ink2, lines = 1), t = 3) }, weight = 1f)
                background = touch(null)
                tap(null) { s.openPlace(Place(st.name + if (st.metro) " metro station" else " station", st.at, "station")) }
            }, MATCH)
        } }
    }

    override fun shown() { s.onlyLine = road.id; s.map.pins(emptyList(), null); s.map.routes(emptyList(), 0, null, null); s.map.fit(t.stops(road).map { it.at }) }
    override fun gone() { s.onlyLine = -1 }
}

/** The line running down a list of stations. */
class LineDot(c: android.content.Context, private val color: Int, private val first: Boolean, private val last: Boolean) : View(c) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(k: android.graphics.Canvas) {
        val x = width / 2f
        val y = height / 2f
        p.color = color
        k.drawRect(x - dp(2.5), if (first) y else 0f, x + dp(2.5), if (last) y else height.toFloat(), p)
        k.drawCircle(x, y, dp(7).toFloat(), p)
        p.color = Kit.look.surface
        k.drawCircle(x, y, dp(3.6).toFloat(), p)
    }
}

/** The next long-distance trains of a station. */
fun Page.longBoard(into: LinearLayout, n: India, st: India.Station, all: Boolean, more: () -> Unit) = with(into) {
    val v = n.board(st, Calendar.getInstance(), 24)
    if (v.isEmpty()) return@with
    put(c.heading("Long-distance trains"), MATCH, t = 14, b = 6)
    for (x in v.take(if (all) 60 else 4)) put(c.row {
        minimumHeight = dp(58)
        pad(16, 8)
        put(c.col { put(c.text(Hours.clock(x.minute), 17, l.ink, Kit.strong, 1)); put(c.text(if (x.day == 0) "today" else "tomorrow", 13.5, l.ink2, Kit.medium, 1), t = 3) }, 86)
        put(c.col { put(c.text(x.train.name, 16.5, l.ink, Kit.medium, 1)); put(c.text("${x.train.number} to ${n.stations[x.train.stops.last()].name}", 14.5, l.ink2, lines = 1), t = 3) }, weight = 1f)
        background = touch(null)
        tap(null) { s.go(TrainPage(s, x.train, x.index, x.train.stops.size - 1, x.day)) }
    }, MATCH)
    if (!all && v.size > 4) put(c.link("All ${v.size} in the next 24 hours", more), l = 8, b = 4)
}
