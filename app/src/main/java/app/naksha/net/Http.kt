package app.naksha.net

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/** Work on background threads, results on the main thread. */
object Bg {
    val main by lazy { Handler(Looper.getMainLooper()) }
    private val pool = Executors.newFixedThreadPool(6) { r -> Thread(r, "work").apply { priority = Thread.NORM_PRIORITY - 1 } }

    class Job { @Volatile var cancelled = false; fun cancel() { cancelled = true } }

    /** Runs [work], then [done] with its result or the error. Neither runs after cancel(). */
    fun <T> run(work: () -> T, done: (Result<T>) -> Unit): Job {
        val j = Job()
        pool.execute {
            if (j.cancelled) return@execute
            val r = runCatching(work)
            r.exceptionOrNull()?.let { if (it !is IOException) Log.w("Naksha", "background work failed", it) }
            main.post { if (!j.cancelled) done(r) }
        }
        return j
    }
}

class HttpError(val code: Int, val body: String) : IOException("HTTP $code")

object Http {
    const val AGENT = "Naksha/1.8.2 (Android; +https://github.com/abhi-da/naksha)"

    class Reply(val code: Int, val body: ByteArray, val headers: (String) -> String?)

    fun open(url: String, connect: Int = 10000, read: Int = 20000): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connect
            readTimeout = read
            setRequestProperty("User-Agent", AGENT)
        }

    /** Lets the screen tests answer without a network. */
    internal var stand: ((String, String?) -> String)? = null

    fun text(url: String, post: String? = null, type: String = "application/json", read: Int = 20000): String {
        stand?.let { return it(url, post) }
        val c = open(url, read = read)
        try {
            c.setRequestProperty("Accept-Language", "en")
            if (post != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.outputStream.use { it.write(post.toByteArray()) }
            }
            val code = c.responseCode
            val s = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code >= 400) throw HttpError(code, s)
            return s
        } finally {
            c.disconnect()
        }
    }

    /** Any other kind of request, signed in if [token] is given. */
    fun send(method: String, url: String, body: String?, token: String?): String {
        stand?.let { return it(url, "$method ${body ?: ""}") }
        val c = open(url)
        try {
            c.requestMethod = method
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "text/xml; charset=utf-8"); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            val s = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code >= 400) throw HttpError(code, s)
            return s
        } finally { c.disconnect() }
    }

    /** Sends a file with a few words beside it, as a web form does. */
    fun upload(url: String, fields: Map<String, String>, file: String, type: String, body: ByteArray, token: String): String {
        stand?.let { return it(url, "UPLOAD " + fields + body.size) }
        val c = open(url, read = 60000)
        val edge = "naksha" + System.nanoTime()
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$edge")
            c.outputStream.use { o ->
                for ((k, v) in fields) o.write("--$edge\r\nContent-Disposition: form-data; name=\"$k\"\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n$v\r\n".toByteArray())
                o.write("--$edge\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$file\"\r\nContent-Type: $type\r\n\r\n".toByteArray())
                o.write(body); o.write("\r\n--$edge--\r\n".toByteArray())
            }
            val code = c.responseCode
            val s = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code >= 400) throw HttpError(code, s)
            return s
        } finally { c.disconnect() }
    }

    internal var standBytes: ((String) -> ByteArray)? = null

    fun bytes(url: String): ByteArray {
        standBytes?.let { return it(url) }
        val c = open(url)
        try {
            if (c.responseCode >= 400) throw HttpError(c.responseCode, "")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    internal var standPart: ((String, Long, Int) -> ByteArray)? = null

    /** A piece out of a large file. A server that wants to send all of it is refused. */
    fun part(url: String, from: Long, size: Int): ByteArray {
        standPart?.let { return it(url, from, size) }
        val c = open(url, 8000, 15000)
        try {
            c.setRequestProperty("Range", "bytes=$from-${from + size - 1}")
            c.setRequestProperty("Accept-Encoding", "identity")
            val code = c.responseCode
            if (code != 206) throw HttpError(if (code < 400) 416 else code, "")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    /** Where a shortened link leads. */
    fun follow(url: String): String {
        var u = url
        repeat(6) {
            val c = open(u)
            try {
                c.instanceFollowRedirects = false
                if (c.responseCode !in 300..399) return u
                u = URL(URL(u), c.getHeaderField("Location") ?: return u).toString()
            } finally {
                c.disconnect()
            }
        }
        return u
    }

    fun q(s: String): String = URLEncoder.encode(s, "UTF-8")
    fun gunzip(b: ByteArray): ByteArray = if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() } else b
}
