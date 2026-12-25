package app.naksha.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject

/** Settings, saved and recent places. Small enough to keep in memory. */
class Prefs(c: Context) {
    private val p = c.getSharedPreferences("naksha", Context.MODE_PRIVATE)

    fun flag(k: String, d: Boolean = false) = p.getBoolean(k, d)
    fun flag(k: String, d: Boolean, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun text(k: String, d: String = ""): String = p.getString(k, d) ?: d
    fun put(k: String, v: String) = p.edit().putString(k, v).apply()

    /** Keys and the sign-in to OpenStreetMap. They are left out of backups. */
    private val q = c.getSharedPreferences("keys", Context.MODE_PRIVATE)
    fun key(k: String): String = q.getString(k, "") ?: ""
    fun key(k: String, v: String) = q.edit().putString(k, v).apply()

    var saved: List<Place> = read("saved"); private set
    var recent: List<Place> = read("recent"); private set

    private fun read(k: String) = try { JSONArray(text(k, "[]")).objects().map(Place::of) } catch (e: org.json.JSONException) { emptyList() }
    private fun write(k: String, l: List<Place>) = put(k, JSONArray(l.map { it.json() }).toString())

    fun role(r: String) = saved.firstOrNull { it.role == r }
    fun isSaved(p: Place) = saved.any { it.key == p.key && it.role == "star" }

    /** Lists of saved places. The first two are always there. */
    fun lists() = (listOf("Favourites", "Want to go") + saved.filter { it.role == "star" && it.list.isNotEmpty() }.map { it.list }).distinct()
    fun mine(p: Place) = saved.firstOrNull { it.key == p.key && it.role == "star" }

    fun save(p: Place, role: String) {
        saved = saved.filterNot { (role != "star" && it.role == role) || (it.key == p.key && it.role == role) } + p.copy(role = role, tags = emptyMap())
        write("saved", saved)
    }

    /** Adds many at once. Home, work and places that are there already stay as they are. Returns how many are new. */
    fun add(l: List<Place>): Int {
        val out = ArrayList(saved)
        val have = saved.mapTo(HashSet()) { it.key + "|" + it.role }
        for (p in l) if (p.role.isNotEmpty() && !(p.role != "star" && out.any { it.role == p.role }) && have.add(p.key + "|" + p.role)) out += p.copy(tags = emptyMap())
        val n = out.size - saved.size
        if (n > 0) { saved = out; write("saved", saved) }
        return n
    }
    fun everything(): Map<String, Any?> = p.all
    /** After settings were put back. */
    fun again() { recent = read("recent") }

    fun unsave(p: Place, role: String) { saved = saved.filterNot { it.key == p.key && it.role == role }; write("saved", saved) }

    fun visited(p: Place) {
        if (p.kind == "me" || p.kind == "pin" || flag("nohistory")) return
        recent = (listOf(p.copy(role = "", tags = emptyMap())) + recent.filterNot { it.key == p.key }).take(25)
        write("recent", recent)
    }

    fun forget() { recent = emptyList(); write("recent", recent) }

    fun export(): String = JSONObject().put("app", "Naksha").put("saved", JSONArray(saved.map { it.json() })).toString(1)
}

class Area(val id: Long, val name: String, val box: Box, val tiles: Int, val bytes: Long, val time: Long)

/** Map tiles of saved areas, and an index of the names in them for searching offline. */
class Tiles(c: Context) : SQLiteOpenHelper(c, "offline.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("create table tile(z integer, x integer, y integer, data blob, primary key(z, x, y)) without rowid")
        db.execSQL("create table area(id integer primary key, name text, s real, w real, n real, e real, tiles integer, bytes integer, time integer)")
        db.execSQL("create table spot(id integer primary key, name text, kind text, lat real, lon real, layer text, x integer, y integer)")
        db.execSQL("create index spot_tile on spot(x, y)")
        db.execSQL("create virtual table words using fts4(name, tokenize=unicode61)")
        db.execSQL("create table keep(k text primary key, v blob)")
    }

    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {}

    fun tile(z: Int, x: Int, y: Int): ByteArray? = readableDatabase.rawQuery("select data from tile where z=$z and x=$x and y=$y", null).use { if (it.moveToFirst()) it.getBlob(0) else null }
    fun has(z: Int, x: Int, y: Int): Boolean = readableDatabase.rawQuery("select 1 from tile where z=$z and x=$x and y=$y", null).use { it.moveToFirst() }

    fun keep(k: String): ByteArray? = readableDatabase.rawQuery("select v from keep where k=?", arrayOf(k)).use { if (it.moveToFirst()) it.getBlob(0) else null }
    fun keep(k: String, v: ByteArray) { writableDatabase.insertWithOnConflict("keep", null, ContentValues().apply { put("k", k); put("v", v) }, SQLiteDatabase.CONFLICT_REPLACE) }

    /** Keeps only the newest [most] of the things whose name starts with [start]. */
    fun few(start: String, most: Int) { writableDatabase.execSQL("delete from keep where k like ? and rowid not in (select rowid from keep where k like ? order by rowid desc limit $most)", arrayOf("$start%", "$start%")) }

    /** Stores a tile, zipped as it came, and indexes its names. Names are only read at zoom 14, where they are complete. */
    fun add(z: Int, x: Int, y: Int, data: ByteArray, names: List<Mvt.Named>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("tile", null, ContentValues().apply { put("z", z); put("x", x); put("y", y); put("data", data) }, SQLiteDatabase.CONFLICT_REPLACE)
            if (z == 14) {
                drop(db, x, y)
                val seen = HashSet<String>()
                for (n in names) {
                    if (n.layer == "transportation_name" && !seen.add(n.name)) continue
                    val id = db.insert("spot", null, ContentValues().apply { put("name", n.name); put("kind", n.kind); put("lat", n.at.lat); put("lon", n.at.lon); put("layer", n.layer); put("x", x); put("y", y) })
                    db.insert("words", null, ContentValues().apply { put("rowid", id); put("name", n.name) })
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun drop(db: SQLiteDatabase, x: Int, y: Int) {
        db.execSQL("delete from words where rowid in (select id from spot where x=$x and y=$y)")
        db.execSQL("delete from spot where x=$x and y=$y")
    }

    fun search(q: String, near: LL?): List<Place> {
        val words = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val found = ArrayList<Place>()
        val seen = HashSet<String>()
        readableDatabase.rawQuery("select s.name, s.kind, s.lat, s.lon from words w join spot s on s.id = w.rowid where w.name match ? limit 400", arrayOf(words.joinToString(" ") { "$it*" })).use {
            while (it.moveToNext()) {
                val p = Place(it.getString(0), LL(it.getDouble(2), it.getDouble(3)), it.getString(1), "In a saved area")
                if (seen.add(p.name.lowercase() + "%.2f%.2f".format(p.at.lat, p.at.lon))) found += p
            }
        }
        fun rank(p: Place) = (near?.let { Geo.meters(it, p.at) / 1000 } ?: 0.0) + (if (p.name.lowercase().startsWith(words[0])) 0 else 6) + p.name.length * .05
        return found.sortedBy(::rank).take(20)
    }

    fun areas(): List<Area> = readableDatabase.rawQuery("select id,name,s,w,n,e,tiles,bytes,time from area order by id desc", null).use { c ->
        generateSequence { if (c.moveToNext()) Area(c.getLong(0), c.getString(1), Box(c.getDouble(2), c.getDouble(3), c.getDouble(4), c.getDouble(5)), c.getInt(6), c.getLong(7), c.getLong(8)) else null }.toList()
    }

    fun addArea(name: String, b: Box, tiles: Int, bytes: Long) {
        writableDatabase.insert("area", null, ContentValues().apply { put("name", name); put("s", b.south); put("w", b.west); put("n", b.north); put("e", b.east); put("tiles", tiles); put("bytes", bytes); put("time", System.currentTimeMillis()) })
    }

    /** Removes an area and those of its tiles that no other area needs. */
    fun remove(a: Area) {
        val others = areas().filter { it.id != a.id }
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((z, x, y) in Cover.tiles(a.box)) {
                if (others.any { Cover.inside(it.box, z, x, y) }) continue
                db.delete("tile", "z=$z and x=$x and y=$y", null)
                if (z == 14) drop(db, x, y)
            }
            db.delete("area", "id=${a.id}", null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        db.execSQL("vacuum")
    }
}

/** Which tiles an area needs. */
object Cover {
    /** The limits OpenFreeMap sets for one download started by a user. */
    const val MAX_TILES = 3000
    const val MAX_BYTES = 50_000_000L

    fun count(b: Box) = (0..14).sumOf { z -> (Geo.tileX(b.east, z) - Geo.tileX(b.west, z) + 1) * (Geo.tileY(b.south, z) - Geo.tileY(b.north, z) + 1) }

    fun tiles(b: Box): List<Triple<Int, Int, Int>> = (0..14).flatMap { z ->
        (Geo.tileX(b.west, z)..Geo.tileX(b.east, z)).flatMap { x -> (Geo.tileY(b.north, z)..Geo.tileY(b.south, z)).map { y -> Triple(z, x, y) } }
    }

    fun inside(b: Box, z: Int, x: Int, y: Int) = x in Geo.tileX(b.west, z)..Geo.tileX(b.east, z) && y in Geo.tileY(b.north, z)..Geo.tileY(b.south, z)
}
