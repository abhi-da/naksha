package app.naksha.net

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import app.naksha.app
import java.io.File

/** Downloads the road data for offline directions. Android's own download service does the work, so it goes on by itself. */
class Roads(private val c: Context) : app.naksha.ui.RoadBox {
    val folder: File = File(c.getExternalFilesDir(null) ?: c.filesDir, "roads").apply { mkdirs() }
    private val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val coming = HashMap<String, Long>()

    init {
        // Unfinished ones from before
        c.app.prefs.text("roads").split(",").mapNotNull { x -> x.split("=").takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: return@mapNotNull null) } }.toMap(coming)
    }

    private fun keep() = c.app.prefs.put("roads", coming.entries.joinToString(",") { "${it.key}=${it.value}" })
    override fun have(): List<String> = (folder.list() ?: emptyArray()).filter { it.endsWith(".rd5") }.map { it.removeSuffix(".rd5") }.sorted()
    override fun size(name: String) = File(folder, "$name.rd5").length()

    override fun fetch(name: String, anyNetwork: Boolean) {
        if (name in coming) return
        val part = File(folder, "$name.part").apply { delete() }
        coming[name] = dm.enqueue(DownloadManager.Request(Uri.parse("https://brouter.de/brouter/segments4/$name.rd5")).setTitle("Road data for Naksha").setDescription(Local.name(name)).setAllowedOverMetered(anyNetwork).setAllowedOverRoaming(false)
            .addRequestHeader("User-Agent", Http.AGENT).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE).setDestinationUri(Uri.fromFile(part)))
        keep()
    }

    override fun stop(name: String) { coming.remove(name)?.let { dm.remove(it) }; File(folder, "$name.part").delete(); keep() }
    override fun delete(name: String) { File(folder, "$name.rd5").delete() }

    class State(val name: String, val done: Long, val total: Long, val failed: String)

    /** Looks at every download that is under way, and puts finished files in place. */
    override fun look(): List<State> {
        val out = ArrayList<State>()
        for ((name, id) in coming.toMap()) dm.query(DownloadManager.Query().setFilterById(id)).use { q ->
            if (!q.moveToFirst()) { coming.remove(name); keep(); return@use }
            fun n(k: String) = q.getLong(q.getColumnIndexOrThrow(k))
            when (n(DownloadManager.COLUMN_STATUS).toInt()) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val part = File(folder, "$name.part")
                    val ok = part.length() > 1000 && part.renameTo(File(folder, "$name.rd5"))
                    coming.remove(name); keep()
                    if (!ok) out += State(name, 0, 0, "The file did not arrive whole")
                }
                DownloadManager.STATUS_FAILED -> { val why = n(DownloadManager.COLUMN_REASON); stop(name); out += State(name, 0, 0, if (why == DownloadManager.ERROR_INSUFFICIENT_SPACE.toLong()) "Not enough space on the phone" else "The download failed ($why). Try again") }
                else -> out += State(name, n(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), n(DownloadManager.COLUMN_TOTAL_SIZE_BYTES), "")
            }
        }
        return out
    }

    /** How large the file is, asked from the server. */
    override fun ask(name: String): Long { val h = Http.open("https://brouter.de/brouter/segments4/$name.rd5"); try { h.requestMethod = "HEAD"; return if (h.responseCode == 200) h.contentLengthLong else -1 } finally { h.disconnect() } }

    companion object {
        /** Puts the rules for each vehicle where BRouter can read them. */
        fun rules(c: Context, version: String): File {
            val d = File(c.filesDir, "router")
            val mark = File(d, "version")
            if (mark.exists() && mark.readText() == version) return d
            d.mkdirs()
            for (n in listOf("lookups.dat", "car.brf", "moto.brf", "walk.brf", "cycle.brf")) c.assets.open("router/$n").use { i -> File(d, n).outputStream().use { i.copyTo(it) } }
            mark.writeText(version)
            return d
        }
    }
}
