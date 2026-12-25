package app.naksha.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.naksha.core.*
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.abs

/** The map, drawn by MapLibre. */
class LibreMap(private val c: Context, start: LL, zoom: Double) : MapHost {
    private val density = c.resources.displayMetrics.density
    private var facing: Float? = null
    private var turnedAt = 0.0
    private val marker = object : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(k: Canvas) {
            val d = density
            val x = width / 2f
            val y = height / 2f
            k.translate(x, y)
            if (follow == MapHost.Follow.NAV) {
                p.color = 0x26000000; k.drawCircle(0f, 0f, 28 * d, p)
                p.color = -1; k.drawCircle(0f, 0f, 25 * d, p)
                p.color = RED; p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 3 * d; p.strokeJoin = Paint.Join.ROUND
                k.drawPath(Path().apply { moveTo(0f, -16 * d); lineTo(12 * d, 12 * d); lineTo(0f, 6 * d); lineTo(-12 * d, 12 * d); close() }, p)
                p.style = Paint.Style.FILL
                return
            }
            facing?.let { f ->
                k.save(); k.rotate(f - turnedAt.toFloat())
                p.shader = LinearGradient(0f, -36 * d, 0f, 0f, 0x00D92D20, 0x99D92D20.toInt(), Shader.TileMode.CLAMP)
                k.drawPath(Path().apply { moveTo(0f, 0f); lineTo(-18 * d, -34 * d); quadTo(0f, -40 * d, 18 * d, -34 * d); close() }, p)
                p.shader = null; k.restore()
            }
            p.color = 0x22000000; k.drawCircle(0f, 0f, 13 * d, p)
            p.color = -1; k.drawCircle(0f, 0f, 11.5f * d, p)
            p.color = RED; k.drawCircle(0f, 0f, 7.5f * d, p)
        }
    }
    private val live = MapView(c, MapLibreMapOptions.createFromAttributes(c).camera(CameraPosition.Builder().target(LatLng(start.lat, start.lon)).zoom(zoom).build())
        .logoEnabled(false).attributionEnabled(false).compassEnabled(false).foregroundLoadColor(if (Kit.look.dark) 0xFF141817.toInt() else 0xFFEFF1EF.toInt()))
    override val view = FrameLayout(c).apply { addView(live); addView(marker, FrameLayout.LayoutParams((84 * density).toInt(), (84 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL)); marker.visibility = View.GONE }
    private var map: MapLibreMap? = null
    private var style: Style? = null
    override var ear: MapHost.Ear? = null
    private var padTop = 0
    private var padBottom = 0
    private var routeJson = EMPTY
    private var pinJson = EMPTY
    private var meJson = EMPTY
    private var transitJson = EMPTY
    private var pinned: List<Place> = emptyList()
    private var solid = true
    private var buildings = true
    private var wantStyle: String? = null
    private var loaded: String? = null
    private var fallbackCenter = start
    private var told = false

    fun start() = live.onStart()
    fun resume() = live.onResume()
    fun pause() = live.onPause()
    fun stop() = live.onStop()
    /** A trip can outlive the screen, so whatever still arrives after this must find no map. */
    fun destroy() { map = null; style = null; ear = null; live.onDestroy() }
    fun low() = live.onLowMemory()

    /** Pictures a second. The map draws only when something changes; this caps it while it does. */
    override fun smooth(on: Boolean) { if (map != null) live.setMaximumFps(if (on) 60 else 30) }

    fun create(b: Bundle?) {
        live.onCreate(b)
        live.getMapAsync { m ->
            map = m
            smooth(!navigating)
            m.uiSettings.apply { isLogoEnabled = false; isAttributionEnabled = false; isCompassEnabled = false }
            m.setMaxPitchPreference(60.0)
            m.addOnMapClickListener { p -> try { tapped(m, p) } catch (e: Exception) { trouble(e); ear?.tapped(LL(p.latitude, p.longitude), null, -1) }; true }
            m.addOnMapLongClickListener { p -> ear?.held(LL(p.latitude, p.longitude)); true }
            m.addOnCameraMoveStartedListener { why -> if (why == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) { fitted = null; ear?.byHand() } }
            m.addOnCameraIdleListener { ear?.idle(); tilted(); if (!checking) { view.removeCallbacks(check); if (follow != MapHost.Follow.NO) view.postDelayed(check, 1300) } }
            m.addOnCameraMoveListener { val p = m.cameraPosition; turnedAt = p.bearing; if (marker.visibility == View.VISIBLE) marker.invalidate(); ear?.turned(p.bearing, p.tilt) }
            pad()
            if (!told) { told = true; ear?.ready() }
            wantStyle?.takeIf { it != loaded }?.let(::load)
        }
    }

    // Style ----------------------------------------------------------------------------------------

    override fun look(dark: Boolean, layer: String, buildings: Boolean, english: Boolean, traffic: String, street: String) {
        this.buildings = buildings
        val night = dark || layer == "satellite"
        var s = c.assets.open("map/${if (night) "dark" else "light"}.json").use { it.readBytes().toString(Charsets.UTF_8) }
        if (!english) s = s.replace(NAMES, "[\"get\",\"name\"]")
        if (layer != "map" || traffic.isNotEmpty() || street.isNotEmpty()) {
            val j = JSONObject(s)
            if (traffic.isNotEmpty()) {
                j.getJSONObject("sources").put("traffic", JSONObject().put("type", "raster").put("tiles", JSONArray(listOf(traffic.replace("{style}", if (night) "relative0-dark" else "relative0")))).put("tileSize", 256).put("maxzoom", 18))
                val old = j.getJSONArray("layers").objects()
                val at = old.indexOfFirst { it.getString("id") == "transit-case" }
                j.put("layers", JSONArray(old.take(at) + JSONObject().put("id", "traffic").put("type", "raster").put("source", "traffic").put("minzoom", 7).put("paint", JSONObject().put("raster-fade-duration", 100)) + old.drop(at)))
            }
            if (street.isNotEmpty()) {
                j.getJSONObject("sources").put("street", JSONObject().put("type", "vector").put("tiles", JSONArray(listOf(street))).put("minzoom", 6).put("maxzoom", 14).put("attribution", "© Mapillary"))
                val old = j.getJSONArray("layers").objects()
                val at = old.indexOfFirst { it.getString("id") == "route-alt-case" }
                val new = listOf(
                    JSONObject().put("id", "street-line").put("type", "line").put("source", "street").put("source-layer", "sequence").put("minzoom", 10).put("paint", JSONObject().put("line-color", "#05CB63").put("line-opacity", .75).put("line-width", JSONArray("[\"interpolate\",[\"linear\"],[\"zoom\"],10,1,15,2.6,18,5]"))),
                    JSONObject().put("id", "street-dot").put("type", "circle").put("source", "street").put("source-layer", "image").put("minzoom", 16.5).put("paint", JSONObject().put("circle-color", "#05CB63").put("circle-radius", 4).put("circle-stroke-color", "#FFFFFF").put("circle-stroke-width", 1.2)))
                j.put("layers", JSONArray(old.take(at) + new + old.drop(at)))
            }
            for (l in j.getJSONArray("layers").objects()) {
                val id = l.getString("id")
                if (layer == "terrain" && (id == "relief" || id.startsWith("contour")) || layer == "satellite" && id == "satellite") l.put("layout", (l.optJSONObject("layout") ?: JSONObject()).put("visibility", "visible"))
                // Footpaths are what one looks for in the hills.
                if (layer == "terrain" && id == "road-path") l.getJSONObject("paint").put("line-color", if (night) "#FF9A7A" else "#B3261E").put("line-width", JSONArray("[\"interpolate\",[\"linear\"],[\"zoom\"],12,1.1,15,2.2,19,5]"))
                if (layer == "satellite") {
                    if (id == "building" || id == "building-3d" || id.endsWith("-case") && !id.startsWith("route") || id.startsWith("runway") || id == "taxiway") l.put("layout", (l.optJSONObject("layout") ?: JSONObject()).put("visibility", "none"))
                    else if (l.optString("source-layer") == "transportation" && l.getString("type") == "line") l.getJSONObject("paint").put("line-opacity", .5)
                }
            }
            s = j.toString()
        }
        solid = layer != "satellite"
        if (s == wantStyle) { tilted(); return }
        wantStyle = s
        load(s)
    }

    private fun load(s: String) {
        val m = map ?: return
        loaded = s
        style = null
        m.setStyle(Style.Builder().fromJson(s)) { st ->
            style = st
            source("route")?.setGeoJson(routeJson)
            source("pins")?.setGeoJson(pinJson)
            source("me")?.setGeoJson(meJson)
            source("transit")?.setGeoJson(transitJson)
            tilted()
        }
    }

    private fun source(id: String) = style?.getSourceAs<GeoJsonSource>(id)

    private fun tilted() {
        val l = style?.getLayer("building-3d") ?: return
        val on = buildings && solid && (map?.cameraPosition?.tilt ?: 0.0) > 5
        l.setProperties(PropertyFactory.visibility(if (on) "visible" else "none"))
    }

    // You --------------------------------------------------------------------------------------------
    //
    // While the map follows you, the marker is a still view on top and only the map moves. That costs almost
    // nothing and cannot jitter. Otherwise it is an ordinary layer of the map.

    private var spot: LL? = null
    private var course: Float? = null
    private var error = 0f
    private var speed = 0f

    private fun paintMe() {
        val p = spot
        val on = follow != MapHost.Follow.NO && p != null
        marker.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            marker.translationY = (padTop + extra() + view.height - padBottom) / 2f - marker.height / 2f
            marker.invalidate()
        }
        val f = ArrayList<JSONObject>()
        if (p != null && !on) {
            if (navigating) f += feature(point(p), "k" to "arrow", "b" to (course ?: 0f).toDouble())
            else {
                if (error > 12) f += feature(JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(line(Geo.circle(p, error.toDouble().coerceAtMost(3000.0))).getJSONArray("coordinates"))), "k" to "area")
                facing?.let { f += feature(point(p), "k" to "cone", "b" to it.toDouble()) }
                f += feature(point(p), "k" to "dot")
            }
        }
        meJson = all(f)
        source("me")?.setGeoJson(meJson)
    }

    private var navigating = false

    override fun me(at: LL, bearing: Float?, accuracy: Float, speed: Float) {
        spot = at
        if (bearing != null) course = bearing
        error = accuracy
        this.speed = speed
        chase(950)
        paintMe()
    }

    /** Which way the phone points. */
    override fun facing(degrees: Float) {
        val old = facing
        if (old != null && abs(Geo.turn(old.toDouble(), degrees.toDouble())) < 4) return
        facing = degrees
        if (navigating) return
        if (follow == MapHost.Follow.HEADING) chase(220)
        paintMe()
    }

    override var follow = MapHost.Follow.NO
        set(v) {
            val changed = field != v
            fitted = null
            field = v
            if (v == MapHost.Follow.NAV) navigating = true
            if (changed || v == MapHost.Follow.NAV) { pad(); chase(650); paintMe() }
        }

    override fun navigating(on: Boolean) { navigating = on; paintMe() }

    /** Moves the map along with you. */
    private fun chase(ms: Int) {
        val m = map ?: return
        val p = spot ?: return
        val now = m.cameraPosition
        val b = CameraPosition.Builder().target(LatLng(p.lat, p.lon))
        when (follow) {
            MapHost.Follow.NO -> return
            MapHost.Follow.CENTER -> b.zoom(maxOf(now.zoom, 14.0)).bearing(now.bearing).tilt(now.tilt)
            MapHost.Follow.HEADING -> b.zoom(maxOf(now.zoom, 16.0)).bearing((facing ?: now.bearing.toFloat()).toDouble()).tilt(45.0)
            // Further ahead at speed, closer in town.
            MapHost.Follow.NAV -> b.zoom(if (speed > 22) 15.6 else if (speed > 13) 16.4 else 17.2).bearing((course ?: now.bearing.toFloat()).toDouble()).tilt(50.0)
        }
        margins()
        m.easeCamera(CameraUpdateFactory.newCameraPosition(b.build()), ms, false)
    }

    // Camera -----------------------------------------------------------------------------------------

    override val center get() = map?.cameraPosition?.target?.let { LL(it.latitude, it.longitude) } ?: fallbackCenter
    override val zoom get() = map?.cameraPosition?.zoom ?: 12.0
    override val box: Box get() = map?.projection?.visibleRegion?.latLngBounds?.let { Box(it.latitudeSouth, it.longitudeWest, it.latitudeNorth, it.longitudeEast) } ?: Box(fallbackCenter.lat - .02, fallbackCenter.lon - .02, fallbackCenter.lat + .02, fallbackCenter.lon + .02)

    override fun space(top: Int, bottom: Int) { if (top == padTop && bottom == padBottom) return; padTop = top; padBottom = bottom; pad(); chase(300); paintMe(); if (fitted != null) { view.removeCallbacks(refit); view.postDelayed(refit, 140) } }

    /** What the map was last fitted to, until it is moved. If a panel then grows, all of it has to stay in sight. */
    private var fitted: List<LL>? = null
    private val refit = Runnable { fitted?.let(::fit) }

    /** Keeps the middle of the map in the part that no panel covers. While driving, you sit low so more of the road ahead shows. */
    private fun pad() { map?.setPadding(0, padTop + extra(), 0, padBottom) }

    /**
     * The map slides to a new margin over a moment, and any other movement that starts meanwhile would leave it half
     * way there. So every movement names the full margin again.
     */
    private fun margins() = pad()

    /** Once all is quiet, the place under the marker has to be yours. If it is not, the map is put right. */
    private val check = Runnable {
        val m = map ?: return@Runnable
        val p = spot ?: return@Runnable
        if (follow == MapHost.Follow.NO || marker.visibility != View.VISIBLE) return@Runnable
        val at = m.projection.toScreenLocation(LatLng(p.lat, p.lon))
        if (abs(at.x - view.width / 2f) + abs(at.y - (marker.translationY + marker.height / 2f)) < 14 * density) return@Runnable
        margins()
        checking = true
        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).padding(null as DoubleArray?).target(LatLng(p.lat, p.lon)).build()))
        checking = false
    }
    private var checking = false
    private fun extra() = if (follow == MapHost.Follow.NAV) (view.height * .26).toInt() else 0

    override fun go(p: LL, zoom: Double?, animate: Boolean) {
        fallbackCenter = p
        val m = map ?: return
        follow = MapHost.Follow.NO
        val u = CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(zoom ?: m.cameraPosition.zoom).tilt(0.0).build())
        val far = Geo.meters(center, p)
        margins()
        if (!animate || far > 400_000) m.moveCamera(u) else m.animateCamera(u, if (far > 20_000) 1100 else 550)
    }

    override fun fit(points: List<LL>) {
        val m = map ?: return
        if (points.isEmpty()) return
        follow = MapHost.Follow.NO
        val b = Box.of(points)
        if (Geo.meters(LL(b.south, b.west), LL(b.north, b.east)) < 60) { go(b.center, 16.5); return }
        fitted = points
        // The part that no panel covers, less a little air on each side.
        val g = (30 * density).toInt()
        val side = (54 * density).toInt()
        val free = (view.height - 2 * g - (140 * density).toInt()).coerceAtLeast(0)
        val up = padTop.coerceAtMost(free / 2)
        val down = padBottom.coerceAtMost(free - up)
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(b.north, b.east, b.south, b.west), 0.0, 0.0, side, up + g, side, down + g), 650)
    }

    override fun north() {
        val m = map ?: return
        if (follow == MapHost.Follow.HEADING) follow = MapHost.Follow.CENTER
        margins()
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).padding(null as DoubleArray?).bearing(0.0).tilt(0.0).build()), 300)
    }

    // What is drawn on top ---------------------------------------------------------------------------

    private fun feature(geometry: JSONObject, vararg p: Pair<String, Any>) = JSONObject().put("type", "Feature").put("geometry", geometry).put("properties", JSONObject(p.toMap()))
    private fun point(p: LL) = JSONObject().put("type", "Point").put("coordinates", JSONArray().put(p.lon).put(p.lat))
    private fun line(l: List<LL>) = JSONObject().put("type", "LineString").put("coordinates", JSONArray().also { a -> for (p in l) a.put(JSONArray().put(p.lon).put(p.lat)) })
    private fun all(f: List<JSONObject>) = JSONObject().put("type", "FeatureCollection").put("features", JSONArray(f)).toString()

    override fun pins(all: List<Place>, chosen: Place?) {
        pinned = all
        pinJson = all(all.mapIndexed { i, p ->
            feature(point(p.at), "name" to p.name.takeIf { p.kind != "pin" && p.role !in setOf("home", "work", "park") }.orEmpty(), "on" to if (chosen != null && p.key == chosen.key) 1 else 0, "icon" to if (p.role.isEmpty()) "pin-spot" else "pin-" + p.role, "order" to i, "i" to i)
        })
        source("pins")?.setGeoJson(pinJson)
    }

    override fun routes(all: List<Route>, chosen: Int, start: LL?, end: LL?) {
        val f = all.withIndex().flatMap { (i, r) ->
            val on = if (i == chosen) 1 else 0
            r.door?.let { d -> d.legs.filter { it.line.size > 1 }.map { l -> val p = arrayListOf<Pair<String, Any>>("on" to on, "walk" to if (l.kind == Door.Kind.WALK) 1 else 0, "i" to i); if (l.color != 0) p += "c" to css(l.color); feature(line(l.line), *p.toTypedArray()) } } ?: r.journey?.let { j -> j.legs.map { l -> val p = arrayListOf<Pair<String, Any>>("on" to on, "walk" to if (l.train == null) 1 else 0, "i" to i); if (l.color != 0) p += "c" to css(l.color); feature(line(l.line), *p.toTypedArray()) } } ?: listOf(feature(line(r.line), "on" to on, "walk" to if (r.mode == Mode.WALK) 1 else 0, "i" to i))
        }.filter { it.getJSONObject("properties").getInt("on") == 1 || all[it.getJSONObject("properties").getInt("i")].let { it.journey == null && it.door == null } }.sortedBy { it.getJSONObject("properties").getInt("on") }
        routeJson = all(f + if (all.isNotEmpty() && start != null) listOf(feature(point(start), "on" to 2)) else emptyList())
        source("route")?.setGeoJson(routeJson)
    }

    private fun css(c: Int) = "#%06x".format(Locale.US, c and 0xFFFFFF)

    override fun transit(t: Trains?, only: Int) {
        transitJson = if (t == null) EMPTY else all(Transit.lines(t, only).map { x -> feature(line(x.points), "c" to css(x.color), "o" to x.side) } + Transit.stops(t, only).map { x -> feature(point(x.at), "c" to css(x.color), "name" to x.name, "n" to x.rank) })
        source("transit")?.setGeoJson(transitJson)
    }

    override fun ahead(points: List<LL>, route: Route) {
        routeJson = all(listOf(feature(line(points), "on" to 1, "walk" to if (route.mode == Mode.WALK) 1 else 0, "i" to 0)))
        source("route")?.setGeoJson(routeJson)
    }

    /** A line drawn by hand, for measuring. */
    override fun sketch(points: List<LL>) {
        routeJson = all((if (points.size > 1) listOf(feature(line(points), "on" to 1, "walk" to 0, "i" to 0)) else emptyList()) + points.map { feature(point(it), "on" to 2) })
        source("route")?.setGeoJson(routeJson)
    }

    override fun trail(plan: List<List<LL>>, own: List<List<LL>>) {
        routeJson = all(plan.filter { it.size > 1 }.map { feature(line(it), "on" to 1, "walk" to 0, "i" to 0) } + own.filter { it.size > 1 }.map { feature(line(it), "on" to 1, "walk" to 0, "i" to 0, "c" to "#D92D20") })
        source("route")?.setGeoJson(routeJson)
    }

    /** Something went wrong inside the map. Keep a note for the crash report and carry on. */
    private fun trouble(e: Exception) { android.util.Log.w("Naksha", "map", e); runCatching { java.io.File(c.filesDir, "crash.txt").writeText("Naksha ${app.naksha.BuildInfo.VERSION}, handled in the map\n" + e.stackTraceToString()) } }

    private fun tapped(m: MapLibreMap, p: LatLng) {
        val e = ear ?: return
        val at = LL(p.latitude, p.longitude)
        val s = m.projection.toScreenLocation(p)
        fun near(d: Float, vararg layers: String) = m.queryRenderedFeatures(RectF(s.x - d * density, s.y - d * density, s.x + d * density, s.y + d * density), *layers)
        near(16f, "pins", "pin-on").firstOrNull()?.let { f -> pinned.getOrNull(f.getNumberProperty("i").toInt())?.let { e.tapped(at, it, -1); return } }
        near(13f, "transit-stop", "transit-name").firstOrNull()?.let { f -> (f.geometry() as? Point)?.let { g -> e.tapped(at, Place(f.getStringProperty("name"), LL(g.latitude(), g.longitude()), "station"), -1); return } }
        val spots = near(10f, "poi-station", "poi-main", "poi-more", "poi-rest", "poi-bus", "airport-name", "park-name")
        val found = spots.mapNotNull { f ->
            val g = f.geometry() as? Point ?: return@mapNotNull null
            val name = listOf("name:en", "name_en", "name:latin", "name").firstNotNullOfOrNull { k -> if (f.hasNonNullValueForProperty(k)) f.getStringProperty(k) else null } ?: return@mapNotNull null
            val kind = (if (f.hasNonNullValueForProperty("subclass")) f.getStringProperty("subclass") else null) ?: (if (f.hasNonNullValueForProperty("class")) f.getStringProperty("class") else "") ?: ""
            Place(name, LL(g.latitude(), g.longitude()), kind, osm = osm(f.id()))
        }.minByOrNull { x -> m.projection.toScreenLocation(LatLng(x.at.lat, x.at.lon)).let { q: PointF -> abs(q.x - s.x) + abs(q.y - s.y) } }
        if (found != null) { e.tapped(at, found, -1); return }
        val r = near(14f, "route-alt").firstOrNull()?.getNumberProperty("i")?.toInt() ?: -1
        e.tapped(at, null, r)
    }

    private fun osm(id: String?) = id?.toDoubleOrNull()?.toLong()?.let(Mvt::osm) ?: ""

    private companion object {
        const val RED = 0xFFD92D20.toInt()
        const val EMPTY = "{\"type\":\"FeatureCollection\",\"features\":[]}"
        const val NAMES = "[\"coalesce\",[\"get\",\"name:en\"],[\"get\",\"name_en\"],[\"get\",\"name:latin\"],[\"get\",\"name\"]]"
    }
}
