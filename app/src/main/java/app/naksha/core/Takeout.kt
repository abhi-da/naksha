package app.naksha.core

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.atan2
import kotlin.math.hypot

/** Reads the lists of saved places that Google hands out through Takeout: the whole zip file, one list (CSV) or the starred places (JSON). */
object Takeout {
    /** [at] is exact. [near] is only the district, read out of the number of the place. */
    class Item(val name: String, val note: String, val list: String, val at: LL?, val near: LL?, val address: String = "")

    fun read(file: String, b: ByteArray): List<Item> {
        if (b.size > 3 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) {
            val out = ArrayList<Item>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(b)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name
                    if (e.isDirectory || !(n.endsWith(".csv", true) || n.endsWith(".json", true) && Regex("(?i)(saved|label|starred)").containsMatchIn(n.substringAfterLast('/')))) continue
                    val o = ByteArrayOutputStream()
                    val buf = ByteArray(32768)
                    while (true) { val k = z.read(buf); if (k < 0) break; o.write(buf, 0, k); total += k; if (o.size() > 20_000_000 || total > 80_000_000) throw java.io.IOException("too big") }
                    out += try { read(n.substringAfterLast('/'), o.toByteArray()) } catch (x: IllegalArgumentException) { emptyList() }
                }
            }
            return tidy(out)
        }
        val s = b.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val list = title(file)
        return tidy(if (s.trimStart().startsWith("{")) json(s, list) else csv(s, list))
    }

    private fun tidy(l: List<Item>) = l.distinctBy { it.name.lowercase() + "|" + it.list + "|" + (it.at ?: it.near) }

    /** The names Google gives its own lists. */
    fun title(file: String): String {
        val n = file.substringBeforeLast('.').replace(Regex("\\(\\d+\\)$"), "").trim()
        return when (n.lowercase()) { "favorite places", "favourite places", "favorites", "favourites" -> "Favourites"; "want to go" -> "Want to go"; "saved places", "starred places" -> "Starred"; "labeled places", "labelled places" -> "Labelled"; else -> n.take(60).ifEmpty { "Google Maps" } }
    }

    private fun json(s: String, list: String): List<Item> {
        val f = try { JSONObject(s).optJSONArray("features") } catch (e: org.json.JSONException) { null } ?: throw IllegalArgumentException("not a list of places")
        return f.objects().mapNotNull { x ->
            val p = x.optJSONObject("properties") ?: return@mapNotNull null
            val l = p.optJSONObject("location") ?: p.optJSONObject("Location")
            val c = x.optJSONObject("geometry")?.optJSONArray("coordinates")
            val url = p.str("google_maps_url").ifEmpty { p.str("Google Maps URL") }
            val g = l?.optJSONObject("Geo Coordinates")
            val at = (if (c != null && c.length() > 1) LL(c.optDouble(1, 0.0), c.optDouble(0, 0.0)) else null)?.takeIf(::real) ?: g?.let { LL(it.str("Latitude").toDoubleOrNull() ?: 0.0, it.str("Longitude").toDoubleOrNull() ?: 0.0) }?.takeIf(::real) ?: place(url)
            val name = p.str("name").ifEmpty { l?.str("name") ?: "" }.ifEmpty { l?.str("Business Name") ?: "" }.ifEmpty { p.str("Title") }.ifEmpty { named(url) }
            val address = p.str("address").ifEmpty { l?.str("address") ?: "" }.ifEmpty { l?.str("Address") ?: "" }
            if (name.isEmpty() && at == null) null else Item(name.ifEmpty { "Pin" }, p.str("Comment"), list, at, district(url), address)
        }
    }

    /** Rows of a CSV file. A cell in quotation marks may hold commas and new lines. */
    fun rows(s: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (quoted) { if (c == '"') { if (i + 1 < s.length && s[i + 1] == '"') { cell.append('"'); i++ } else quoted = false } else cell.append(c) }
            else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(cell.toString()); cell.setLength(0) }
                '\r' -> {}
                '\n' -> { row.add(cell.toString()); cell.setLength(0); out += row; row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); out += row }
        return out.filter { r -> r.any { it.isNotBlank() } }
    }

    private fun csv(s: String, list: String): List<Item> {
        val r = rows(s)
        // The heading may be in another language, and a line about the list may stand before it. The addresses give the column away.
        val url = r.firstNotNullOfOrNull { x -> x.indexOfFirst { it.trim().startsWith("https://www.google.") || it.trim().startsWith("https://maps.google.") || it.trim().startsWith("http://maps.google") }.takeIf { it >= 0 } } ?: throw IllegalArgumentException("not a list from Google Maps")
        val head = r.takeWhile { it.getOrNull(url)?.trim()?.startsWith("http") != true }.lastOrNull { it.size > url }?.map { it.trim().lowercase() } ?: emptyList()
        fun at(vararg n: String) = head.indexOfFirst { it in n }
        val note = at("note"); val comment = at("comment"); val name = at("title").let { if (it < 0) 0 else it }
        return r.filter { it.getOrNull(url)?.trim()?.startsWith("http") == true }.mapNotNull { x ->
            val u = x[url].trim()
            val t = x.getOrNull(name)?.trim().orEmpty().ifEmpty { named(u) }
            val p = place(u)
            if (t.isEmpty() && p == null) null else Item(t.ifEmpty { "Pin" }, listOf(x.getOrNull(note), x.getOrNull(comment)).mapNotNull { it?.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), list, p, district(u))
        }
    }

    private fun real(p: LL) = p.ok() && (Math.abs(p.lat) > .0001 || Math.abs(p.lon) > .0001)
    private fun place(url: String): LL? = if (url.isEmpty()) null else Regex("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)").find(url)?.let { LL(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }?.takeIf(::real) ?: Regex("/maps/search/(-?\\d+\\.\\d+),\\+?(-?\\d+\\.\\d+)").find(url)?.let { LL(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }?.takeIf(::real) ?: Regex("[?&]q=(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)").find(url)?.let { LL(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }?.takeIf(::real)
    private fun named(url: String) = Regex("/maps/place/([^/@]+)").find(url)?.let { try { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8") } catch (e: IllegalArgumentException) { "" } }?.takeIf { !it.startsWith("data=") } ?: ""

    /** The first half of the number of a place is a cell on the globe. It is right to a few kilometres, which is enough to look for the name there. */
    fun district(url: String): LL? = Regex("0x([0-9a-f]{12,16}):0x").find(url)?.let { cell(it.groupValues[1].padStart(16, '0')) }

    fun cell(hex: String): LL? {
        val id = hex.toULongOrNull(16)?.toLong() ?: return null
        val face = (id ushr 61).toInt()
        if (face > 5) return null
        val ij = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(0, 2, 3, 1), intArrayOf(3, 2, 0, 1), intArrayOf(3, 1, 0, 2))
        val turn = intArrayOf(1, 0, 0, 3)
        var o = face and 1
        var i = 0L
        var j = 0L
        for (k in 0 until 30) { val b = ((id ushr (59 - 2 * k)) and 3).toInt(); val x = ij[o][b]; i = i shl 1 or (x shr 1).toLong(); j = j shl 1 or (x and 1).toLong(); o = o xor turn[b] }
        fun f(x: Long): Double { val s = (x + .5) / (1 shl 30); return if (s >= .5) (4 * s * s - 1) / 3 else (1 - 4 * (1 - s) * (1 - s)) / 3 }
        val u = f(i); val v = f(j)
        val (x, y, z) = when (face) { 0 -> Triple(1.0, u, v); 1 -> Triple(-u, 1.0, v); 2 -> Triple(-u, -v, 1.0); 3 -> Triple(-1.0, -v, -u); 4 -> Triple(v, -1.0, -u); else -> Triple(v, u, -1.0) }
        return LL(Math.toDegrees(atan2(z, hypot(x, y))), Math.toDegrees(atan2(y, x)))
    }
}
