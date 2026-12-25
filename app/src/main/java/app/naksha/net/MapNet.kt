package app.naksha.net

import android.content.Context
import android.net.Uri
import app.naksha.core.Relief
import app.naksha.store.Tiles
import android.graphics.Bitmap
import org.maplibre.android.LibraryLoaderProvider
import org.maplibre.android.ModuleProvider
import org.maplibre.android.http.HttpRequest
import org.maplibre.android.http.HttpResponder
import org.maplibre.android.module.loader.LibraryLoaderProviderImpl
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Answers every request the map makes. Letters come from the app itself, tiles of saved areas come from
 * the phone, and only the rest goes to the network.
 */
class MapNet(private val context: Context, private val tiles: Tiles, private val dem: () -> Dem) : ModuleProvider {
    private val pool = Executors.newFixedThreadPool(10) { r -> Thread(r, "tiles").apply { priority = Thread.NORM_PRIORITY - 1 } }

    override fun createHttpRequest(): HttpRequest = Request()
    override fun createLibraryLoaderProvider(): LibraryLoaderProvider = LibraryLoaderProviderImpl()

    private inner class Request : HttpRequest {
        @Volatile private var cancelled = false
        @Volatile private var call: HttpURLConnection? = null
        private var task: Future<*>? = null

        override fun executeRequest(out: HttpResponder, nativePtr: Long, url: String, range: String, etag: String, modified: String, offline: Boolean) {
            task = pool.submit {
                if (cancelled) return@submit
                try {
                    val local = local(url)
                    if (local != null && local.isEmpty()) out.onResponse(204, null, null, "max-age=86400", null, null, null, local)
                    else if (local != null) out.onResponse(200, null, null, "max-age=1209600", null, null, null, local)
                    else fetch(out, target(url), url, range, etag, modified)
                } catch (e: IOException) {
                    if (cancelled) return@submit
                    val old = fallback(url)
                    if (old != null) out.onResponse(200, null, null, "max-age=60", null, null, null, old)
                    else out.handleFailure(HttpRequest.CONNECTION_ERROR, e.message ?: "no connection")
                } catch (e: Exception) {
                    if (!cancelled) out.handleFailure(HttpRequest.TEMPORARY_ERROR, e.message ?: "failed")
                }
            }
        }

        override fun cancelRequest() {
            cancelled = true
            task?.cancel(false)
            call?.let { c -> pool.execute { c.disconnect() } }
        }

        private fun fetch(out: HttpResponder, target: String, url: String, range: String, etag: String, modified: String) {
            val c = Http.open(target, 12000, 25000)
            call = c
            if (range.isNotEmpty()) c.setRequestProperty("Range", range)
            if (etag.isNotEmpty()) c.setRequestProperty("If-None-Match", etag) else if (modified.isNotEmpty()) c.setRequestProperty("If-Modified-Since", modified)
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else if (code == 304 || code == 204) null else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (cancelled) return
            if (code == 200 && (url == PLANET || target.contains("/fonts/"))) tiles.keep(target, body)
            if (code == 200) TILE.find(url)?.let { m -> if (m.groupValues[1] == "14") Around.saw(m.groupValues[2].toInt(), m.groupValues[3].toInt(), body) }
            out.onResponse(code, c.getHeaderField("ETag"), c.getHeaderField("Last-Modified"), c.getHeaderField("Cache-Control"), c.getHeaderField("Expires"), c.getHeaderField("Retry-After"), null, body)
        }
    }

    private fun local(url: String): ByteArray? {
        FONT.find(url)?.let { m ->
            val path = "glyphs/" + Uri.decode(m.groupValues[1]) + "/" + m.groupValues[2] + ".pbf"
            return try { context.assets.open(path).use { it.readBytes() } } catch (e: IOException) { tiles.keep(target(url)) }
        }
        // Hills are drawn here on the phone.
        HILL.find(url)?.let { m ->
            val (look, a, b, d) = m.destructured
            val z = a.toInt()
            val g = dem().grid(z, b.toInt(), d.toInt()) ?: return ByteArray(0)
            if (look.isEmpty()) return Relief.every(z).let { Relief.tile(Relief.lines(g, it), it) }
            val p = Bitmap.createBitmap(Relief.paint(g, z, d.toInt(), look == "/dark"), Relief.N, Relief.N, Bitmap.Config.ARGB_8888)
            val o = java.io.ByteArrayOutputStream(24000)
            @Suppress("DEPRECATION") p.compress(Bitmap.CompressFormat.WEBP, 88, o)
            p.recycle()
            return o.toByteArray()
        }
        TILE.find(url)?.let { m ->
            val (z, x, y) = m.destructured
            return tiles.tile(z.toInt(), x.toInt(), y.toInt())?.let(Http::gunzip)
        }
        return null
    }

    /** Letters that Barlow does not have (Tamil, Arabic and so on) are drawn with Noto Sans. */
    private fun target(url: String): String {
        val m = FONT.find(url) ?: return url
        val name = Uri.decode(m.groupValues[1])
        val noto = if (name.contains("Bold")) "Noto Sans Bold" else if (name.contains("Italic")) "Noto Sans Italic" else "Noto Sans Regular"
        return "$HOST/fonts/${Uri.encode(noto)}/${m.groupValues[2]}.pbf"
    }

    private fun fallback(url: String): ByteArray? = if (url == PLANET) tiles.keep(PLANET) else null

    companion object {
        const val HOST = "https://tiles.openfreemap.org"
        const val PLANET = "$HOST/planet"
        private val FONT = Regex("""/fonts/([^/]+)/(\d+-\d+)\.pbf""")
        private val HILL = Regex("""naksha\.invalid(/light|/dark|)/(\d+)/(\d+)/(\d+)\.""")
        private val TILE = Regex("""tiles\.openfreemap\.org/planet/[^/]+/(\d+)/(\d+)/(\d+)\.pbf""")
    }
}
