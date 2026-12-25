package app.naksha.net

import app.naksha.core.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask

/** Open height data (Terrain Tiles on AWS), read once and kept: for the hills on the map and for the climb of a trek. */
class Dem(private val fetch: (z: Int, x: Int, y: Int) -> FloatArray?) {
    private class Kept(val h: FloatArray?)
    private val recent = object : LinkedHashMap<Long, Kept>(48, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Kept>) = size > 36 }
    private val asked = ConcurrentHashMap<Long, FutureTask<Kept>>()

    /** Heights of one tile, or null where there are none. Two tiles that need the same one ask only once. */
    fun tile(z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        if (y !in 0 until n) return null
        val at = Math.floorMod(x, n)
        val k = (z.toLong() shl 56) or (at.toLong() shl 28) or y.toLong()
        synchronized(recent) { recent[k] }?.let { return it.h }
        val mine = FutureTask { Kept(fetch(z, at, y)).also { synchronized(recent) { recent[k] = it } } }
        val task = asked.putIfAbsent(k, mine) ?: mine.also { it.run() }
        try { return task.get().h } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause as? IOException) ?: IOException(e.cause) } finally { asked.remove(k, task) }
    }

    fun grid(z: Int, x: Int, y: Int): Relief.Grid? {
        val mid = tile(z, x, y) ?: return null
        val near = HashMap<Int, FloatArray?>()
        // A neighbour that cannot be had only costs a fine seam.
        fun side(dx: Int, dy: Int) = near.getOrPut(dy * 3 + dx) { try { tile(z, x + dx, y + dy) } catch (e: IOException) { null } }
        val n = Relief.N
        return Relief.Grid { i, j ->
            val dx = if (i < 0) -1 else if (i >= n) 1 else 0; val dy = if (j < 0) -1 else if (j >= n) 1 else 0
            if (dx == 0 && dy == 0) mid[j * n + i]
            else side(dx, dy)?.let { it[(j - dy * n) * n + i - dx * n] } ?: mid[j.coerceIn(0, n - 1) * n + i.coerceIn(0, n - 1)]
        }
    }

    /** Height at each point, from the most detailed data that is useful, about 20 m. */
    fun heights(points: List<LL>, z: Int = 13): List<Double> = points.map { p ->
        val fx = Geo2.x(p.lon, z) * Relief.N - .5; val fy = Geo2.y(p.lat, z) * Relief.N - .5
        val x = Math.floor(fx).toLong(); val y = Math.floor(fy).toLong()
        fun at(i: Long, j: Long): Double { val t = tile(z, Math.floorDiv(i, 256L).toInt(), Math.floorDiv(j, 256L).toInt()) ?: throw IOException("no heights"); return t[(Math.floorMod(j, 256L) * 256 + Math.floorMod(i, 256L)).toInt()].toDouble() }
        val u = fx - x; val v = fy - y
        (at(x, y) * (1 - u) + at(x + 1, y) * u) * (1 - v) + (at(x, y + 1) * (1 - u) + at(x + 1, y + 1) * u) * v
    }

    companion object { fun url(z: Int, x: Int, y: Int) = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png" }
}
