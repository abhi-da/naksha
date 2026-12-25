package app.naksha.core

import java.io.ByteArrayOutputStream
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Hills, worked out on the phone from open height data: colours by height with the shadow of the hills, and contour
 * lines. A [Grid] is one map tile of heights with a border of one point to the left and top and two to the right and
 * bottom, taken from the neighbours, so that everything meets at the edges.
 */
object Relief {
    const val N = 256

    /** Heights of a tile in metres; the third byte of the source holds parts of a metre. */
    fun heights(argb: IntArray): FloatArray {
        val h = FloatArray(argb.size) { i -> val c = argb[i]; ((c shr 16 and 255) * 256 + (c shr 8 and 255) + (c and 255) / 256f) - 32768f }
        // Holes in the data stand far below the sea. They are filled from the side.
        for (round in 0 until 40) {
            var left = false
            for (i in h.indices) if (h[i] < -60f) {
                val x = i % N; val y = i / N
                var s = 0f; var n = 0
                if (x > 0 && h[i - 1] >= -60f) { s += h[i - 1]; n++ }
                if (x < N - 1 && h[i + 1] >= -60f) { s += h[i + 1]; n++ }
                if (y > 0 && h[i - N] >= -60f) { s += h[i - N]; n++ }
                if (y < N - 1 && h[i + N] >= -60f) { s += h[i + N]; n++ }
                if (n > 0) h[i] = s / n else left = true
            }
            if (!left) break
        }
        for (i in h.indices) if (h[i] < 0f) h[i] = 0f
        return h
    }

    class Grid(at: (Int, Int) -> Float) {
        private val v = FloatArray((N + 3) * (N + 3)) { i -> at(i % (N + 3) - 1, i / (N + 3) - 1) }
        operator fun get(x: Int, y: Int) = v[(y + 1) * (N + 3) + x + 1]
        /** Lightly smoothed: the source has steps that would make contour lines shake. */
        fun soft(x: Int, y: Int) = (this[x, y] * 4 + (this[x - 1, y] + this[x + 1, y] + this[x, y - 1] + this[x, y + 1]) * 2 + this[x - 1, y - 1] + this[x + 1, y - 1] + this[x - 1, y + 1] + this[x + 1, y + 1]) / 16
    }

    private val LIGHT = arrayOf(0 to 0xD6E6CC, 60 to 0xDDE9C6, 200 to 0xEAE8BE, 450 to 0xEDDDAE, 750 to 0xE2C793, 1100 to 0xD0AC7C, 1700 to 0xBB957A, 2600 to 0xB3A096, 3800 to 0xD3D0CF, 5200 to 0xFFFFFF)
    private val DARK = arrayOf(0 to 0x1B2A22, 60 to 0x203024, 200 to 0x2C3626, 450 to 0x3A3B28, 750 to 0x47402C, 1100 to 0x534530, 1700 to 0x5C4E40, 2600 to 0x66605B, 3800 to 0x84827F, 5200 to 0xB8B8B8)

    private fun tint(c: Array<Pair<Int, Int>>, h: Float): Int {
        if (h >= c.last().first) return c.last().second
        var i = 0
        while (h >= c[i + 1].first) i++
        val t = (h - c[i].first) / (c[i + 1].first - c[i].first)
        val a = c[i].second; val b = c[i + 1].second
        fun m(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * t).toInt()
        return (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    /** One picture tile. The light comes from the north-west, as on printed maps. */
    fun paint(g: Grid, z: Int, y: Int, dark: Boolean): IntArray {
        val c = if (dark) DARK else LIGHT
        val lat = Math.toRadians(Geo2.lat(y + .5, z))
        val step = (40075016.7 * Math.cos(lat) / (1L shl z) / N).toFloat()
        // Seen from far away hills are flat, so they are raised there.
        val lift = when { z >= 13 -> 1.7f; z >= 11 -> 2.2f; z >= 9 -> 3.2f; else -> 5f } / step
        return IntArray(N * N) { i ->
            val x = i % N; val r = i / N
            val a = g[x, r]; val b = g[x + 1, r]; val d = g[x, r + 1]; val e = g[x + 1, r + 1]
            val dx = (b + e - a - d) / 2 * lift
            val dy = (d + e - a - b) / 2 * lift
            val sun = (dx + dy + 1.35f) / (sqrt(dx * dx + dy * dy + 1f) * 1.9f)      // 0.71 on level ground
            val s = if (dark) (1f + (sun - .7105f) * 1.5f).coerceIn(.35f, 1.7f) else (1f + (sun - .7105f) * 1.05f).coerceIn(.38f, 1.16f)
            val t = tint(c, a)
            fun m(k: Int) = ((t shr k and 255) * s).toInt().coerceIn(0, 255)
            0xFF000000.toInt() or (m(16) shl 16) or (m(8) shl 8) or m(0)
        }
    }

    /** Metres between two lines; every fifth is thicker and has its height written on it. */
    fun every(z: Int) = when { z >= 13 -> 10; z == 12 -> 20; z == 11 -> 50; z == 10 -> 100; else -> 200 }

    class Line(val height: Int, val x: FloatArray, val y: FloatArray)

    fun lines(g: Grid, every: Int): List<Line> {
        val n = N + 1
        val h = FloatArray(n * n) { i -> g.soft(i % n, i / n) }
        val out = ArrayList<Line>()
        val low = h.min(); val high = h.max()
        // Edges have a number: twice the point they start from, plus one if they go down.
        val next = HashMap<Int, IntArray>()
        var level = (floor(low / every).toInt() + 1) * every
        while (level <= high) {
            next.clear()
            val l = level + .013f                       // never exactly on a point
            fun join(a: Int, b: Int) { for ((p, q) in listOf(a to b, b to a)) { val o = next[p]; if (o == null) next[p] = intArrayOf(q, -1) else if (o[1] < 0) o[1] = q } }
            for (y in 0 until N) for (x in 0 until N) {
                val i = y * n + x
                val a = h[i] > l; val b = h[i + 1] > l; val c = h[i + n + 1] > l; val d = h[i + n] > l
                if (a == b && b == c && c == d) continue
                val top = i * 2; val right = (i + 1) * 2 + 1; val bottom = (i + n) * 2; val left = i * 2 + 1
                if (a != b && b != c && c != d) {        // a saddle: the middle decides
                    if ((h[i] + h[i + 1] + h[i + n] + h[i + n + 1]) / 4 > l == a) { join(top, right); join(left, bottom) } else { join(top, left); join(right, bottom) }
                } else {
                    val e = IntArray(2); var k = 0
                    if (a != b) e[k++] = top
                    if (b != c) e[k++] = right
                    if (c != d) e[k++] = bottom
                    if (d != a) e[k++] = left
                    join(e[0], e[1])
                }
            }
            fun point(e: Int): Pair<Float, Float> {
                val i = e / 2; val x = i % n; val y = i / n
                return if (e and 1 == 0) x + (l - h[i]) / (h[i + 1] - h[i]) to y.toFloat() else x.toFloat() to y + (l - h[i]) / (h[i + n] - h[i])
            }
            fun walk(start: Int) {
                val e = ArrayList<Int>()
                var p = start; var from = -1
                while (true) {
                    e += p
                    val o = next.remove(p) ?: break
                    val q = if (o[0] != from) o[0] else o[1]
                    if (q < 0) break
                    from = p
                    if (q == start) { e += q; break }
                    if (!next.containsKey(q)) { break }
                    p = q
                }
                if (e.size < 2 || e.size < 8 && e.first() == e.last()) return        // specks
                val xy = e.map(::point)
                val keep = thin(xy, .22f)
                out += Line(level, FloatArray(keep.size) { keep[it].first }, FloatArray(keep.size) { keep[it].second })
            }
            for (e in next.keys.toList()) if (next[e]?.get(1) == -1) walk(e)              // lines that leave the tile
            for (e in next.keys.toList()) if (next.containsKey(e)) walk(e)                // rings
            level += every
        }
        return out
    }

    private fun thin(p: List<Pair<Float, Float>>, by: Float): List<Pair<Float, Float>> {
        val keep = BooleanArray(p.size); keep[0] = true; keep[p.size - 1] = true
        val todo = ArrayDeque<IntArray>().apply { add(intArrayOf(0, p.size - 1)) }
        while (todo.isNotEmpty()) {
            val (a, b) = todo.removeLast()
            val (ax, ay) = p[a]; val dx = p[b].first - ax; val dy = p[b].second - ay
            val len = sqrt(dx * dx + dy * dy)
            var far = by; var at = -1
            for (i in a + 1 until b) { val ex = p[i].first - ax; val ey = p[i].second - ay; val d = if (len < 1e-4f) sqrt(ex * ex + ey * ey) else Math.abs(ex * dy - ey * dx) / len; if (d > far) { far = d; at = i } }
            if (at > 0) { keep[at] = true; todo.add(intArrayOf(a, at)); todo.add(intArrayOf(at, b)) }
        }
        return p.filterIndexed { i, _ -> keep[i] }
    }

    // A vector tile, written by hand: one layer "contour" with "ele" and "big".
    private class Out { val b = ByteArrayOutputStream()
        fun v(x: Long) { var n = x; while (n and 127L.inv() != 0L) { b.write((n and 127 or 128).toInt()); n = n ushr 7 }; b.write(n.toInt()) }
        fun v(x: Int) = v(x.toLong())
        fun num(f: Int, x: Int) { v(f shl 3); v(x) }
        fun bytes(f: Int, x: ByteArray) { v(f shl 3 or 2); v(x.size); b.write(x) }
        fun done(): ByteArray = b.toByteArray() }

    fun tile(lines: List<Line>, every: Int): ByteArray {
        val l = Out()
        l.num(15, 2); l.bytes(1, "contour".toByteArray())
        val values = lines.map { it.height }.distinct()
        val index = values.withIndex().associate { it.value to it.index }
        for (c in lines) {
            val g = Out(); var px = 0; var py = 0; var n = 0
            val step = Out()
            for (i in c.x.indices) {
                val x = Math.round(c.x[i] * 16); val y = Math.round(c.y[i] * 16)
                if (i > 0 && x == px && y == py) continue
                val o = if (i == 0) g else step
                if (i == 0) o.v(9) else n++
                o.v((x - px) shl 1 xor ((x - px) shr 31)); o.v((y - py) shl 1 xor ((y - py) shr 31))
                px = x; py = y
            }
            if (n == 0) continue
            g.v(n shl 3 or 2); g.b.write(step.done())
            val f = Out()
            f.bytes(2, Out().apply { v(0); v(index[c.height]!!); v(1); v(values.size + if (c.height % (every * 5) == 0) 1 else 0) }.done())
            f.num(3, 2); f.bytes(4, g.done())
            l.bytes(2, f.done())
        }
        l.bytes(3, "ele".toByteArray()); l.bytes(3, "big".toByteArray())
        for (h in values) l.bytes(4, Out().apply { num(5, h) }.done())
        for (b in 0..1) l.bytes(4, Out().apply { num(7, b) }.done())
        l.num(5, 4096)
        return Out().apply { bytes(3, l.done()) }.done()
    }
}

object Geo2 {
    fun lat(y: Double, z: Int) = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / (1L shl z)))))
    fun x(lon: Double, z: Int) = (lon + 180) / 360 * (1L shl z)
    fun y(lat: Double, z: Int): Double { val r = Math.toRadians(lat); return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * (1L shl z) }
}
