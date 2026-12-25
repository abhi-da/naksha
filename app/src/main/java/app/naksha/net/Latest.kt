package app.naksha.net

import app.naksha.core.*
import org.json.JSONException
import org.json.JSONObject

/**
 * A small file in the app's own repository, read once a day. The public servers ask that an app can be moved to another
 * server without an update, and this is how. It also tells whether a newer version is out.
 */
class Latest(val version: String, val page: String, private val servers: Map<String, String>) {
    /** An address you have put in yourself always wins. */
    fun server(k: String, own: String, usual: String) = own.ifEmpty { servers[k] ?: usual }
    fun newer(than: String): Boolean {
        fun n(s: String) = s.split('.').map { it.toIntOrNull() ?: 0 }
        val a = n(version); val b = n(than)
        for (i in 0 until maxOf(a.size, b.size)) { val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0); if (d != 0) return d > 0 }
        return false
    }

    companion object {
        const val REPO = "https://github.com/abhi-da/naksha"
        const val FILE = "https://raw.githubusercontent.com/abhi-da/naksha/main/servers.json"
        private val KEYS = setOf("photon", "nominatim", "overpass", "valhalla")
        fun read(s: String): Latest = try {
            val j = JSONObject(s.ifEmpty { "{}" })
            val m = j.optJSONObject("servers")?.strings().orEmpty().filter { it.key in KEYS && it.value.startsWith("https://") }
            Latest(j.optString("version", "0"), j.optString("page").takeIf { it.startsWith("$REPO/") } ?: "$REPO/releases/latest", m)
        } catch (e: JSONException) { Latest("0", "$REPO/releases/latest", emptyMap()) }
    }
}
