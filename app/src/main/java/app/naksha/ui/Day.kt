package app.naksha.ui

import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import app.naksha.core.*
import app.naksha.net.Bg
import app.naksha.net.Services
import java.util.Calendar

/** Several places in one day: the best order, when you get to each, and whether it is open then. */
class DayPage(s: Shell) : Page(s) {
    class Visit(val p: Place, var stay: Int = 60)

    private var origin: Place? = s.me?.let { Place("Your location", it, "me") } ?: s.prefs.role("home")
    private val list = ArrayList<Visit>()
    private var begin = Calendar.getInstance().let { val m = Trains.minute(it) + 14; m - m % 15 }
    private var legs: List<Double> = emptyList()
    private var note = ""
    private var busy = false
    private var job: Bg.Job? = null

    override fun whole(): View {
        val v = c.col {
            put(c.text("Add the places you want to see. Naksha puts them in the order with the least travelling.", 16, l.ink2), MATCH, l = 20, r = 20, t = 2, b = 12)
            put(c.item("flag", origin?.name ?: "Where do you start?", "Leaving at ${Hours.clock(begin % 1440)}", c.link("Time") { TimePickerDialog(c, dialogTheme(), { _, h, m -> begin = h * 60 + m; s.refresh(this@DayPage) }, begin / 60 % 24, begin % 60, Hours.clock24).show() }) { s.go(SearchPage(s, "", "Where from?", true) { p -> origin = p; legs = emptyList(); s.back(); work() }) }, MATCH)
            var t = begin.toDouble()
            list.forEachIndexed { i, x ->
                if (legs.size == list.size) { t += legs[i] / 60; put(c.text("${Fmt.duration(legs[i])} by ${if (!s.mode.road) "car" else s.mode.label.lowercase()}", 14.5, l.ink2, Kit.medium), l = 71, t = 2, b = 2) }
                val at = t.toInt()
                val open = x.p.tags["opening_hours"]?.let { Hours.parse(it) }?.let { h -> val k = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); add(Calendar.MINUTE, at) }; h.now(k).open }
                put(c.row {
                    minimumHeight = dp(66)
                    pad(16, 6, 6, 6)
                    put(c.mid(c.text("${i + 1}", 16, l.onButton, Kit.strong, 1)).apply { background = shape(l.button, 20) }, 40, 40, r = 14)
                    put(c.col {
                        put(c.text(x.p.name, 17, l.ink, Kit.medium, 1))
                        val when0 = if (legs.size == list.size) "${Hours.clock(at % 1440)} to ${Hours.clock((at + x.stay) % 1440)}" else "Stay ${Fmt.duration(x.stay * 60.0)}"
                        put(c.text(when0 + if (open == false) "  ·  closed then" else "", 15, if (open == false) l.red else l.ink2, if (open == false) Kit.medium else Kit.body, 1), t = 4)
                    }, weight = 1f)
                    put(c.chip(Fmt.duration(x.stay * 60.0)) { x.stay = when (x.stay) { 30 -> 60; 60 -> 90; 90 -> 120; 120 -> 180; else -> 30 }; s.refresh(this@DayPage) }.apply { contentDescription = "Stay ${x.stay} minutes. Change" })
                    put(c.round("close", "Remove ${x.p.name}", 17, 0, l.ink2, 20) { list.remove(x); legs = emptyList(); work() }, 42, 44)
                }, MATCH)
                t += x.stay
            }
            if (list.size < 9) put(c.item("plus", "Add a place", if (list.isEmpty()) "Search, or pick from your saved places" else null) { s.go(SearchPage(s, "", "Add a place") { p -> list += Visit(p); legs = emptyList(); s.back(); work() }) }, MATCH)
            val lists = s.prefs.saved.filter { it.role == "star" }.groupBy { it.list.ifEmpty { "Favourites" } }.filter { it.value.size in 2..9 }
            if (list.isEmpty()) for ((n, p) in lists) put(c.item("folder", "All of “$n”", "${p.size} places") { list += p.map { Visit(it) }; work() }, MATCH)
            if (note.isNotEmpty()) put(c.text(note, 15, l.ink2), MATCH, l = 20, r = 20, t = 12)
            if (legs.size == list.size && list.isNotEmpty()) {
                put(c.text("Back on the road for ${Fmt.duration(legs.sum())} in all, done by ${Hours.clock(t.toInt() % 1440)}.".replace("Back on the road", "Travelling"), 16, l.ink, Kit.medium), MATCH, l = 20, r = 20, t = 16)
                put(c.button("Show the way", "go_on") { s.go(RoutePage(s, list.last().p, origin, via = list.dropLast(1).map { it.p })) }, MATCH, l = 16, r = 16, t = 14)
            } else if (busy) put(c.text("Finding the best order…", 16, l.ink2), l = 20, t = 14)
        }
        return scrolling(bar("Plan a day"), v)
    }

    private fun work() {
        s.refresh(this)
        val o = origin ?: return
        if (list.isEmpty()) return
        job?.cancel()
        busy = true
        note = ""
        val v = list.toList()
        val m = if (s.mode.road) s.mode else Mode.CAR
        job = Bg.run({
            val p = listOf(o.at) + v.map { it.p.at }
            // Straight lines are good enough to find an order when there is no connection.
            val (cost, rough) = try { Services.matrix(p, m) to false } catch (e: java.io.IOException) { Array(p.size) { a -> DoubleArray(p.size) { b -> Geo.meters(p[a], p[b]) * 1.35 / (if (m.driving) 6.0 else if (m == Mode.WALK) 1.25 else 3.8) } } to true }
            Triple(Order.best(cost, false), cost, rough)
        }) { r ->
            busy = false
            r.onSuccess { (order, cost, rough) ->
                list.clear(); list += order.drop(1).map { v[it - 1] }
                legs = order.zipWithNext { a, b -> cost[a][b] }
                note = if (rough) "No connection, so the times are rough." else ""
            }
            r.onFailure { note = s.problem(it) }
            s.refresh(this)
        }
    }

    override fun gone() { job?.cancel(); busy = false }
    override fun shown() { if (list.isNotEmpty() && legs.isEmpty()) work() }
}
