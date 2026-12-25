package app.naksha.net

import app.naksha.core.Box
import app.naksha.core.Mvt
import app.naksha.store.Cover
import app.naksha.store.Tiles
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Downloads the map of one area, within the limits OpenFreeMap sets: 4 at a time, 3,000 tiles, 50 MB. */
class Saver(private val tiles: Tiles, private val name: String, private val box: Box, private val changed: (Saver) -> Unit) {
    val total = Cover.count(box)
    val done = AtomicInteger()
    val bytes = AtomicLong()
    @Volatile var finished = false; private set
    @Volatile var error = ""; private set
    @Volatile private var stop = false

    fun cancel() { stop = true }

    fun start() {
        Thread({
            val fail = AtomicReference<String>("")
            try {
                val meta = Http.bytes(MapNet.PLANET)
                tiles.keep(MapNet.PLANET, meta)
                val template = JSONObject(String(meta)).getJSONArray("tiles").getString(0)
                val pool = Executors.newFixedThreadPool(4)
                var shown = 0L
                for ((z, x, y) in Cover.tiles(box)) pool.execute {
                    if (stop || fail.get().isNotEmpty()) return@execute
                    try {
                        if (!tiles.has(z, x, y)) one(template, z, x, y)
                        done.incrementAndGet()
                        if (bytes.get() > Cover.MAX_BYTES) fail.compareAndSet("", "This area is over 50 MB, the most the map server allows at once. Zoom in and save it in parts.")
                    } catch (e: IOException) {
                        fail.compareAndSet("", "The connection dropped. Save the area again and it carries on from here.")
                    } catch (e: Exception) {
                        fail.compareAndSet("", "Could not save this area: ${e.message}")
                    }
                    val t = System.currentTimeMillis()
                    if (t - shown > 200) { shown = t; Bg.main.post { changed(this) } }
                }
                pool.shutdown()
                while (!pool.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS)) { /* tiles are still coming */ }
            } catch (e: Exception) {
                fail.compareAndSet("", if (e is IOException) "No connection to the map server." else "Could not save this area: ${e.message}")
            }
            error = if (stop) "Stopped" else fail.get()
            if (error.isEmpty()) tiles.addArea(name, box, total, bytes.get())
            finished = true
            Bg.main.post { changed(this) }
        }, "save-area").start()
    }

    private fun one(template: String, z: Int, x: Int, y: Int) {
        val url = template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
        for (attempt in 0..2) {
            val c = Http.open(url)
            try {
                c.setRequestProperty("Accept-Encoding", "gzip")
                val code = c.responseCode
                if (code == 204 || code == 404) return                      // nothing there, for example open sea
                if (code >= 400) throw HttpError(code, "")
                val raw = c.inputStream.use { it.readBytes() }
                bytes.addAndGet(raw.size.toLong())
                val names = if (z == 14) try { Mvt.names(Http.gunzip(raw), z, x, y) } catch (e: RuntimeException) { emptyList() } else emptyList()
                tiles.add(z, x, y, raw, names)
                return
            } catch (e: IOException) {
                if (attempt == 2 || stop) throw e
                Thread.sleep(700L * (attempt + 1))
            } finally {
                c.disconnect()
            }
        }
    }
}
