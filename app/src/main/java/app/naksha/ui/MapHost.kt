package app.naksha.ui

import android.view.View
import app.naksha.core.Box
import app.naksha.core.LL
import app.naksha.core.Place
import app.naksha.core.Route
import app.naksha.core.Trains

/** What the screens need from a map. The real one is MapLibre; the tests use a picture. */
interface MapHost {
    enum class Follow { NO, CENTER, HEADING, NAV }
    interface Ear {
        fun ready()
        fun tapped(at: LL, place: Place?, route: Int)
        fun held(at: LL)
        fun byHand()                        // the map was moved with a finger
        fun idle()
        fun turned(bearing: Double, tilt: Double)
    }

    val view: View
    var ear: Ear?
    var follow: Follow
    val center: LL
    val zoom: Double
    val box: Box
    fun look(dark: Boolean, layer: String, buildings: Boolean, english: Boolean, traffic: String, street: String = "")
    fun space(top: Int, bottom: Int)        // what the panels cover, in pixels
    fun go(p: LL, zoom: Double? = null, animate: Boolean = true)
    fun fit(points: List<LL>)
    fun north()
    fun pins(all: List<Place>, chosen: Place?)
    fun routes(all: List<Route>, chosen: Int, start: LL?, end: LL?)
    fun ahead(points: List<LL>, route: Route)
    fun sketch(points: List<LL>)
    fun trail(plan: List<List<LL>>, own: List<List<LL>>)   // a trek to follow, and what was walked
    fun facing(degrees: Float)
    fun navigating(on: Boolean)
    /** Lines and stations of a city's trains and metro, or nothing. With [only] just that line. */
    fun transit(t: Trains?, only: Int = -1)
    fun smooth(on: Boolean)
    fun me(at: LL, bearing: Float?, accuracy: Float, speed: Float)
}
