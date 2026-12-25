package app.naksha

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import app.naksha.core.Days
import app.naksha.core.Fares
import app.naksha.nav.Diary
import app.naksha.core.Fmt
import app.naksha.core.Hours
import app.naksha.core.Route
import app.naksha.nav.Loc
import app.naksha.nav.NavService
import app.naksha.store.Treks
import app.naksha.nav.Trip
import app.naksha.nav.TrekService
import app.naksha.core.Track
import app.naksha.core.Trail
import app.naksha.nav.Voice
import app.naksha.net.Around
import app.naksha.net.Latest
import app.naksha.net.Villages
import app.naksha.net.Bg
import app.naksha.net.MapNet
import app.naksha.net.Services
import app.naksha.store.Prefs
import app.naksha.store.Tiles
import org.maplibre.android.MapLibre
import java.io.File
import app.naksha.core.Pace
import app.naksha.nav.Alarms
import app.naksha.net.Dem
import app.naksha.net.Http
import app.naksha.net.HttpError
import app.naksha.core.Relief
import android.graphics.BitmapFactory
import app.naksha.net.Local
import app.naksha.net.Roads
import app.naksha.net.Ways
import app.naksha.store.Memory
import app.naksha.store.Streets

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var tiles: Tiles
    lateinit var loc: Loc
    val memory by lazy { Memory(this) }
    val roads by lazy { Roads(this) }
    /** Heights: kept areas first, then the network. */
    val dem by lazy { Dem { z, x, y ->
        val u = Dem.url(z, x, y)
        val raw = tiles.keep(u) ?: try { Http.bytes(u) } catch (e: HttpError) { if (e.code == 404 || e.code == 403) null else throw e }
        raw?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inPremultiplied = false; inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB) })?.let { p -> val a = IntArray(p.width * p.height); p.getPixels(a, 0, p.width, 0, 0, p.width, p.height); p.recycle(); if (a.size == Relief.N * Relief.N) Relief.heights(a) else null } }
    } }
    var trip: Trip? = null; private set
    /** The private timeline. */
    val days by lazy { Days(File(filesDir, "timeline")) }
    val villages by lazy { Villages(File(filesDir, "villages")) }
    val treks by lazy { Treks(File(filesDir, "treks")) }
    var track: Track? = null; private set
    private var voice: Voice? = null
    val crashFile get() = File(filesDir, "crash.txt")
    private var since = 0
    private val beat = object : Runnable { override fun run() {
        val t = trip ?: return
        t.tick()
        // Do not keep GPS running in a pocket after arriving.
        if (t.guide.arrived) { if (++since > 180) { endTrip(); return } } else since = 0
        Bg.main.postDelayed(this, 1000)
    } }

    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { crashFile.writeText("Naksha ${BuildInfo.VERSION}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\n${t.name}\n" + e.stackTraceToString()) }
            old?.uncaughtException(t, e)
        }
        // A report of an older version is about something that has been put right or changed since.
        runCatching { if (crashFile.exists() && !crashFile.readText().startsWith("Naksha ${BuildInfo.VERSION},")) crashFile.delete() }
        prefs = Prefs(this)
        tiles = Tiles(this)
        loc = Loc(this)
        settings()
        Around.shelf = object : Around.Shelf {
            override fun get(k: String) = tiles.keep(k)
            override fun put(k: String, v: ByteArray) { tiles.keep(k, v); if (k.startsWith("ov/")) tiles.few("ov/", 90) }
            override fun tile(x: Int, y: Int) = tiles.tile(Around.Z, x, y)
        }
        Bg.run({ Roads.rules(this, BuildInfo.VERSION) }) { r -> r.onSuccess { d -> val names = Streets(::tile); Ways.local = Local(roads.folder, d, names::name) } }
        val asked = prefs.text("latest_at").toLongOrNull() ?: 0
        if (kotlin.math.abs(System.currentTimeMillis() - asked) > 20 * 3600_000L) Bg.run({ Http.text(Latest.FILE) }) { r -> prefs.put("latest_at", System.currentTimeMillis().toString()); r.onSuccess { prefs.put("latest", it); settings() } }
        Alarms.again(this)
        Diary.start(this)
        MapLibre.setModuleProvider(MapNet(this, tiles) { dem })
        MapLibre.getInstance(this)
        // Saved areas have to work without a connection, so the map always asks and MapNet decides.
        MapLibre.setConnected(true)
        (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { Bg.main.post { MapLibre.setConnected(false); MapLibre.setConnected(true) } }
        })
    }

    private fun tile(z: Int, x: Int, y: Int) = tiles.tile(z, x, y)?.let(Http::gunzip)

    fun settings() {
        Fmt.miles = prefs.text("units") == "mi"
        Hours.clock24 = android.text.format.DateFormat.is24HourFormat(this)
        val latest = Latest.read(prefs.text("latest"))
        fun at(k: String, d: String) = latest.server(k, prefs.text("server_$k"), d)
        Fares.own = Fares.read(prefs.text("fares", "{}"))
        Around.wide = !prefs.flag("nooverture")
        Services.photon = at("photon", "https://photon.komoot.io")
        Services.nominatim = at("nominatim", "https://nominatim.openstreetmap.org")
        Services.overpass = at("overpass", Services.OVERPASS)
        Services.valhalla = at("valhalla", "https://valhalla1.openstreetmap.de")
    }

    // The trip outlives the screen: it goes on while the phone is locked.

    fun startTrip(r: Route, o: Services.Options, practice: Boolean): Trip {
        endTrip()
        voice = Voice(this).also { it.muted = prefs.flag("muted") }
        val learn: ((List<Triple<Long, Double, Double>>) -> Unit)? = if (prefs.flag("nolearn")) null else { x -> val slot = Pace.slot(java.util.Calendar.getInstance()); Bg.run({ memory.learn(slot, x) }) { } }
        val t = Trip(r, o, practice, learn, prefs.flag("breakers", true)) { voice?.say(it) }
        trip = t
        Bg.main.post(beat)
        // The app is on the screen now, so a plain start is allowed. The service then raises itself.
        if (!practice) startService(Intent(this, NavService::class.java))
        return t
    }

    fun endTrip() {
        Bg.main.removeCallbacks(beat)
        val t = trip ?: return
        trip = null
        voice?.close()
        voice = null
        stopService(Intent(this, NavService::class.java))
        val w = t.watch
        t.end()
        w?.invoke()
    }

    // A trek outlives the screen too.
    fun startTrek(t: Track) { treks.begin(t); for (p in t.points) treks.note(p); track = t; startService(Intent(this, TrekService::class.java)) }
    fun pauseTrek(on: Boolean) { track ?: return; startService(Intent(this, TrekService::class.java).setAction(if (on) "pause" else "go")); track?.paused = on }
    fun followTrek(way: Trail) { val old = track ?: return; val t = Track(old.name, way); for (p in old.points) t.add(p); treks.begin(t); for (p in t.points) treks.note(p); track = t }
    fun endTrek() { track = null; stopService(Intent(this, TrekService::class.java)); treks.end() }
    /** What was being recorded when the phone or the app stopped. */
    fun findTrek() { if (track == null) track = runCatching { treks.unfinished() }.getOrNull() }

    fun mute(on: Boolean) { voice?.let { it.muted = on; if (on) it.hush() } }
}

object BuildInfo { const val VERSION = "1.8.2" }

val Context.app get() = applicationContext as App
