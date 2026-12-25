package app.naksha.core

import org.json.JSONArray
import org.json.JSONObject

/** Anything that can be shown on a place card. */
data class Place(
    val name: String,
    val at: LL,
    val kind: String = "",          // OpenStreetMap value, for example "restaurant"
    val address: String = "",
    val osm: String = "",           // "N123", "W123" or "R123"
    val tags: Map<String, String> = emptyMap(),
    val box: Box? = null,
    val role: String = "",          // "home", "work", "park" or "star" for saved places
    val list: String = "",          // the list a saved place is in
    val note: String = "",
) {
    val key get() = osm.ifEmpty { "%.5f,%.5f".format(java.util.Locale.US, at.lat, at.lon) }

    fun json(): JSONObject = JSONObject().put("n", name).put("y", at.lat).put("x", at.lon).put("k", kind).put("a", address).put("o", osm).put("r", role).put("l", list).put("t", note)

    companion object {
        fun of(j: JSONObject) = Place(j.optString("n"), LL(j.optDouble("y"), j.optDouble("x")), j.optString("k"), j.optString("a"), j.optString("o"), role = j.optString("r"), list = j.optString("l"), note = j.optString("t"))
    }
}

enum class Mode(val costing: String, val label: String) {
    MIX("", "Best"), CAR("auto", "Car"), BIKE("motorcycle", "Two-wheeler"), WALK("pedestrian", "Walk"), CYCLE("bicycle", "Cycle"), TRAIN("", "Train"), BUS("", "Bus");
    val road get() = this != TRAIN && this != BUS && this != MIX
    val driving get() = this == CAR || this == BIKE
}

/** One lane before a turn. The bits of [ways] say where it leads, [use] is the part of them that the route follows. */
class Lane(val ways: Int, val use: Int)

class Step(
    val type: Int, val text: String, val alert: String, val pre: String, val post: String,
    val street: String, val meters: Double, val seconds: Double, val begin: Int, val end: Int, val exit: Int, val toll: Boolean,
    val lanes: List<Lane> = emptyList(),
)

class Route(
    val mode: Mode, val meters: Double, val seconds: Double, val line: List<LL>, val steps: List<Step>,
    val toll: Boolean, val ferry: Boolean, val highway: Boolean, val stops: List<Place>, val heights: List<Double>, val legEnds: List<Int>,
    val journey: Trains.Journey? = null,
    /** Points of the line that are speed breakers. */
    val bumps: List<Int> = emptyList(),
    /** Worked out on the phone. */
    val offline: Boolean = false,
    times: DoubleArray? = null,
    val bus: BusTrip? = null,
    val door: Door.Trip? = null,
    /** Where each bus of a bus trip runs. */
    val parts: List<List<LL>> = emptyList(),
) {
    /** Distance from the start to each point of the line. */
    val along = DoubleArray(line.size).also { for (i in 1 until line.size) it[i] = it[i - 1] + Geo.meters(line[i - 1], line[i]) }

    /** Seconds from the start to each point of the line. */
    val secs: DoubleArray = times ?: DoubleArray(line.size).also { t ->
        for (x in steps) {
            val a = x.begin.coerceIn(0, line.size - 1)
            val b = x.end.coerceIn(a, line.size - 1)
            val m = along[b] - along[a]
            for (i in a + 1..b) t[i] = t[a] + if (m > 0) x.seconds * (along[i] - along[a]) / m else 0.0
        }
        for (i in 1 until t.size) if (t[i] < t[i - 1]) t[i] = t[i - 1]
    }

    fun copy(steps: List<Step> = this.steps, bumps: List<Int> = this.bumps) = Route(mode, meters, seconds, line, steps, toll, ferry, highway, stops, heights, legEnds, journey, bumps, offline, secs, bus, door, parts)

    /** The road that carries most of the way, to tell two routes apart. */
    val via: String = steps.filter { it.street.isNotEmpty() }.groupBy { it.street }.maxByOrNull { e -> e.value.sumOf { it.meters } }?.key ?: ""

    /** Total climb in metres, ignoring wiggles under 3 m. */
    val climb: Double by lazy {
        var up = 0.0
        var low = heights.firstOrNull() ?: 0.0
        for (h in heights) if (h > low + 3) { up += h - low; low = h } else if (h < low) low = h
        up
    }
}

/** The address without the name in it, which stands above already. What it is, if there is no address. */
val Place.whereabouts: String get() = address.split(", ").filter { it.isNotBlank() && !it.equals(name, true) }.distinct().joinToString(", ").ifEmpty { Kinds.name(kind).takeIf { it != name } ?: "" }

object Kinds {
    private val names = mapOf(
        "fast_food" to "Fast food", "place_of_worship" to "Place of worship", "fuel" to "Petrol pump", "atm" to "ATM", "bus_stop" to "Bus stop", "station" to "Station", "halt" to "Station",
        "yes" to "", "residential" to "Street", "house" to "Address", "tertiary" to "Road", "secondary" to "Road", "primary" to "Road", "trunk" to "Highway", "motorway" to "Expressway", "unclassified" to "Road", "service" to "Lane",
        "administrative" to "Area", "suburb" to "Neighbourhood", "neighbourhood" to "Neighbourhood", "quarter" to "Neighbourhood", "convenience" to "Shop", "doityourself" to "Hardware shop", "aerodrome" to "Airport", "footway" to "Footpath",
        "pin" to "Dropped pin", "me" to "Your location", "minor" to "Road", "living_street" to "Street", "railway" to "Station", "lodging" to "Hotel", "grocery" to "Groceries", "attraction" to "Sight", "mall" to "Shopping mall",
    )
    fun name(kind: String): String = names[kind] ?: kind.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)
fun JSONObject.strings(): Map<String, String> = keys().asSequence().associateWith { str(it) }
