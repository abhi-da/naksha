package app.naksha.core

import java.util.Calendar

/**
 * The common part of OpenStreetMap's opening_hours format: weekdays, several spans a day,
 * spans past midnight, "off" and "24/7". Anything else (seasons, weeks, sunset) gives null,
 * and the app then shows the text as it is rather than guessing.
 */
class Hours private constructor(private val days: Array<MutableList<IntArray>>, val always: Boolean) {

    class State(val open: Boolean, val change: Int, val inDays: Int)   // change: minute of the day, -1 if never

    fun day(i: Int): String = when {
        always -> "Open 24 hours"
        days[i].isEmpty() -> "Closed"
        else -> days[i].joinToString(", ") { if (it[1] - it[0] >= 1440) "Open 24 hours" else clock(it[0]) + " – " + clock(it[1] % 1440) }
    }

    /** day: 0 is Monday. */
    fun at(day: Int, minute: Int): State {
        if (always) return State(true, -1, 0)
        for (s in days[(day + 6) % 7]) if (s[1] > 1440 && minute < s[1] - 1440) return State(true, s[1] - 1440, 0)
        for (s in days[day]) if (minute >= s[0] && minute < s[1]) return closing(day, s)
        for (d in 0..7) {
            val next = days[(day + d) % 7].filter { d > 0 || it[0] > minute }.minByOrNull { it[0] } ?: continue
            return State(false, next[0], d)
        }
        return State(false, -1, 0)
    }

    private fun closing(day: Int, s: IntArray): State {
        if (s[1] < 1440) return State(true, s[1], 0)
        // Runs up to midnight: it may carry on in the next day's first span.
        if (s[1] == 1440) days[(day + 1) % 7].firstOrNull { it[0] == 0 }?.let { return State(true, if (it[1] >= 1440) -1 else it[1], 1) }
        return State(true, s[1] - 1440, 1)
    }

    fun now(c: Calendar = Calendar.getInstance()) = at((c.get(Calendar.DAY_OF_WEEK) + 5) % 7, c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))

    /** One line for the place card, and whether it should be read as open. */
    fun line(c: Calendar = Calendar.getInstance()): Pair<Boolean, String> {
        val s = now(c)
        if (s.change < 0) return s.open to if (s.open) (if (always) "Open 24 hours" else "Open") else "Closed"
        val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val left = s.inDays * 1440 + s.change - minute
        return if (s.open) true to (if (left <= 60) "Closes soon, at " + clock(s.change) else "Open until " + clock(s.change))
        else false to "Closed, opens " + (when (s.inDays) { 0 -> ""; 1 -> "tomorrow "; else -> names[((c.get(Calendar.DAY_OF_WEEK) + 5) + s.inDays) % 7] + " " }) + clock(s.change)
    }

    companion object {
        val names = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        private val short = listOf("mo", "tu", "we", "th", "fr", "sa", "su")
        var clock24 = false

        fun clock(min: Int): String {
            val h = min / 60 % 24
            val m = min % 60
            if (clock24) return "%02d:%02d".format(h, m)
            return "${(h + 11) % 12 + 1}" + (if (m > 0) ":%02d".format(m) else "") + if (h < 12) " am" else " pm"
        }

        fun parse(text: String): Hours? {
            val t = text.trim().lowercase()
            if (t.isEmpty()) return null
            if (t == "24/7") return Hours(Array(7) { mutableListOf() }, true)
            val days = Array(7) { mutableListOf<IntArray>() }
            for (rule in t.split(';', '|').map { it.replace("\"", "").trim() }.filter { it.isNotEmpty() }) {
                if (Regex("""^(ph|sh)(,(ph|sh))*\b.*""").matches(rule)) continue
                val m = Regex("""^((?:(?:mo|tu|we|th|fr|sa|su|ph|sh)(?:\s*-\s*(?:mo|tu|we|th|fr|sa|su))?\s*,?\s*)*)\s*:?\s*(.*)$""").matchEntire(rule) ?: return null
                val on = BooleanArray(7)
                val ds = m.groupValues[1].replace(" ", "").trim(',')
                if (ds.isEmpty()) on.fill(true)
                else for (p in ds.split(',')) {
                    if (p == "ph" || p == "sh" || p.isEmpty()) continue
                    val ab = p.split('-').map { short.indexOf(it) }
                    if (ab.any { it < 0 }) return null
                    var i = ab[0]
                    while (true) { on[i] = true; if (i == ab.last()) break; i = (i + 1) % 7 }
                }
                val rest = m.groupValues[2].trim()
                val spans = mutableListOf<IntArray>()
                if (rest == "24/7" || (rest.isEmpty() && ds.isNotEmpty()) || rest == "open") spans += intArrayOf(0, 1440)
                else if (rest != "off" && rest != "closed") for (p in rest.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                    val h = Regex("""^(\d{1,2})[:.](\d{2})\s*(?:-|–)\s*(\d{1,2})[:.](\d{2})\+?$""").matchEntire(p) ?: return null
                    val (a, b, c, d) = h.destructured
                    val from = a.toInt() * 60 + b.toInt()
                    var to = c.toInt() * 60 + d.toInt()
                    if (from >= 1440 || to > 2880) return null
                    if (to <= from) to += 1440
                    spans += intArrayOf(from, to)
                }
                for (i in 0..6) if (on[i]) { days[i].clear(); days[i].addAll(spans.sortedBy { it[0] }) }
            }
            val all = days.all { d -> d.any { it[0] == 0 && it[1] >= 1440 } }
            return Hours(days, all)
        }
    }
}
