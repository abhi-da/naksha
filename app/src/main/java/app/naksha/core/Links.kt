package app.naksha.core

import java.net.URLDecoder
import kotlin.math.abs
import kotlin.math.floor

/** Reads places out of text: coordinates, geo: links, Google Maps, Apple Maps and OpenStreetMap links, Plus Codes. */
object Links {
    class Found(val at: LL? = null, val label: String = "", val query: String = "", val resolve: String = "")

    private const val N = """(-?\d{1,3}\.\d+)"""

    fun read(text: String, near: LL? = null): Found? {
        val t = text.trim()
        if (t.startsWith("geo:", true)) return geo(t)
        val url = Regex("""https?://\S+""").find(t)?.value
        if (url != null) return link(url)
        coordinates(t)?.let { return Found(it) }
        plus(t, near)?.let { return Found(it, label = t) }
        return null
    }

    private fun pair(a: String, b: String): LL? {
        val p = LL(a.toDoubleOrNull() ?: return null, b.toDoubleOrNull() ?: return null)
        return if (p.ok()) p else null
    }

    private fun coordinates(t: String): LL? {
        Regex("""^\(?\s*(-?\d{1,3}(?:\.\d+)?)\s*°?\s*([NSns])?\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)\s*°?\s*([EWew])?\s*\)?$""").matchEntire(t)?.let {
            val (a, ns, b, ew) = it.destructured
            if (!a.contains('.') && !b.contains('.')) return null
            return pair((if (ns.equals("s", true)) "-" else "") + a, (if (ew.equals("w", true)) "-" else "") + b)
        }
        // 19°09'18.0"N 72°50'58.2"E
        val d = Regex("""(\d{1,3})°\s*(\d{1,2})['′]\s*([\d.]+)["″]?\s*([NSEWnsew])""").findAll(t).toList()
        if (d.size == 2) {
            val v = d.map { m -> val (g, mi, s, h) = m.destructured; (g.toDouble() + mi.toDouble() / 60 + s.toDouble() / 3600) * if (h.uppercase() in "SW") -1 else 1 }
            return LL(v[0], v[1]).takeIf { it.ok() }
        }
        return null
    }

    private fun geo(t: String): Found? {
        val body = t.substring(4)
        val q = Regex("""[?&]q=([^&]*)""").find(body)?.groupValues?.get(1)?.let(::dec) ?: ""
        val base = Regex("""^$N,$N|^(-?\d+),(-?\d+)""").find(body)?.let { m -> pair(m.groupValues[1].ifEmpty { m.groupValues[3] }, m.groupValues[2].ifEmpty { m.groupValues[4] }) }
        Regex("""^\s*$N,\s*$N\s*(?:\((.*)\))?$""").find(q)?.let { m -> pair(m.groupValues[1], m.groupValues[2])?.let { return Found(it, m.groupValues[3]) } }
        if (base != null) return Found(base, q)
        return if (q.isNotEmpty()) Found(query = q) else null
    }

    private fun link(u: String): Found? {
        val s = dec(u)
        val host = Regex("""https?://([^/?#]+)""").find(u)?.groupValues?.get(1)?.lowercase() ?: return null
        if (host.endsWith("goo.gl") || host == "g.co" || host.endsWith("maps.app.goo.gl")) return Found(resolve = u)
        val label = Regex("""/maps/(?:place|search)/([^/@?]+)""").find(u)?.groupValues?.get(1)?.let(::dec)?.takeIf { coordinates(it) == null } ?: ""
        if (host.contains("openstreetmap")) {
            Regex("""mlat=$N.*?mlon=$N""").find(s)?.let { m -> return Found(pair(m.groupValues[1], m.groupValues[2])) }
            Regex("""#map=[\d.]+/$N/$N""").find(s)?.let { m -> return Found(pair(m.groupValues[1], m.groupValues[2])) }
            return null
        }
        // The pin itself first (!3d…!4d…), then a coordinate search, then the middle of the view.
        for (r in listOf("""!3d$N!4d$N""", """[?&](?:q|query|ll|daddr|destination|center|sll)=(?:loc:)?\s*$N,\s*\+?$N""", """/(?:place|search|dir)/(?:[^/]*/)*$N,\s*\+?$N""", """@$N,$N"""))
            Regex(r).findAll(s).lastOrNull()?.let { m -> pair(m.groupValues[1], m.groupValues[2])?.let { return Found(it, label) } }
        val q = Regex("""[?&](?:q|query|daddr|destination)=([^&#]+)""").find(u)?.groupValues?.get(1)?.let(::dec) ?: label
        return if (q.isNotEmpty()) Found(query = q) else null
    }

    private fun dec(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (e: IllegalArgumentException) { s }

    // Plus Codes (Open Location Code) ------------------------------------------------------------
    private const val A = "23456789CFGHJMPQRVWX"

    fun plus(text: String, near: LL?): LL? {
        val m = Regex("""^([$A]{2,8})\+([$A]{2,3})(?:[\s,]+.*)?$""", RegexOption.IGNORE_CASE).matchEntire(text.trim()) ?: return null
        val head = m.groupValues[1].uppercase()
        val tail = m.groupValues[2].uppercase()
        if (head.length % 2 == 1) return null
        if (head.length == 8) return area(head + tail)
        near ?: return null
        val missing = 8 - head.length
        val full = encode(near).substring(0, missing) + head + tail
        val p = area(full) ?: return null
        val size = when (missing) { 2 -> 20.0; 4 -> 1.0; else -> .05 }
        fun shift(v: Double, ref: Double) = when { v - ref > size / 2 -> v - size; ref - v > size / 2 -> v + size; else -> v }
        return LL(shift(p.lat, near.lat), shift(p.lon, near.lon))
    }

    private fun area(code: String): LL? {
        var lat = -90.0
        var lon = -180.0
        var size = 20.0
        for (i in 0 until 10 step 2) {
            lat += A.indexOf(code[i]) * size
            lon += A.indexOf(code[i + 1]) * size
            if (i < 8) size /= 20
        }
        return LL(lat + size / 2, lon + size / 2).takeIf { it.ok() }
    }

    fun encode(p: LL): String {
        var lat = ((p.lat + 90).coerceIn(0.0, 179.99999) * 8000 + 1e-6).let { floor(it).toLong() }
        var lon = ((p.lon + 180) * 8000 + 1e-6).let { floor(it).toLong() }
        val c = CharArray(10)
        for (i in 4 downTo 0) {
            c[i * 2] = A[abs(lat % 20).toInt()]
            c[i * 2 + 1] = A[abs(lon % 20).toInt()]
            lat /= 20
            lon /= 20
        }
        return String(c)
    }

    fun plusCode(p: LL) = encode(p).let { it.substring(0, 8) + "+" + it.substring(8) }
}
