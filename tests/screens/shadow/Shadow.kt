package app.naksha.store
import app.naksha.core.*
/** In-memory stand-ins, because the renderer has no SQLite, preferences or location service. */
class Prefs(c: android.content.Context) {
    val m = HashMap<String, Any>()
    fun flag(k: String, d: Boolean = false) = m[k] as? Boolean ?: d
    fun flag(k: String, d: Boolean, v: Boolean) { m[k] = v }
    fun key(k: String) = m["key_$k"] as? String ?: ""
    fun key(k: String, v: String) { m["key_$k"] = v }
    fun text(k: String, d: String = "") = m[k] as? String ?: d
    fun put(k: String, v: String) { m[k] = v }
    var saved: List<Place> = emptyList()
    var recent: List<Place> = emptyList()
    fun role(r: String) = saved.firstOrNull { it.role == r }
    fun isSaved(p: Place) = saved.any { it.key == p.key && it.role == "star" }
    fun lists() = (listOf("Favourites", "Want to go") + saved.filter { it.role == "star" && it.list.isNotEmpty() }.map { it.list }).distinct()
    fun mine(p: Place) = saved.firstOrNull { it.key == p.key && it.role == "star" }
    fun save(p: Place, role: String) { saved = saved.filterNot { it.key == p.key && it.role == role } + p.copy(role = role) }
    fun unsave(p: Place, role: String) { saved = saved.filterNot { it.key == p.key } }
    fun visited(p: Place) {}
    fun add(l: List<Place>): Int { val n = l.filter { p -> saved.none { it.key == p.key && it.role == p.role } && !(p.role != "star" && saved.any { it.role == p.role }) }.distinctBy { it.key + it.role }; saved = saved + n.map { it.copy(tags = emptyMap()) }; return n.size }
    fun everything(): Map<String, Any?> = m.filterKeys { !it.startsWith("key_") }
    fun again() {}
    fun forget() { recent = emptyList() }
    fun export() = ""
}
class Area(val id: Long, val name: String, val box: Box, val tiles: Int, val bytes: Long, val time: Long)
class Tiles(c: android.content.Context) {
    fun search(q: String, near: LL?): List<Place> = emptyList()
    fun areas() = listOf(Area(2, "Utrecht", Box(52.0, 5.0, 52.2, 5.2), 412, 14_800_000, System.currentTimeMillis() - 86400_000L * 2), Area(1, "Amersfoort", Box(52.1, 5.3, 52.2, 5.5), 260, 8_100_000, System.currentTimeMillis() - 86400_000L * 9))
    fun remove(a: Area) {}
    fun few(start: String, most: Int) {}
    fun has(z: Int, x: Int, y: Int) = false
    private val kept = HashMap<String, ByteArray>()
    fun keep(k: String): ByteArray? = synchronized(kept) { kept[k] }
    fun keep(k: String, v: ByteArray) { synchronized(kept) { kept[k] = v } }
    fun add(z: Int, x: Int, y: Int, d: ByteArray, n: List<Mvt.Named>) {}
    fun addArea(n: String, b: Box, t: Int, y: Long) {}
}
object Cover { const val MAX_TILES = 3000; const val MAX_BYTES = 50_000_000L; fun count(b: Box) = 640; fun tiles(b: Box) = emptyList<Triple<Int, Int, Int>>(); fun inside(b: Box, z: Int, x: Int, y: Int) = false }
