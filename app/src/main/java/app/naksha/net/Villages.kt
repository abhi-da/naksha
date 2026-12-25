package app.naksha.net

import app.naksha.core.*
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Towns, villages and hamlets of India out of GeoNames (CC BY 4.0). OpenStreetMap misses many of them. The list is fetched
 * once, if you want it, and searched on the phone.
 */
class Villages(private val dir: File) {
    private val list = File(dir, "villages.tsv")
    private val areas = File(dir, "villages.json")
    @Volatile var done = 0L; private set
    @Volatile var busy = false; private set
    @Volatile private var names: Map<String, String>? = null
    val here get() = list.exists() && areas.exists()
    val size get() = list.length()

    /** Fetches and packs the list. Runs in the background; call it from there. */
    fun fetch() {
        if (busy) return
        busy = true
        done = 0
        try {
            val c = Http.open(URL, 12000, 30000)
            try {
                if (c.responseCode >= 400) throw HttpError(c.responseCode, "")
                pack(object : FilterInputStream(c.inputStream) {
                    override fun read(b: ByteArray, o: Int, l: Int): Int { val n = super.read(b, o, l); if (n > 0) done += n; return n }
                })
            } finally { c.disconnect() }
        } finally { busy = false }
    }

    /** Takes what is needed out of the zip file, line by line. */
    fun pack(zip: InputStream) {
        dir.mkdirs()
        val new = File(dir, "villages.new")
        val area = JSONObject()
        var n = 0
        ZipInputStream(zip).use { z ->
            var e = z.nextEntry
            while (e != null && e.name != "IN.txt") e = z.nextEntry
            if (e == null) throw IOException("not the list of India")
            new.bufferedWriter().use { w ->
                val r = z.bufferedReader()
                while (true) { val f = (r.readLine() ?: break).split('\t'); if (f.size > 14) n += line(f, w, area) }
            }
        }
        if (n == 0) { new.delete(); throw IOException("the list is empty") }
        areas.writeText(area.toString())
        if (!new.renameTo(list)) throw IOException("no room")
        names = null
    }

    private fun line(f: List<String>, w: BufferedWriter, area: JSONObject): Int {
        when (f[7]) { "ADM1" -> area.put(f[10], f[2].removePrefix("State of ")); "ADM2" -> area.put(f[10] + "." + f[11], f[2]); "ADM3" -> area.put(f[10] + "." + f[11] + "." + f[12], f[2]) }
        if (f[6] != "P" || f[7] in GONE) return 0
        val k = key(f[1])
        if (k.isEmpty()) return 0
        val rest = "\t${f[1]}\t${f[10]}.${f[11]}.${f[12]}\t${f[4]}\t${f[5]}\n"
        // Other spellings lead to the same place.
        for (x in (listOf(k) + f[3].split(',').filter { it.length in 3..40 && it.all { c -> c.code < 0x250 } }.map(::key).filter { it.length > 2 }).distinct().take(4)) w.write(x + rest)
        return 1
    }

    fun drop() { list.delete(); areas.delete(); names = null }

    private fun area(code: String): String {
        val m = names ?: JSONObject(areas.readText()).strings().also { names = it }
        val (a, b, c) = code.split('.')
        return listOf(m["$a.$b.$c"], m["$a.$b"], m[a]).mapNotNull { it?.ifEmpty { null } }.distinct().joinToString(", ")
    }

    /** "Sonajore, Banka": first the name, then where it is. Spelling need not be exact. */
    fun find(q: String, near: LL?): List<Place> {
        if (!here) return emptyList()
        val part = q.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val w = (part.firstOrNull() ?: return emptyList()).split(' ').filter { it.isNotEmpty() }
        val rest = part.drop(1).map(::key).filter { it.isNotEmpty() }
        // Without a comma the last words may be the district.
        val tries = listOf(w.joinToString(" ") to rest) + (w.size - 1 downTo 1).map { i -> w.take(i).joinToString(" ") to w.drop(i).map(::key).filter { it.length > 2 } + rest }
        for ((i, t) in tries.withIndex()) { val v = scan(t.first, t.second, near, i > 0); if (v.isNotEmpty()) return v }
        return emptyList()
    }

    private class Hit(val p: Place, val score: Double)
    private fun scan(name: String, where: List<String>, near: LL?, strict: Boolean): List<Place> {
        val k = key(name)
        if (k.length < 3) return emptyList()
        val out = ArrayList<Hit>()
        list.bufferedReader().use { r ->
            while (true) {
                val s = r.readLine() ?: break
                if (s[0] != k[0]) continue
                val e = s.indexOf('\t')
                val d = if (e == k.length && s.startsWith(k)) 0 else if (e > k.length && s.startsWith(k)) 1 else if (k.length > 5 && Math.abs(e - k.length) < 2 && close(k, s, e)) 2 else continue
                if (d > 0 && out.size > 3000) continue
                val f = s.split('\t')
                val at = LL(f[3].toDoubleOrNull() ?: continue, f[4].toDoubleOrNull() ?: continue)
                val a = area(f[2])
                val in_ = if (where.isEmpty()) 0 else { val x = a.split(", ").map(::key); where.count { o -> x.any { it == o || o.length > 3 && it.startsWith(o) } } }
                if (strict && in_ == 0) continue
                out += Hit(Place(f[1], at, "village", a, tags = mapOf("from" to FROM)), d * 10.0 - in_ * 15 + (near?.let { Math.sqrt(Geo.meters(it, at) / 1000) / 5 } ?: 0.0))
            }
        }
        return out.sortedBy { it.score }.map { it.p }.distinctBy { it.key }.take(12)
    }

    /** At most one letter differs. */
    private fun close(a: String, s: String, n: Int): Boolean {
        var i = 0
        while (i < a.length && i < n && a[i] == s[i]) i++
        var x = a.length; var y = n
        while (x > i && y > i && a[x - 1] == s[y - 1]) { x--; y-- }
        return x - i <= 1 && y - i <= 1
    }

    companion object {
        const val URL = "https://download.geonames.org/export/dump/IN.zip"
        const val BYTES = 15_000_000L
        const val FROM = "geonames"
        private val GONE = setOf("PPLH", "PPLQ", "PPLW", "PPLCH")
        fun from(p: Place) = p.tags["from"] == FROM

        /** The bones of a name. Sonajore, Sonajor and Sonaajor are one. */
        fun key(s: String): String {
            var t = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it in 'a'..'z' }
            for ((a, b) in listOf("chh" to "c", "ph" to "f", "th" to "t", "dh" to "d", "kh" to "k", "gh" to "g", "bh" to "b", "jh" to "j", "ch" to "c", "sh" to "s", "aa" to "a", "ee" to "i", "oo" to "u", "w" to "v", "z" to "j", "q" to "k", "y" to "i")) t = t.replace(a, b)
            t = t.replace(Regex("(.)\\1+"), "$1")
            return t.trimEnd('a', 'e', 'i', 'o', 'u').ifEmpty { t }
        }
    }
}
