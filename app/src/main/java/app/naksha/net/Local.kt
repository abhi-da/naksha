package app.naksha.net

import app.naksha.core.*
import btools.router.Bridge
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.floor

/** Finds the way on the phone itself, with BRouter and road data kept in files of 5 by 5 degrees. */
class Local(private val roads: File, private val rules: File, private val street: (LL, LL) -> String = { _, _ -> "" }) {
    fun has(name: String) = File(roads, "$name.rd5").length() > 1000

    /** All the squares a trip needs, going straight. */
    fun covers(stops: List<Place>): Boolean = stops.isNotEmpty() && stops.zipWithNext().flatMap { (a, b) -> (0..8).map { Geo.between(a.at, b.at, it / 8.0) } }.plus(stops.map { it.at }).map(::square).toSet().all(::has)

    fun routes(stops: List<Place>, mode: Mode, o: Services.Options, alternatives: Int, heading: Double?): List<Route> {
        val set = HashMap<String, String>()
        if (mode.driving) { set["avoid_toll"] = if (o.noTolls) "1" else "0"; set["avoid_motorways"] = if (o.noHighways) "1" else "0"; set["avoid_unpaved"] = "1" }
        val out = ArrayList<Route>()
        for (k in 0..(if (stops.size == 2) alternatives else 0)) {
            val r = try { one(stops, mode, set, k, if (k == 0) heading else null) } catch (e: IOException) { if (out.isEmpty()) throw e else break }
            // Another way has to differ in length or time to be worth showing.
            if (out.none { Math.abs(it.meters - r.meters) < r.meters * .004 && Math.abs(it.seconds - r.seconds) < 20 } && (out.isEmpty() || r.seconds < out[0].seconds * 1.7)) out += r
        }
        return out.sortedBy { it.seconds }
    }

    private fun one(stops: List<Place>, mode: Mode, set: Map<String, String>, alternative: Int, heading: Double?): Route {
        val line = ArrayList<LL>()
        val times = ArrayList<Double>()
        val steps = ArrayList<Step>()
        val ends = ArrayList<Int>()
        val bumps = ArrayList<Int>()
        val heights = ArrayList<Double>()
        var toll = false; var ferry = false; var highway = false
        for ((n, leg) in stops.zipWithNext().withIndex()) {
            val why = arrayOf("")
            val w = Bridge.find(roads, File(rules, when (mode) { Mode.CAR -> "car.brf"; Mode.BIKE -> "moto.brf"; Mode.CYCLE -> "cycle.brf"; else -> "walk.brf" }), set, doubleArrayOf(leg.first.at.lat, leg.first.at.lon, leg.second.at.lat, leg.second.at.lon), alternative, why, 60_000, if (n == 0) heading?.toInt() else null)
                ?: throw Services.NoRoute(if ("datafile" in why[0]) "The road data on the phone does not reach that far" else if ("timeout" in why[0]) "This is too far to work out on the phone" else "No way through was found on the map")
            val base = line.size
            val t0 = times.lastOrNull() ?: 0.0
            val size = w.points.size / 4
            for (i in 0 until size) {
                line += LL(w.points[i * 4], w.points[i * 4 + 1]); times += t0 + w.points[i * 4 + 3]
                if (!w.points[i * 4 + 2].isNaN() && i % 4 == 0) heights += w.points[i * 4 + 2]
                val road = w.way[i] ?: ""
                if ("toll=yes" in road) toll = true
                if ("route=ferry" in road) ferry = true
                if ("highway=motorway" in road) highway = true
                val spot = w.node[i] ?: ""
                if (mode.driving && BREAKER.containsMatchIn(spot)) bumps += base + i
            }
            val at = ArrayList<Triple<Int, Int, Int>>()
            at += Triple(0, 1, 0)
            for (i in w.turns.indices step 3) if (w.turns[i] in 1 until size - 1 && w.turns[i] > at.last().first) at += Triple(w.turns[i], w.turns[i + 1], w.turns[i + 2])
            at.forEachIndexed { i, (p, kind, exit) ->
                val q = at.getOrNull(i + 1)?.first ?: (size - 1)
                // The name is looked up a little way after the turn, where the new road is clear of the junction.
                val a = base + p
                var b = a + 1
                while (b < base + q && Geo.meters(line[a], line[b]) < 25) b++
                val name = street(line[b - 1], line[b])
                var m = 0.0
                for (k in a until base + q) m += Geo.meters(line[k], line[k + 1])
                steps += say(kind, exit, name, Geo.bearing(line[a], line[b]), m, times[base + q] - times[a], a, base + q)
            }
            ends += line.size - 1
            val here = if (n < stops.size - 2) "You will reach your stop." else "You will arrive at your destination."
            steps += Step(4, here, here, here.replace("will reach", "have reached").replace("will arrive", "have arrived"), "", "", 0.0, 0.0, line.size - 1, line.size - 1, 0, false)
        }
        val t = times.toDoubleArray()
        return Route(mode, line.zipWithNext { a, b -> Geo.meters(a, b) }.sum(), t.last(), line, steps, toll, ferry, highway, stops.drop(1), if (mode.driving) emptyList() else heights, ends, null, bumps, true, t)
    }

    private fun say(kind: Int, exit: Int, name: String, bearing: Double, meters: Double, seconds: Double, a: Int, b: Int): Step {
        val on = if (name.isEmpty()) "" else " onto $name"
        val text = when (kind) {
            1 -> "Head ${WINDS[Math.round(bearing / 45).toInt() % 8]}" + if (name.isEmpty()) "" else " on $name"
            9 -> "Bear right$on"; 10 -> "Turn right$on"; 11 -> "Turn sharp right$on"; 12, 13 -> "Make a U-turn"
            14 -> "Turn sharp left$on"; 15 -> "Turn left$on"; 16 -> "Bear left$on"; 20 -> "Take the exit on the right$on"; 21 -> "Take the exit on the left$on"
            23 -> "Keep right" + if (name.isEmpty()) "" else " on $name"
            24 -> "Keep left" + if (name.isEmpty()) "" else " on $name"
            26 -> "At the roundabout take the ${listOf("first", "second", "third", "fourth", "fifth", "sixth").getOrElse(exit - 1) { "${exit}th" }} exit$on"
            else -> "Continue" + if (name.isEmpty()) "" else " on $name"
        } + "."
        return Step(kind, text, text, text, "", name, meters, seconds, a, b, exit, false)
    }

    companion object {
        private val WINDS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
        private val BREAKER = Regex("traffic_calming=(bump|hump|table|yes|cushion|dip|rumble_strip)")

        /** The file a point lies in, for example E70_N15. */
        fun square(p: LL): String {
            val x = floor(p.lon / 5).toInt() * 5
            val y = floor(p.lat / 5).toInt() * 5
            return "${if (x < 0) "W${-x}" else "E$x"}_${if (y < 0) "S${-y}" else "N$y"}"
        }
        fun box(name: String): Box { val (x, y) = name.split("_").map { s -> s.drop(1).toInt() * if (s[0] == 'W' || s[0] == 'S') -1 else 1 }; return Box(y.toDouble(), x.toDouble(), y + 5.0, x + 5.0) }

        /** What lies in a square, in words. */
        fun name(square: String) = INDIA[square] ?: box(square).let { "%.0f° to %.0f° N, %.0f° to %.0f° E".format(Locale.US, it.south, it.north, it.west, it.east) }
        val INDIA = linkedMapOf("E70_N15" to "Mumbai, Pune, Nashik, Goa", "E75_N15" to "Hyderabad, Solapur, Aurangabad, Nanded", "E70_N20" to "Ahmedabad, Surat, Vadodara, Udaipur", "E75_N20" to "Nagpur, Bhopal, Indore, Jhansi", "E75_N25" to "Delhi, Jaipur, Agra, Dehradun", "E75_N10" to "Bengaluru, Kochi, Coimbatore, Mangaluru",
            "E80_N10" to "Chennai, Puducherry", "E75_N5" to "Thiruvananthapuram, Madurai", "E80_N15" to "Vijayawada, Visakhapatnam", "E80_N20" to "Raipur, Jabalpur, Ranchi, Rourkela", "E80_N25" to "Lucknow, Kanpur, Varanasi, Prayagraj", "E85_N20" to "Kolkata, Bhubaneswar, Cuttack, Puri", "E85_N25" to "Patna, Darjeeling, Gangtok",
            "E90_N20" to "Agartala, Aizawl, Imphal", "E90_N25" to "Guwahati, Shillong, Itanagar", "E70_N25" to "Jodhpur, Bikaner, Jaisalmer", "E75_N30" to "Chandigarh, Shimla, Leh, Amritsar", "E70_N30" to "Srinagar, Jammu", "E65_N20" to "Bhuj, Dwarka", "E90_N10" to "Andaman Islands", "E70_N10" to "Lakshadweep", "E95_N25" to "Dibrugarh, Tezu")
    }
}

/** Decides who works out a route: the server, which knows street names and lanes, or the phone. */
object Ways {
    var local: Local? = null

    fun routes(stops: List<Place>, mode: Mode, o: Services.Options, alternatives: Int = 2, heading: Double? = null): List<Route> {
        val l = local?.takeIf { it.covers(stops) }
        // Only the rules on the phone keep two-wheelers off expressways and the flyovers where they are banned.
        if (mode == Mode.BIKE && l != null) {
            val r = l.routes(stops, mode, o, alternatives, heading)
            val told = try { Services.narrate(r[0]) } catch (e: IOException) { null }
            return if (told == null) r else listOf(told) + r.drop(1)
        }
        return try { Services.routes(stops, mode, o, alternatives, heading) } catch (e: IOException) { if (l == null || e is Services.NoRoute && !e.busy) throw e else l.routes(stops, mode, o, alternatives, heading) }
    }
}
