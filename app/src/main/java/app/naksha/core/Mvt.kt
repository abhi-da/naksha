package app.naksha.core

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/** Pulls the named things out of a vector tile, so that saved areas can be searched without a connection. */
object Mvt {
    class Named(val name: String, val kind: String, val at: LL, val layer: String)

    private class Buf(val b: ByteArray, var p: Int, val end: Int) {
        val more get() = p < end
        fun v(): Long { var r = 0L; var s = 0; while (true) { val x = b[p++].toInt(); r = r or ((x and 127).toLong() shl s); if (x >= 0) return r; s += 7 } }
        fun sub(): Buf { val n = v().toInt(); val s = Buf(b, p, p + n); p += n; return s }
        fun skip(w: Int) { when (w) { 0 -> v(); 1 -> p += 8; 2 -> { val n = v().toInt(); p += n }; 5 -> p += 4; else -> throw IllegalArgumentException("wire $w") } }
        fun fixed(n: Int): Long { var r = 0L; for (i in 0 until n) r = r or ((b[p++].toLong() and 255) shl (8 * i)); return r }
        fun text() = String(b, p, end - p, Charsets.UTF_8)
    }

    class Road(val name: String, val line: List<LL>)

    /** The named roads of a tile. */
    fun roads(data: ByteArray, z: Int, x: Int, y: Int): List<Road> {
        val out = ArrayList<Road>()
        val t = Buf(data, 0, data.size)
        while (t.more) { val h = t.v().toInt(); if (h == 26) layer(t.sub(), z, x, y, ArrayList(), out) else t.skip(h and 7) }
        return out
    }

    /** One point with all its details. [id] is the number the tile gives it, or 0. */
    class Spot(val id: Long, val tags: Map<String, String>, val at: LL)

    /** Every point of one layer, named or not. */
    fun spots(data: ByteArray, z: Int, x: Int, y: Int, layer: String): List<Spot> {
        val out = ArrayList<Spot>()
        val t = Buf(data, 0, data.size)
        val n = (1 shl z).toDouble()
        while (t.more) {
            val h = t.v().toInt()
            if (h != 26) { t.skip(h and 7); continue }
            val l = t.sub()
            var name = ""
            var extent = 4096.0
            val keys = ArrayList<String>()
            val values = ArrayList<String>()
            val features = ArrayList<Buf>()
            while (l.more) {
                val k = l.v().toInt()
                when (k shr 3) { 1 -> name = l.sub().text(); 2 -> features += l.sub(); 3 -> keys += l.sub().text(); 4 -> values += value(l.sub()); 5 -> extent = l.v().toDouble(); else -> l.skip(k and 7) }
            }
            if (name != layer) continue
            for (f in features) {
                var id = 0L
                var at: LL? = null
                val a = HashMap<String, String>()
                while (f.more) {
                    val k = f.v().toInt()
                    when (k) {
                        8 -> id = f.v()
                        18 -> f.sub().let { while (it.more) { val i = it.v().toInt(); val j = it.v().toInt(); if (i < keys.size && j < values.size) a[keys[i]] = values[j] } }
                        34 -> f.sub().let { g -> if (g.more && (g.v().toInt() and 7) == 1) { val px = zig(g.v()); val py = zig(g.v()); at = LL(Math.toDegrees(atan(sinh(PI * (1 - 2 * (y + py / extent) / n)))), (x + px / extent) / n * 360 - 180) } }
                        else -> f.skip(k and 7)
                    }
                }
                at?.let { out += Spot(id, a, it) }
            }
        }
        return out
    }

    private fun value(v: Buf): String {
        var s = ""
        while (v.more) { val k = v.v().toInt(); s = when (k) {
            10 -> v.sub().text()
            21 -> java.lang.Float.intBitsToFloat(v.fixed(4).toInt()).toString()
            25 -> java.lang.Double.longBitsToDouble(v.fixed(8)).toString()
            32, 40 -> v.v().toString()
            48 -> v.v().let { (it ushr 1) xor -(it and 1) }.toString()
            56 -> if (v.v() != 0L) "true" else "false"
            else -> { v.skip(k and 7); s }
        } }
        return s
    }

    /** OpenFreeMap's tiles are made by Planetiler, which stores the OpenStreetMap number times ten, plus 1, 2 or 3 for the type. */
    fun osm(n: Long): String { val t = when ((n % 10).toInt()) { 1 -> "N"; 2 -> "W"; 3 -> "R"; else -> return "" }; return if (n > 10) t + n / 10 else "" }

    private val wanted = setOf("poi", "place", "transportation_name", "aerodrome_label", "mountain_peak", "park", "water_name")

    fun names(data: ByteArray, z: Int, x: Int, y: Int): List<Named> {
        val out = ArrayList<Named>()
        val t = Buf(data, 0, data.size)
        while (t.more) { val h = t.v().toInt(); if (h == 26) layer(t.sub(), z, x, y, out) else t.skip(h and 7) }
        return out
    }

    private fun layer(l: Buf, z: Int, x: Int, y: Int, out: MutableList<Named>, roads: MutableList<Road>? = null) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<String>()
        val features = ArrayList<Buf>()
        while (l.more) {
            val h = l.v().toInt()
            when (h shr 3) {
                1 -> name = l.sub().text()
                2 -> features += l.sub()
                3 -> keys += l.sub().text()
                4 -> { val v = l.sub(); var s = ""; while (v.more) { val k = v.v().toInt(); if (k == 10) s = v.sub().text() else v.skip(k and 7) }; values += s }
                5 -> extent = l.v().toInt()
                else -> l.skip(h and 7)
            }
        }
        if (name !in wanted || roads != null && name != "transportation_name") return
        for (f in features) {
            var tags: Buf? = null
            var geom: Buf? = null
            while (f.more) { val h = f.v().toInt(); when (h) { 18 -> tags = f.sub(); 34 -> geom = f.sub(); else -> f.skip(h and 7) } }
            val a = HashMap<String, String>()
            tags?.let { while (it.more) { val k = it.v().toInt(); val v = it.v().toInt(); if (k < keys.size && v < values.size) a[keys[k]] = values[v] } }
            val title = sequenceOf("name:en", "name_en", "name:latin", "name").mapNotNull { a[it] }.firstOrNull { it.isNotEmpty() } ?: continue
            val g = geom ?: continue
            val xs = ArrayList<IntArray>()
            var cx = 0
            var cy = 0
            val n = (1 shl z).toDouble()
            fun ll(m: IntArray) = LL(Math.toDegrees(atan(sinh(PI * (1 - 2 * (y + m[1] / extent.toDouble()) / n)))), (x + m[0] / extent.toDouble()) / n * 360 - 180)
            fun road() { if (roads != null && xs.size > 1) roads += Road(title, xs.map(::ll)); if (roads != null) xs.clear() }
            while (g.more) {
                val c = g.v().toInt()
                if (c and 7 == 7) continue
                if (c and 7 == 1) road()
                for (i in 0 until (c shr 3)) { cx += zig(g.v()); cy += zig(g.v()); xs += intArrayOf(cx, cy) }
            }
            if (roads != null) { road(); continue }
            if (xs.isEmpty()) continue
            val at = ll(xs[xs.size / 2])
            val kind = when (name) { "transportation_name" -> "residential"; "aerodrome_label" -> "aerodrome"; "mountain_peak" -> "peak"; "water_name" -> "water"; "park" -> "park"; else -> a["subclass"] ?: a["class"] ?: "" }
            out += Named(title, kind, at, name)
        }
    }

    private fun zig(v: Long) = ((v shr 1) xor -(v and 1)).toInt()
}
