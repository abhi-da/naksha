package app.naksha.store

import app.naksha.core.*
import org.json.JSONObject
import java.io.File

/** Your treks as GPX files on the phone, and the one being recorded, written down point by point. */
class Treks(private val dir: File) {
    class Entry(val file: String, val name: String, val meters: Double, val up: Double, val time: Long, val own: Boolean, val given: String)
    init { dir.mkdirs() }
    private val index = File(dir, "index.json")
    private val now = File(dir, "now.csv")
    private val plan = File(dir, "now.gpx")

    @Synchronized private fun read(): JSONObject = try { JSONObject(index.readText()) } catch (e: java.io.IOException) { JSONObject() } catch (e: org.json.JSONException) { JSONObject() }
    @Synchronized private fun change(f: (JSONObject) -> Unit) { val j = read(); f(j); val t = File(dir, "index.new"); t.writeText(j.toString()); t.renameTo(index) }

    fun all(): List<Entry> { val j = read(); return j.keys().asSequence().filter { File(dir, it).exists() }.map { k -> val x = j.getJSONObject(k); Entry(k, x.str("name"), x.optDouble("m"), x.optDouble("up"), x.optLong("t"), x.optBoolean("own"), x.str("given")) }.sortedByDescending { it.time }.toList() }
    fun file(e: String) = File(dir, e)
    fun open(e: Entry): Trail? = Gpx.read(file(e.file).readText(), e.name)?.named(e.name)
    fun save(t: Trail, own: Boolean, time: Long = System.currentTimeMillis()): Entry {
        val base = t.name.map { if (it.isLetterOrDigit() || it in " .-_") it else ' ' }.joinToString("").trim().replace(Regex("\\s+"), " ").take(50).ifEmpty { "Trek" }.let { if (it.equals("now", true)) "Trek now" else it }
        var f = "$base.gpx"; var n = 2
        while (File(dir, f).exists()) f = "$base ${n++}.gpx"
        File(dir, f).writeText(Gpx.write(t))
        change { it.put(f, JSONObject().put("name", t.name).put("m", t.meters).put("up", t.up).put("t", time).put("own", own)) }
        return Entry(f, t.name, t.meters, t.up, time, own, "")
    }
    fun delete(e: Entry) { file(e.file).delete(); change { it.remove(e.file) } }
    fun given(e: String, id: String) = change { j -> j.optJSONObject(e)?.put("given", id) }

    // The walk under way survives a flat battery.
    fun begin(t: Track) { now.writeText(t.name.replace('\n', ' ') + "\n"); if (t.follow != null) plan.writeText(Gpx.write(t.follow)) else plan.delete() }
    fun note(p: Track.Point) = now.appendText("${p.at.lat},${p.at.lon},${p.height},${p.time},${if (p.cut) 1 else 0}\n")
    fun end() { now.delete(); plan.delete() }
    fun unfinished(): Track? {
        if (!now.exists()) return null
        val l = now.readLines()
        val t = Track(l.firstOrNull() ?: "Trek", if (plan.exists()) Gpx.read(plan.readText()) else null)
        for (s in l.drop(1)) { val f = s.split(","); if (f.size == 5) t.add(Track.Point(LL(f[0].toDoubleOrNull() ?: continue, f[1].toDoubleOrNull() ?: continue), f[2].toDoubleOrNull() ?: Double.NaN, f[3].toLongOrNull() ?: continue, f[4] == "1")) }
        if (t.points.size < 2) { end(); return null }
        t.paused = true
        return t
    }
}
