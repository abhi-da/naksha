package app.naksha.core

import kotlin.math.max
import kotlin.math.roundToInt

/** Meter fares of autos and taxis, as the authorities have fixed them. Where no current rate could be confirmed there is none. */
object Fares {
    /** [first] rupees cover [upTo] km, then [per] rupees a km. [night]: per cent more between the hours [from] and [to]. */
    class Rate(val vehicle: String, val first: Double, val upTo: Double, val per: Double, val night: Int = 0, val from: Int = 0, val to: Int = 5, val second: Pair<Double, Double>? = null) {
        fun day(km: Double): Double {
            val s = second
            if (km <= upTo) return first
            return if (s != null) (if (km <= s.first) s.second else s.second + (km - s.first) * per) else first + (km - upTo) * per
        }
        fun atNight(minute: Int): Boolean { val h = Math.floorMod(minute, 1440) / 60; return night > 0 && if (from < to) h in from until to else h >= from || h < to }
        fun price(meters: Double, minute: Int): Int = (day(max(0.0, meters) / 1000) * (if (atNight(minute)) 1 + night / 100.0 else 1.0)).roundToInt()
    }
    class Area(val name: String, val since: String, val rates: List<Rate>, val note: String = "", val boxes: List<Box>, val not: List<Box> = emptyList()) { operator fun contains(p: LL) = boxes.any { p in it } && not.none { p in it } }

    private fun b(s: Double, w: Double, n: Double, e: Double) = Box(s, w, n, e)
    private fun auto(first: Number, upTo: Double, per: Double, night: Int = 0, from: Int = 0, to: Int = 5) = Rate("Auto", first.toDouble(), upTo, per, night, from, to)
    private fun taxi(first: Number, upTo: Double, per: Double, night: Int = 0, from: Int = 0, to: Int = 5, second: Pair<Double, Double>? = null, name: String = "Taxi") = Rate(name, first.toDouble(), upTo, per, night, from, to, second)

    val areas = listOf(
        Area("Mumbai region", "1 September 2026", listOf(auto(27, 1.5, 18.22, 25), taxi(33, 1.5, 21.90, 25)), "Autos do not run south of Mahim and Sion.", listOf(b(18.70, 72.70, 19.60, 73.35))),
        Area("Pune and Pimpri-Chinchwad", "1 September 2026", listOf(auto(30, 1.5, 20.0, 25)), "", listOf(b(18.35, 73.60, 18.80, 74.10))),
        Area("Delhi", "January 2023", listOf(auto(30, 1.5, 11.0, 25, 23, 5), taxi(40, 1.0, 17.0, 25, 23, 5), taxi(40, 1.0, 20.0, 25, 23, 5, name = "AC taxi")), "Gurugram and Noida have rates of their own.", listOf(b(28.40, 76.84, 28.89, 77.35)), listOf(b(28.30, 76.80, 28.50, 77.11), b(28.40, 77.30, 28.62, 77.60))),
        Area("Bengaluru", "1 August 2025", listOf(auto(36, 2.0, 18.0, 50, 22, 5)), "", listOf(b(12.80, 77.38, 13.18, 77.80))),
        Area("Mangaluru and Dakshina Kannada", "1 September 2026", listOf(auto(40, 1.5, 20.0, 50, 22, 5)), "", listOf(b(12.76, 74.75, 13.20, 75.60))),
        Area("Tamil Nadu", "27 October 2026", listOf(auto(50, 1.8, 25.0, 50, 22, 5)), "Meters are still being changed; drivers must show a fare card until then. Hill roads cost more.",
            listOf(b(12.75, 79.95, 13.35, 80.35), b(10.85, 76.88, 11.15, 77.42), b(9.80, 78.00, 10.02, 78.25), b(10.70, 78.60, 10.92, 78.82), b(11.55, 78.02, 11.78, 78.28), b(8.62, 77.60, 8.82, 77.85), b(12.82, 79.02, 13.02, 79.25), b(11.28, 77.62, 11.42, 77.80))),
        Area("Telangana", "2 October 2026", listOf(auto(30, 1.6, 14.0, 50, 23, 5)), "Many autos here do not use the meter.", listOf(b(17.10, 78.05, 17.75, 78.85), b(17.85, 79.38, 18.12, 79.78), b(18.35, 79.02, 18.52, 79.22), b(18.58, 77.98, 18.76, 78.22), b(17.16, 80.05, 17.34, 80.25))),
        Area("Gujarat cities", "2026", listOf(auto(25, 1.2, 20.0)), "A night charge, where there is one, is not counted.", listOf(b(22.88, 72.40, 23.35, 72.78), b(21.05, 72.68, 21.32, 72.98), b(22.18, 73.08, 22.42, 73.32), b(22.15, 70.68, 22.40, 70.92))),
        Area("Kerala cities", "May 2022", listOf(auto(30, 1.5, 15.0, 50, 22, 5)), "A rise to ₹40 for 1.5 km and ₹20 a km is proposed from 1 January 2027.", listOf(b(9.85, 76.18, 10.22, 76.48), b(8.38, 76.83, 8.68, 77.05), b(11.12, 75.70, 11.38, 75.92), b(10.43, 76.12, 10.62, 76.30), b(8.82, 76.55, 8.96, 76.68), b(11.82, 75.32, 11.95, 75.45))),
        Area("Chandigarh", "July 2025", listOf(auto(50, 3.0, 13.0), taxi(90, 3.0, 25.0)), "", listOf(b(30.66, 76.68, 30.81, 76.86))),
        Area("Goa", "25 September 2026", listOf(taxi(300, 3.0, 26.0, second = 8.0 to 430.0, name = "Black and yellow taxi")), "Hatchback or sedan. Tourist taxis cost more, and there may be extra charges at night.", listOf(b(14.90, 73.68, 15.80, 74.34))),
        Area("Kolkata", "2018", listOf(taxi(30, 2.0, 15.0, name = "Yellow taxi")), "An old rate that could not be confirmed as current. Autos here run fixed routes with shared seats.", listOf(b(22.40, 88.20, 22.72, 88.50))),
    )

    /** Rates you have put right yourself: "area|vehicle" to first, km, per km. */
    @Volatile var own: Map<String, Triple<Double, Double, Double>> = emptyMap()
    fun key(a: Area, r: Rate) = a.name + "|" + r.vehicle
    fun now(a: Area, r: Rate): Rate = own[key(a, r)]?.let { (f, u, p) -> Rate(r.vehicle, f, u, p, r.night, r.from, r.to) } ?: r

    fun area(p: LL) = areas.firstOrNull { p in it }
    class Quote(val vehicle: String, val rupees: Int, val night: Boolean)
    fun quotes(p: LL, meters: Double, minute: Int): List<Quote> = area(p)?.let { a -> a.rates.filter { !(it.vehicle == "Auto" && island(p)) }.map { now(a, it) }.map { Quote(it.vehicle, it.price(meters, minute), it.atNight(minute)) } } ?: emptyList()

    /** The cheapest ride with a meter for a short way: an auto, or a taxi where no autos run. */
    fun short(p: LL, meters: Double, minute: Int): Quote? = quotes(p, meters, minute).minByOrNull { it.rupees }
    /** The old town of Mumbai, where only taxis may pick you up. */
    fun island(p: LL) = p.lat in 18.88..19.037 && p.lon in 72.79..72.87

    /** BEST tickets since 9 May 2025, for the distance ridden. Reports differ for buses without AC, so this is the AC fare. */
    fun best(meters: Double): Int { val s = intArrayOf(12, 20, 30, 35, 40, 45, 50, 55, 60, 65); return s[((Math.ceil(meters / 5000)).toInt() - 1).coerceIn(0, s.size - 1)] }

    fun text(own: Map<String, Triple<Double, Double, Double>>) = org.json.JSONObject().also { j -> own.forEach { (k, v) -> j.put(k, org.json.JSONArray(listOf(v.first, v.second, v.third))) } }.toString()
    fun read(s: String): Map<String, Triple<Double, Double, Double>> = try { val j = org.json.JSONObject(s); j.keys().asSequence().associateWith { k -> j.getJSONArray(k).let { Triple(it.getDouble(0), it.getDouble(1), it.getDouble(2)) } } } catch (e: org.json.JSONException) { emptyMap() }
}
