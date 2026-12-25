package app.naksha.store

import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject

/** Saved places, treks and settings in one file. Keys and the sign-in to OpenStreetMap are never in it. */
object Backup {
    private val SKIP = setOf("camera", "bells", "asked", "refused", "saved", "diary")

    fun write(p: Prefs, treks: Treks, days: Days?): String {
        val s = JSONObject()
        for ((k, v) in p.everything()) if (k !in SKIP && (v is Boolean || v is String)) s.put(k, v)
        val j = JSONObject().put("app", "Naksha").put("kind", "backup").put("version", 1).put("time", System.currentTimeMillis()).put("settings", s).put("saved", JSONArray(p.saved.map { it.json() }))
        j.put("treks", JSONArray(treks.all().mapNotNull { e -> try { JSONObject().put("name", e.name).put("own", e.own).put("given", e.given).put("t", e.time).put("gpx", treks.file(e.file).readText()) } catch (x: java.io.IOException) { null } }))
        if (days != null) j.put("days", JSONObject().also { d -> for (x in days.days()) d.put(x, days.raw(x)) })
        return j.toString()
    }

    class Found(val places: Int, val treks: Int, val days: Int, val time: Long, internal val j: JSONObject)
    fun look(s: String): Found? = try { JSONObject(s).takeIf { it.str("app") == "Naksha" && it.optJSONArray("saved") != null }?.let { Found(it.getJSONArray("saved").length(), it.optJSONArray("treks")?.length() ?: 0, it.optJSONObject("days")?.length() ?: 0, it.optLong("time"), it) } } catch (e: org.json.JSONException) { null }

    /** Adds what is missing here. What you already have stays; settings are taken over. Returns how many places and treks are new. */
    fun restore(f: Found, p: Prefs, treks: Treks, days: Days?): Pair<Int, Int> {
        f.j.optJSONObject("settings")?.let { s -> for (k in s.keys()) if (k !in SKIP) when (val v = s.get(k)) { is Boolean -> p.flag(k, false, v); is String -> p.put(k, v) } }
        p.again()
        val n = p.add(f.j.getJSONArray("saved").objects().map(Place::of).filter { it.at.ok() })
        val have = treks.all().map { it.name to it.meters.toInt() }.toHashSet()
        var t = 0
        for (x in (f.j.optJSONArray("treks") ?: JSONArray()).objects()) {
            val g = try { Gpx.read(x.str("gpx"), x.str("name")) } catch (e: Exception) { null }?.named(x.str("name")) ?: continue
            if (g.name to g.meters.toInt() in have) continue
            val e = treks.save(g, x.optBoolean("own"), x.optLong("t"))
            if (x.str("given").isNotEmpty()) treks.given(e.file, x.str("given"))
            t++
        }
        if (days != null) f.j.optJSONObject("days")?.let { d -> for (k in d.keys()) days.put(k, d.getString(k)) }
        return n to t
    }
}
